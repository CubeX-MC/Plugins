package org.cubexmc.ecobalancer.event

import org.bukkit.configuration.ConfigurationSection
import org.cubexmc.ecobalancer.tax.DebtMode

/**
 * `event-tax` 配置的实现校验。
 *
 * 设计原则：**未知 / 非法配置 fail closed** —— 有疑问的条目一律拒绝（不监听、不收税），
 * 并把原因放进 [EventTaxParseResult.rejected] 由调用方写 `SEVERE` 日志。
 * 只有"拼错的顶层开关名"这类不影响金额的键降级为 WARNING。
 *
 * 解析器不碰 Bukkit 服务器、不碰 Vault：账户名合法性由构造参数注入，
 * 因此可以脱离服务器单测。
 */
class EventTaxConfigParser(
    private val accountNameValidator: (String) -> Boolean,
) {
    fun parse(section: ConfigurationSection?, globalDebtMode: DebtMode): EventTaxParseResult {
        val rejected = ArrayList<String>()
        val warnings = ArrayList<String>()
        if (section == null) {
            return EventTaxParseResult(
                EventTaxSettings.disabled(globalDebtMode),
                rejected,
                warnings,
                null,
            )
        }

        for (key in section.getKeys(false)) {
            if (key !in ROOT_KEYS) {
                warnings += "event-tax.$key: unknown key (ignored)"
            }
        }

        val enabled = readStrictBoolean(section, "enabled", false, warnings, "event-tax") ?: false
        val notifyPlayer = readStrictBoolean(section, "notify-player", true, warnings, "event-tax") ?: true
        val dedupeWindowMillis = readDedupeWindow(section, warnings)

        var frameworkError: String? = null
        val entries = ArrayList<EventTaxEntry>()
        if (section.contains("entries")) {
            val entriesRaw = section.get("entries")
            if (entriesRaw !is ConfigurationSection) {
                frameworkError = "event-tax.entries: must be a section of entry id -> entry config"
            } else {
                for (id in entriesRaw.getKeys(false)) {
                    if (id.isBlank()) {
                        rejected += "event-tax.entries: blank entry id"
                        continue
                    }
                    val entrySection = entriesRaw.getConfigurationSection(id)
                    if (entrySection == null) {
                        rejected += "event-tax.entries.$id: must be a section"
                        continue
                    }
                    val entry = parseEntry(id, entrySection, rejected, warnings)
                    if (entry != null) {
                        entries += entry
                    }
                }
            }
        }

        val settings = EventTaxSettings(
            enabled = enabled && frameworkError == null,
            dedupeWindowMillis = dedupeWindowMillis,
            notifyPlayer = notifyPlayer,
            globalDebtMode = globalDebtMode,
            entries = entries,
        )
        return EventTaxParseResult(settings, rejected, warnings, frameworkError)
    }

    private fun parseEntry(
        id: String,
        section: ConfigurationSection,
        rejected: MutableList<String>,
        warnings: MutableList<String>,
    ): EventTaxEntry? {
        val path = "event-tax.entries.$id"
        val unknownKeys = section.getKeys(false).filter { it !in ENTRY_KEYS }
        if (unknownKeys.isNotEmpty()) {
            rejected += "$path: unknown key(s): ${unknownKeys.joinToString(", ")}"
            return null
        }

        val enabled = readStrictBoolean(section, "enabled", true, rejected, path) ?: return null
        if (!enabled) {
            return null
        }

        val sourceRaw = section.get("source")
        if (sourceRaw !is String) {
            rejected += "$path.source: required and must be a string (supported: ${EventTaxSource.configKeys().joinToString(", ")})"
            return null
        }
        val source = EventTaxSource.fromConfig(sourceRaw)
        if (source == null) {
            rejected += "$path.source: unknown event source '$sourceRaw' (supported: ${EventTaxSource.configKeys().joinToString(", ")})"
            return null
        }

        val conditions = parseConditions(path, section.get("conditions"), rejected)
            ?: return null
        val amount = parseAmount(path, section.get("amount"), rejected)
            ?: return null

        val destinationRaw = section.get("destination")
        val destination = if (destinationRaw == null) {
            EventTaxDestination.TREASURY
        } else {
            val raw = destinationRaw as? String
            if (raw == null) {
                rejected += "$path.destination: must be a string (supported: ${EventTaxDestination.configKeys().joinToString(", ")})"
                return null
            }
            val parsed = EventTaxDestination.fromConfig(raw)
            if (parsed == null) {
                rejected += "$path.destination: unknown destination '$raw' (supported: ${EventTaxDestination.configKeys().joinToString(", ")})"
                return null
            }
            parsed
        }

        val systemAccountResult = readOptionalString(section, "system-account", rejected, path)
        if (!systemAccountResult.valid) {
            return null
        }
        val systemAccount = systemAccountResult.value
        if (destination == EventTaxDestination.SYSTEM) {
            if (systemAccount.isNullOrBlank()) {
                rejected += "$path.system-account: required when destination is 'system'"
                return null
            }
            if (!accountNameValidator(systemAccount)) {
                rejected += "$path.system-account: '$systemAccount' is not a usable Vault account name"
                return null
            }
        } else if (systemAccount != null && !accountNameValidator(systemAccount)) {
            warnings += "$path.system-account: '$systemAccount' is not a usable Vault account name (unused because destination is '${destination.configKey}')"
        }

        val debtMode = if (!section.contains("debt-mode")) {
            DebtMode.INHERIT
        } else {
            val raw = section.get("debt-mode") as? String
            val parsed = DebtMode.fromConfigOrNull(raw)
            if (parsed == null) {
                rejected += "$path.debt-mode: must be one of inherit, skip, drain, allow-negative"
                return null
            }
            parsed
        }

        val notifyPlayer = if (!section.contains("notify-player")) {
            null
        } else {
            readStrictBoolean(section, "notify-player", true, rejected, path) ?: return null
        }

        return EventTaxEntry(
            id = id,
            source = source,
            conditions = conditions,
            amountType = amount.type,
            flatAmount = amount.flat,
            percent = amount.percent,
            policyName = amount.policy,
            minAmount = amount.min,
            maxAmount = amount.max,
            destination = destination,
            systemAccount = systemAccount,
            debtMode = debtMode,
            notifyPlayer = notifyPlayer,
        )
    }

    private fun parseConditions(
        entryPath: String,
        raw: Any?,
        rejected: MutableList<String>,
    ): EventTaxConditions? {
        val path = "$entryPath.conditions"
        if (raw == null) {
            return EventTaxConditions.defaults()
        }
        if (raw !is ConfigurationSection) {
            rejected += "$path: must be a section"
            return null
        }
        val unknownKeys = raw.getKeys(false).filter { it !in CONDITION_KEYS }
        if (unknownKeys.isNotEmpty()) {
            rejected += "$path: unknown key(s): ${unknownKeys.joinToString(", ")}"
            return null
        }

        val keepInventory = ToggleCondition.fromConfig(raw.get("keep-inventory"))
        if (keepInventory == null) {
            rejected += "$path.keep-inventory: must be any, true or false"
            return null
        }
        val pvpOnly = readStrictBoolean(raw, "pvp-only", false, rejected, path) ?: return null
        val worlds = readWorldList(raw, "worlds", path, rejected) ?: return null
        val ignoredWorlds = readWorldList(raw, "ignored-worlds", path, rejected) ?: return null
        val permissionResult = readOptionalString(raw, "permission", rejected, path)
        if (!permissionResult.valid) {
            return null
        }
        val exemptPermissionResult = readOptionalString(raw, "exempt-permission", rejected, path)
        if (!exemptPermissionResult.valid) {
            return null
        }
        val minBalance = readNonNegativeNumber(raw, "min-balance", 0.0, rejected, path) ?: return null
        val maxBalance = readNonNegativeNumber(raw, "max-balance", 0.0, rejected, path) ?: return null
        if (minBalance > 0.0 && maxBalance > 0.0 && maxBalance < minBalance) {
            rejected += "$path: max-balance ($maxBalance) must not be lower than min-balance ($minBalance)"
            return null
        }

        return EventTaxConditions(
            keepInventory = keepInventory,
            worlds = worlds.toSet(),
            ignoredWorlds = ignoredWorlds.toSet(),
            pvpOnly = pvpOnly,
            permission = permissionResult.value,
            exemptPermission = exemptPermissionResult.value,
            minBalance = minBalance,
            maxBalance = maxBalance,
        )
    }

    private class ParsedAmount(
        val type: EventTaxAmountType,
        val flat: Double,
        val percent: Double,
        val policy: String?,
        val min: Double,
        val max: Double,
    )

    private fun parseAmount(
        entryPath: String,
        raw: Any?,
        rejected: MutableList<String>,
    ): ParsedAmount? {
        val path = "$entryPath.amount"
        if (raw == null) {
            rejected += "$path: required section"
            return null
        }
        if (raw !is ConfigurationSection) {
            rejected += "$path: must be a section"
            return null
        }
        val unknownKeys = raw.getKeys(false).filter { it !in AMOUNT_KEYS }
        if (unknownKeys.isNotEmpty()) {
            rejected += "$path: unknown key(s): ${unknownKeys.joinToString(", ")}"
            return null
        }

        val typeRaw = raw.get("type")
        if (typeRaw !is String) {
            rejected += "$path.type: required and must be a string (supported: ${EventTaxAmountType.configKeys().joinToString(", ")})"
            return null
        }
        val type = EventTaxAmountType.fromConfig(typeRaw)
        if (type == null) {
            rejected += "$path.type: unknown amount type '$typeRaw' (supported: ${EventTaxAmountType.configKeys().joinToString(", ")})"
            return null
        }

        var flat = 0.0
        if (raw.contains("flat")) {
            flat = readFiniteNumber(raw, "flat", rejected, path) ?: return null
            if (flat < 0.0) {
                rejected += "$path.flat: must not be negative"
                return null
            }
        }
        var percent = 0.0
        if (raw.contains("percent")) {
            percent = readFiniteNumber(raw, "percent", rejected, path) ?: return null
            if (percent < 0.0) {
                rejected += "$path.percent: must not be negative"
                return null
            }
        }
        val policyResult = readOptionalString(raw, "policy", rejected, path)
        if (!policyResult.valid) {
            return null
        }
        val policy = policyResult.value
        val min = if (raw.contains("min")) {
            readNonNegativeNumber(raw, "min", 0.0, rejected, path) ?: return null
        } else {
            0.0
        }
        val max = if (raw.contains("max")) {
            readNonNegativeNumber(raw, "max", 0.0, rejected, path) ?: return null
        } else {
            0.0
        }
        if (min > 0.0 && max > 0.0 && max < min) {
            rejected += "$path: max ($max) must not be lower than min ($min)"
            return null
        }

        when (type) {
            EventTaxAmountType.FLAT -> if (flat <= 0.0) {
                rejected += "$path.flat: required and must be > 0 when type is 'flat'"
                return null
            }
            EventTaxAmountType.PERCENT -> if (percent <= 0.0 || percent > 1.0) {
                rejected += "$path.percent: required and must be within (0, 1] when type is 'percent' (e.g. 0.05 = 5%)"
                return null
            }
            EventTaxAmountType.POLICY -> if (policy.isNullOrBlank()) {
                rejected += "$path.policy: required when type is 'policy'"
                return null
            }
        }

        return ParsedAmount(type, flat, percent, policy, min, max)
    }

    @Suppress("UNCHECKED_CAST")
    private fun readWorldList(
        section: ConfigurationSection,
        key: String,
        path: String,
        rejected: MutableList<String>,
    ): List<String>? {
        if (!section.contains(key)) {
            return emptyList()
        }
        val raw = section.get(key)
        if (raw !is List<*>) {
            rejected += "$path.$key: must be a list of world names"
            return null
        }
        val values = ArrayList<String>(raw.size)
        for (item in raw) {
            if (item !is String || item.isBlank()) {
                rejected += "$path.$key: entries must be non-empty strings"
                return null
            }
            values += item
        }
        return values
    }

    private class OptionalStringResult(
        val valid: Boolean,
        val value: String?,
    )

    private fun readOptionalString(
        section: ConfigurationSection,
        key: String,
        rejected: MutableList<String>,
        path: String,
    ): OptionalStringResult {
        if (!section.contains(key)) {
            return OptionalStringResult(true, null)
        }
        val raw = section.get(key)
        if (raw !is String) {
            rejected += "$path.$key: must be a string"
            return OptionalStringResult(false, null)
        }
        return OptionalStringResult(true, raw.trim().takeUnless { it.isEmpty() })
    }

    private fun readFiniteNumber(
        section: ConfigurationSection,
        key: String,
        rejected: MutableList<String>,
        path: String,
    ): Double? {
        val raw = section.get(key)
        val value = (raw as? Number)?.toDouble()
        if (value == null) {
            rejected += "$path.$key: must be a number"
            return null
        }
        if (!value.isFinite()) {
            rejected += "$path.$key: must be a finite number"
            return null
        }
        return value
    }

    private fun readNonNegativeNumber(
        section: ConfigurationSection,
        key: String,
        fallback: Double,
        rejected: MutableList<String>,
        path: String,
    ): Double? {
        if (!section.contains(key)) {
            return fallback
        }
        val value = readFiniteNumber(section, key, rejected, path) ?: return null
        if (value < 0.0) {
            rejected += "$path.$key: must not be negative"
            return null
        }
        return value
    }

    private fun readStrictBoolean(
        section: ConfigurationSection,
        key: String,
        fallback: Boolean,
        diagnostics: MutableList<String>,
        path: String,
    ): Boolean? {
        if (!section.contains(key)) {
            return fallback
        }
        val raw = section.get(key)
        if (raw !is Boolean) {
            diagnostics += "$path.$key: must be true or false"
            return null
        }
        return raw
    }

    private fun readDedupeWindow(section: ConfigurationSection, warnings: MutableList<String>): Long {
        val fallback = EventTaxSettings.DEFAULT_DEDUPE_WINDOW_TICKS * 50L
        if (!section.contains("dedupe-window-ticks")) {
            return fallback
        }
        val raw = section.get("dedupe-window-ticks")
        val ticks = (raw as? Number)?.toLong()
        val integral = when (raw) {
            is Double -> raw == ticks?.toDouble()
            else -> true
        }
        if (ticks == null || !integral || ticks <= 0L) {
            warnings += "event-tax.dedupe-window-ticks: must be a positive integer; using ${EventTaxSettings.DEFAULT_DEDUPE_WINDOW_TICKS} ticks"
            return fallback
        }
        if (ticks > EventTaxSettings.MAX_DEDUPE_WINDOW_TICKS) {
            warnings += "event-tax.dedupe-window-ticks: clamped to ${EventTaxSettings.MAX_DEDUPE_WINDOW_TICKS} ticks"
            return EventTaxSettings.MAX_DEDUPE_WINDOW_TICKS * 50L
        }
        return ticks * 50L
    }

    private companion object {
        val ROOT_KEYS = setOf("enabled", "dedupe-window-ticks", "notify-player", "entries")
        val ENTRY_KEYS = setOf(
            "enabled",
            "source",
            "conditions",
            "amount",
            "destination",
            "system-account",
            "debt-mode",
            "notify-player",
        )
        val CONDITION_KEYS = setOf(
            "keep-inventory",
            "pvp-only",
            "worlds",
            "ignored-worlds",
            "permission",
            "exempt-permission",
            "min-balance",
            "max-balance",
        )
        val AMOUNT_KEYS = setOf("type", "flat", "percent", "policy", "min", "max")
    }
}
