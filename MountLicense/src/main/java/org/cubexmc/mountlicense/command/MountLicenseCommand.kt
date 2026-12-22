package org.cubexmc.mountlicense.command

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.cubexmc.command.ClickableLine
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic
import org.cubexmc.core.CubexCommandSuggestions
import org.cubexmc.mountlicense.MountLicensePlugin
import org.cubexmc.mountlicense.lang.LanguageManager
import org.cubexmc.mountlicense.model.VehicleRecord
import org.cubexmc.mountlicense.service.ParkingService.ActionResult
import org.cubexmc.mountlicense.service.ReindexResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

class MountLicenseCommand(private val plugin: MountLicensePlugin) : CommandExecutor, TabCompleter {
    private val help = CommandGuideView(GUIDE, GUIDE_KEYS) { _, key, placeholders -> lang().msg(key, placeholders) }

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        if (args.isEmpty() || "help".equals(args[0], ignoreCase = true)) {
            if (!requirePermission(sender, USE_PERMISSION)) return true
            help.sendHelp(sender, args.drop(1))
            return true
        }
        val sub = args[0].lowercase(Locale.ROOT)
        if (requiresUsePermission(sub) && !requirePermission(sender, USE_PERMISSION)) {
            return true
        }
        return when (sub) {
            "list" -> handleList(sender)
            "info" -> handleInfo(sender, args)
            "park" -> handleParkAction(sender, "park")
            "unpark" -> handleParkAction(sender, "unpark")
            "lock" -> handleParkAction(sender, "lock")
            "unlock" -> handleParkAction(sender, "unlock")
            "release" -> handleParkAction(sender, "release")
            "recall" -> handleRecall(sender, args)
            "locate" -> handleLocate(sender, args)
            "key" -> handleKey(sender, args)
            "trust" -> handleTrust(sender, args, true)
            "untrust" -> handleTrust(sender, args, false)
            "admin" -> handleAdmin(sender, args)
            else -> {
                help.sendUnknown(sender, args.toList())
                true
            }
        }
    }

    private fun requirePermission(sender: CommandSender, permission: String): Boolean {
        if (sender.hasPermission(permission)) return true
        lang().send(sender, "commands.no_permission")
        return false
    }

    private fun handleParkAction(sender: CommandSender, action: String): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        if (!player.hasPermission("mountlicense.park")) {
            lang().send(player, "commands.no_permission")
            return true
        }
        val reach = plugin.configManager().getMaxInteractDistance() + 4.0
        val target = plugin.parkingService().findTargeted(player, reach)
        if (target == null) {
            lang().send(player, "park.no_target")
            return true
        }

        val result = when (action) {
            "park" -> plugin.parkingService().park(player, target)
            "unpark" -> plugin.parkingService().unpark(player, target)
            "lock" -> plugin.parkingService().lock(player, target)
            "unlock" -> plugin.parkingService().unlock(player, target)
            "release" -> plugin.parkingService().release(player, target)
            else -> return true
        }

        val p = HashMap<String, String>()
        p["entity_type"] = lang().entityName(target.type.name)
        when (result) {
            ActionResult.SUCCESS -> lang().send(player, "park.${action}_success", p)
            ActionResult.NOT_REGISTERED -> lang().send(player, "park.not_registered", p)
            ActionResult.NOT_OWNER -> lang().send(player, "park.not_owner", p)
            ActionResult.ALREADY_IN_STATE -> lang().send(player, "park.already_in_target_state", p)
            ActionResult.CONFIRM_REQUIRED -> lang().send(player, "park.release_confirm", p)
            ActionResult.CONFIRMED -> lang().send(player, "park.release_done", p)
        }
        return true
    }

    private fun handleList(sender: CommandSender): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        val records = plugin.vehicleIndex().byOwner(player.uniqueId)
        if (records.isEmpty()) {
            lang().send(player, "list.empty")
            return true
        }
        val header = HashMap<String, String>()
        header["count"] = records.size.toString()
        lang().send(player, "list.header", header)

        for (rec in records) {
            val p = HashMap<String, String>()
            rec.profile()?.let { p["profile"] = lang().profileName(it) }
            p["short_id"] = rec.shortId()
            p["state"] = lang().stateName(rec.state())
            p["world"] = rec.world() ?: "?"
            ClickableLine.suggest(
                player,
                lang().msg("list.line", p),
                "/ml info ${rec.shortId()}",
                lang().msg("list.hint"),
            )
        }
        return true
    }

    private fun handleInfo(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        if (args.size < 2) {
            help.sendUsage(sender, args.toList())
            return true
        }
        val rec = findRequested(player, args[1], "info.not_found") ?: return true
        if (rec.ownerUuid() != player.uniqueId && !player.hasPermission("mountlicense.admin.inspect")) {
            lang().send(player, "info.not_owner")
            return true
        }
        sendVehicleInfo(player, rec)
        return true
    }

    private fun sendVehicleInfo(to: CommandSender, rec: VehicleRecord) {
        val owner: OfflinePlayer = Bukkit.getOfflinePlayer(rec.ownerUuid())
        val ownerName = owner.name ?: lang().msg("general.unknown_player")
        val lastSeen = if (rec.lastSeenAt() <= 0) {
            lang().msg("general.never")
        } else {
            TIME_FORMAT.format(Instant.ofEpochMilli(rec.lastSeenAt()))
        }

        to.sendMessage(lang().msg("info.header"))
        val p = HashMap<String, String>()
        p["vehicle_id"] = rec.shortId()
        to.sendMessage(lang().msg("info.line_id", p))
        p.clear()
        rec.profile()?.let { p["profile"] = lang().profileName(it) }
        to.sendMessage(lang().msg("info.line_profile", p))
        p.clear()
        rec.entityType()?.let { p["entity_type"] = lang().entityName(it) }
        to.sendMessage(lang().msg("info.line_entity", p))
        p.clear()
        p["owner"] = ownerName
        to.sendMessage(lang().msg("info.line_owner", p))
        p.clear()
        p["state"] = lang().stateName(rec.state())
        to.sendMessage(lang().msg("info.line_state", p))
        if (rec.world() != null) {
            p.clear()
            p["world"] = rec.world() ?: ""
            p["x"] = String.format("%.1f", rec.x())
            p["y"] = String.format("%.1f", rec.y())
            p["z"] = String.format("%.1f", rec.z())
            to.sendMessage(lang().msg("info.line_location", p))
        }
        p.clear()
        p["last_seen"] = lastSeen
        to.sendMessage(lang().msg("info.line_last_seen", p))

        p.clear()
        p["trustees"] = formatTrustees(rec)
        to.sendMessage(lang().msg("info.line_trustees", p))
    }

    private fun formatTrustees(rec: VehicleRecord): String {
        if (rec.trustees().isEmpty()) {
            return lang().msg("info.trustees_none")
        }
        val sb = StringBuilder()
        synchronized(rec.trustees()) {
            for (id in rec.trustees()) {
                if (sb.isNotEmpty()) sb.append(", ")
                val op = Bukkit.getOfflinePlayer(id)
                val name = op.name
                sb.append(name ?: id.toString().substring(0, 8))
            }
        }
        return sb.toString()
    }

    private fun handleRecall(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        if (!player.hasPermission("mountlicense.key.use")) {
            lang().send(player, "commands.no_permission")
            return true
        }
        var vehicleId: UUID? = null
        if (args.size >= 2) {
            val record = findRequested(player, args[1], "recall.fail_not_found") ?: return true
            vehicleId = record.vehicleId()
        }
        val result = if (vehicleId == null) {
            plugin.recallService().recallNearest(player)
        } else {
            plugin.recallService().recallById(player, vehicleId)
        }
        plugin.recallService().sendResultMessage(player, result, vehicleId)
        return true
    }

    private fun handleLocate(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        if (args.size < 2) {
            help.sendUsage(sender, args.toList())
            return true
        }
        val record = findRequested(player, args[1], "info.not_found") ?: return true
        if (record.ownerUuid() != player.uniqueId && !player.hasPermission("mountlicense.admin.bypass")) {
            lang().send(player, "info.not_owner")
            return true
        }
        val info = plugin.recallService().locate(player, record.vehicleId())
        val p = HashMap<String, String>()
        p["short_id"] = record.shortId()
        record.profile()?.let { p["profile"] = lang().profileName(it) }
        if (record.world() != null) {
            p["world"] = record.world() ?: ""
            p["x"] = String.format("%.0f", record.x())
            p["y"] = String.format("%.0f", record.y())
            p["z"] = String.format("%.0f", record.z())
        } else {
            p["world"] = "?"
            p["x"] = "?"
            p["y"] = "?"
            p["z"] = "?"
        }
        lang().send(player, if (info.loaded()) "locate.loaded" else "locate.unloaded", p)
        return true
    }

    private fun handleKey(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        if (args.size < 2 || !"unbind".equals(args[1], ignoreCase = true)) {
            help.sendUsage(sender, args.toList())
            return true
        }
        if (!player.hasPermission("mountlicense.key.use")) {
            lang().send(player, "commands.no_permission")
            return true
        }
        val hand = player.inventory.itemInMainHand
        if (!plugin.itemFactory().isKey(hand)) {
            lang().send(player, "key.unbind_no_key")
            return true
        }
        val changed = plugin.itemFactory().unbindKey(hand)
        if (changed) {
            player.inventory.setItemInMainHand(hand)
            lang().send(player, "key.unbind_success")
        } else {
            lang().send(player, "key.unbind_already_unbound")
        }
        return true
    }

    private fun handleTrust(sender: CommandSender, args: Array<out String>, add: Boolean): Boolean {
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        if (!player.hasPermission("mountlicense.trust")) {
            lang().send(player, "commands.no_permission")
            return true
        }
        if (args.size < 2) {
            help.sendUsage(sender, args.toList())
            return true
        }

        val online = Bukkit.getPlayerExact(args[1])
        if (add && online == null) {
            lang().send(player, "commands.player_not_found", mapOf("player" to args[1]))
            return true
        }
        if (online?.uniqueId == player.uniqueId) {
            lang().send(player, "trust.cannot_trust_self")
            return true
        }

        val reach = plugin.configManager().getMaxInteractDistance() + 4.0
        val targetEntity = plugin.parkingService().findTargeted(player, reach)
        if (targetEntity == null) {
            lang().send(player, "trust.no_target")
            return true
        }
        val vehicleId = plugin.ownershipService().readVehicleId(targetEntity)
        if (vehicleId == null) {
            lang().send(player, "trust.target_not_registered")
            return true
        }
        if (!plugin.ownershipService().isOwner(targetEntity, player.uniqueId) &&
            !player.hasPermission("mountlicense.admin.bypass")
        ) {
            lang().send(player, "trust.not_owner")
            return true
        }
        val record = plugin.vehicleIndex().byId(vehicleId)
        if (record == null) {
            lang().send(player, "trust.target_not_registered")
            return true
        }

        // Players who left the server must still be removable, so look them up in the trust list itself.
        val target: OfflinePlayer? = online ?: trusteesOf(record).firstOrNull { args[1].equals(it.name, ignoreCase = true) }
        if (target == null) {
            lang().send(player, "trust.not_a_trustee", mapOf("player" to args[1], "short_id" to record.shortId()))
            return true
        }

        val p = HashMap<String, String>()
        p["player"] = target.name ?: args[1]
        p["entity_type"] = lang().entityName(targetEntity.type.name)
        p["short_id"] = record.shortId()

        if (add) {
            val max = plugin.configManager().getMaxTrusteesPerVehicle()
            synchronized(record.trustees()) {
                if (record.isTrustee(target.uniqueId)) {
                    lang().send(player, "trust.already_trusted", p)
                    return true
                }
                if (max >= 0 && record.trustees().size >= max) {
                    p["max"] = max.toString()
                    lang().send(player, "trust.fail_max", p)
                    return true
                }
                record.addTrustee(target.uniqueId)
            }
            plugin.vehicleIndex().markDirty()
            lang().send(player, "trust.added", p)
            lang().send(online, "trust.notify_added", p)
        } else {
            synchronized(record.trustees()) {
                val removed = record.removeTrustee(target.uniqueId)
                if (!removed) {
                    lang().send(player, "trust.not_a_trustee", p)
                    return true
                }
            }
            plugin.vehicleIndex().markDirty()
            lang().send(player, "trust.removed", p)
            lang().send(online, "trust.notify_removed", p)
        }
        return true
    }

    private fun trusteesOf(record: VehicleRecord): List<OfflinePlayer> =
        synchronized(record.trustees()) { record.trustees().toList() }.map(Bukkit::getOfflinePlayer)

    private fun handleAdmin(sender: CommandSender, args: Array<out String>): Boolean {
        if (args.size < 2) {
            help.sendUsage(sender, args.toList())
            return true
        }
        return when (args[1].lowercase(Locale.ROOT)) {
            "inspect" -> handleAdminInspect(sender)
            "give" -> handleAdminGive(sender, args)
            "reindex" -> handleAdminReindex(sender)
            "reload" -> handleAdminReload(sender)
            else -> {
                help.sendUnknown(sender, args.toList())
                true
            }
        }
    }

    private fun handleAdminInspect(sender: CommandSender): Boolean {
        if (!sender.hasPermission("mountlicense.admin.inspect")) {
            lang().send(sender, "commands.no_permission")
            return true
        }
        val player = sender as? Player
        if (player == null) {
            lang().send(sender, "commands.player_only")
            return true
        }
        val reach = plugin.configManager().getMaxInteractDistance() + 4.0
        val ray = player.world.rayTraceEntities(player.eyeLocation, player.eyeLocation.direction, reach) { e ->
            e !== player
        }
        val target: Entity? = ray?.hitEntity
        if (target == null) {
            lang().send(player, "admin.inspect.no_target")
            return true
        }
        val vehicleId = plugin.registryService().readVehicleId(target)
        if (vehicleId == null) {
            val p = HashMap<String, String>()
            p["entity_type"] = lang().entityName(target.type.name)
            lang().send(player, "admin.inspect.target_unregistered", p)
            return true
        }
        val rec = plugin.vehicleIndex().byId(vehicleId)
        val p = HashMap<String, String>()
        p["vehicle_id"] = rec?.shortId() ?: vehicleId.toString()
        lang().send(player, "admin.inspect.target_registered", p)
        if (rec != null) sendVehicleInfo(player, rec)
        return true
    }

    private fun handleAdminGive(sender: CommandSender, args: Array<out String>): Boolean {
        if (!sender.hasPermission("mountlicense.admin.give")) {
            lang().send(sender, "commands.no_permission")
            return true
        }
        if (args.size < 4) {
            help.sendUsage(sender, args.toList())
            return true
        }
        val target = Bukkit.getPlayerExact(args[2])
        if (target == null) {
            val p = HashMap<String, String>()
            p["player"] = args[2]
            lang().send(sender, "commands.player_not_found", p)
            return true
        }
        val kind = args[3].lowercase(Locale.ROOT)
        val amount = if (args.size >= 5) safeParseInt(args[4], 1) else 1
        val item: ItemStack = when (kind) {
            "license" -> plugin.itemFactory().createLicense(amount)
            "key" -> plugin.itemFactory().createKey(amount)
            else -> {
                help.sendUsage(sender, args.toList())
                return true
            }
        }
        val overflow = target.inventory.addItem(item)
        for (leftover in overflow.values) {
            target.world.dropItemNaturally(target.location, leftover)
        }
        val p = HashMap<String, String>()
        p["player"] = target.name
        p["amount"] = amount.toString()
        lang().send(sender, "admin.give.success", p)
        lang().send(target, "admin.give.received", p)
        return true
    }

    private fun handleAdminReindex(sender: CommandSender): Boolean {
        if (!sender.hasPermission("mountlicense.admin.reindex")) {
            lang().send(sender, "commands.no_permission")
            return true
        }
        lang().send(sender, "admin.reindex.started")
        val result: ReindexResult = plugin.registryService().reindexLoadedEntities()
        val p = HashMap<String, String>()
        p["scanned"] = result.scanned().toString()
        p["recovered"] = result.recovered().toString()
        lang().send(sender, "admin.reindex.finished", p)
        return true
    }

    private fun handleAdminReload(sender: CommandSender): Boolean {
        if (!sender.hasPermission("mountlicense.admin.reload")) {
            lang().send(sender, "commands.no_permission")
            return true
        }
        lang().send(sender, if (plugin.reloadAll()) "admin.reload.success" else "admin.reload.failed")
        return true
    }

    /** Finds the plate a player typed, or tells them why it did not identify one vehicle. */
    private fun findRequested(player: Player, input: String, notFoundKey: String): VehicleRecord? {
        val matches = matchVehicles(input, player.uniqueId, plugin.vehicleIndex().all())
        when (matches.size) {
            0 -> lang().send(player, notFoundKey)
            1 -> return matches.first()
            else -> lang().send(player, "info.ambiguous", mapOf("input" to input, "count" to matches.size.toString()))
        }
        return null
    }

    private fun safeParseInt(raw: String, fallback: Int): Int =
        try {
            val v = raw.toInt()
            if (v > 0) v else fallback
        } catch (ex: NumberFormatException) {
            fallback
        }

    private fun lang(): LanguageManager = plugin.languageManager()

    override fun onTabComplete(
        sender: CommandSender,
        command: Command,
        alias: String,
        args: Array<out String>,
    ): List<String> {
        val commands = GUIDE.literals(sender)
        CubexCommandSuggestions.root(args, listOf("help") + commands)?.let { return it }
        val sub = args[0].lowercase(Locale.ROOT)
        if (sub == "help") {
            return if (args.size == 2) CubexCommandSuggestions.matching(commands, args[1]) else emptyList()
        }
        if (sub !in commands) return emptyList()
        val candidates: List<String> = when (args.size) {
            2 -> completeSecond(sender, sub)
            3 -> if (isAdminGive(sender, args)) onlineNames() else emptyList()
            4 -> if (isAdminGive(sender, args)) ITEM_KINDS else emptyList()
            else -> emptyList()
        }
        return CubexCommandSuggestions.matching(candidates, args[args.size - 1])
    }

    private fun completeSecond(sender: CommandSender, sub: String): List<String> = when (sub) {
        "info", "recall", "locate" -> ownVehicles(sender).map { it.shortId() }
        "trust" -> onlineNames()
        "untrust" -> ownVehicles(sender).flatMap(::trusteesOf).mapNotNull { it.name }.distinct()
        else -> GUIDE.literals(sender, listOf(sub))
    }

    private fun isAdminGive(sender: CommandSender, args: Array<out String>): Boolean =
        "admin".equals(args[0], ignoreCase = true) && "give".equals(args[1], ignoreCase = true) &&
            sender.hasPermission("mountlicense.admin.give")

    private fun ownVehicles(sender: CommandSender): List<VehicleRecord> =
        if (sender is Player) plugin.vehicleIndex().byOwner(sender.uniqueId) else emptyList()

    private fun onlineNames(): List<String> = Bukkit.getOnlinePlayers().map { it.name }

    companion object {
        private const val USE_PERMISSION: String = "mountlicense.use"
        private val GUIDE_KEYS = CommandGuideKeys(
            header = "commands.header",
            unknown = "commands.unknown_subcommand",
            didYouMean = "commands.did_you_mean",
            usage = "commands.usage",
            clickHint = "commands.click_hint",
            page = "commands.help_page",
        )
        private val GUIDE = CommandGuide(
            "ml",
            listOf(
                CommandTopic("list", "commands.help.line_list", USE_PERMISSION),
                CommandTopic("info", "commands.help.line_info", USE_PERMISSION, takesArguments = true),
                CommandTopic("park", "commands.help.line_park", "mountlicense.park"),
                CommandTopic("unpark", "commands.help.line_unpark", "mountlicense.park"),
                CommandTopic("lock", "commands.help.line_lock", "mountlicense.park"),
                CommandTopic("unlock", "commands.help.line_unlock", "mountlicense.park"),
                CommandTopic("release", "commands.help.line_release", "mountlicense.park"),
                CommandTopic("recall", "commands.help.line_recall", "mountlicense.key.use", takesArguments = true),
                CommandTopic("locate", "commands.help.line_locate", USE_PERMISSION, takesArguments = true),
                CommandTopic("key unbind", "commands.help.line_key_unbind", "mountlicense.key.use"),
                CommandTopic("trust", "commands.help.line_trust", "mountlicense.trust", takesArguments = true),
                CommandTopic("untrust", "commands.help.line_untrust", "mountlicense.trust", takesArguments = true),
                CommandTopic("admin inspect", "commands.help.line_admin_inspect", "mountlicense.admin.inspect"),
                CommandTopic("admin give", "commands.help.line_admin_give", "mountlicense.admin.give", takesArguments = true),
                CommandTopic("admin reindex", "commands.help.line_admin_reindex", "mountlicense.admin.reindex"),
                CommandTopic("admin reload", "commands.help.line_admin_reload", "mountlicense.admin.reload"),
            ),
        )
        private val TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        private val ITEM_KINDS: List<String> = listOf("license", "key")

        @JvmStatic
        fun requiresUsePermission(subcommand: String?): Boolean {
            if (subcommand == null) return false
            return when (subcommand.lowercase(Locale.ROOT)) {
                "help", "list", "info", "locate" -> true
                else -> false
            }
        }

        /**
         * Vehicles whose plate or id starts with [input]. A player's own vehicles win over other
         * people's, so a short prefix never silently picks a stranger's mount.
         */
        internal fun matchVehicles(
            input: String,
            viewer: UUID,
            records: Collection<VehicleRecord>,
        ): List<VehicleRecord> {
            val prefix = input.lowercase(Locale.ROOT)
            if (prefix.isEmpty()) return emptyList()
            val matches = records.filter {
                it.shortId().lowercase(Locale.ROOT).startsWith(prefix) || it.vehicleId().toString().startsWith(prefix)
            }
            return matches.filter { it.ownerUuid() == viewer }.ifEmpty { matches }
        }
    }
}
