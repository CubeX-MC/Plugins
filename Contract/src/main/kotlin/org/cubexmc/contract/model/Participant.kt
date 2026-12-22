package org.cubexmc.contract.model

import java.math.BigDecimal
import java.util.ArrayList
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Objects
import java.util.UUID
import org.bukkit.inventory.ItemStack

class Participant(
    private val role: ParticipantRole,
    private var uuid: UUID?,
    private var displayName: String?,
    stake: List<Asset>,
) {
    private val stake: MutableList<Asset> = ArrayList(stake)

    fun role(): ParticipantRole = role

    fun uuid(): UUID? = uuid

    fun uuid(uuid: UUID?) {
        this.uuid = uuid
    }

    fun displayName(): String? = displayName

    fun displayName(displayName: String?) {
        this.displayName = displayName
    }

    fun stake(): List<Asset> = Collections.unmodifiableList(ArrayList(stake))

    fun stake(stake: List<Asset>) {
        this.stake.clear()
        this.stake.addAll(stake)
    }

    fun addStake(asset: Asset) {
        stake.add(asset)
    }

    fun moneyStake(): BigDecimal =
        stake.filter { it.isMoney() }.map { it.amount() }.fold(BigDecimal.ZERO) { left, right -> left.add(right) }

    fun itemStakeCount(): Int = stake.count { it.kind() == AssetKind.ITEM }

    /** Total physical items staked. Legacy display-only records contribute 0. */
    fun itemStakeAmount(): Int = stake.filter { it.kind() == AssetKind.ITEM }.sumOf { it.itemCount() }

    /** The real stacks staked by this participant, where the record carries them. */
    fun itemStake(): List<ItemStack> = stake.mapNotNull { it.itemStack() }

    /** Preserve non-item terms and historical labels while replacing the physical escrow. */
    internal fun replaceItemStacks(items: List<ItemStack>) {
        val updated = ArrayList<Asset>()
        var itemIndex = 0
        for (asset in stake) {
            updated.add(if (asset.kind() == AssetKind.ITEM) asset.withItemStack(items.getOrNull(itemIndex++)) else asset)
        }
        while (itemIndex < items.size) updated.add(Asset.item(items[itemIndex++]))
        stake(updated)
    }

    /** SERVICE serializes stacks through its legacy pools, without duplicating their payload here. */
    internal fun toItemTermsMap(): Map<String, Any?> = serialize(includeItemStacks = false)

    fun toMap(): Map<String, Any?> = serialize(includeItemStacks = true)

    private fun serialize(includeItemStacks: Boolean): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        map["role"] = role.name
        map["uuid"] = uuid?.toString()
        map["name"] = displayName
        val stakeList = ArrayList<Map<String, Any?>>()
        for (asset in stake) {
            stakeList.add((if (includeItemStacks) asset else asset.withItemStack(null)).toMap())
        }
        map["stake"] = stakeList
        return map
    }

    companion object {
        @JvmStatic
        fun fromMap(map: Map<*, *>): Participant {
            val role = ParticipantRole.valueOf(Objects.toString(map["role"], "OWNER"))
            val uuidRaw = map["uuid"]
            val uuid = if (uuidRaw == null || uuidRaw.toString().isBlank()) null else UUID.fromString(uuidRaw.toString())
            val name = map["name"]?.toString()
            val assets = ArrayList<Asset>()
            val stakeRaw = map["stake"]
            if (stakeRaw is List<*>) {
                for (entry in stakeRaw) {
                    if (entry is Map<*, *>) {
                        assets.add(Asset.fromMap(entry))
                    }
                }
            }
            return Participant(role, uuid, name, assets)
        }
    }
}
