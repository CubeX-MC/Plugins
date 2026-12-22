package org.cubexmc.ecobalancer.event

import java.util.Locale

/** `keep-inventory` 条件的三态。 */
enum class ToggleCondition(val configKey: String) {
    /** 不看这个事实。 */
    ANY("any"),

    /** 事实必须为 true。 */
    TRUE("true"),

    /** 事实必须为 false。 */
    FALSE("false"),
    ;

    companion object {
        /** 接受 `any` / `true` / `false`（也接受 YAML 布尔值）；其他值返回 `null`。 */
        @JvmStatic
        fun fromConfig(raw: Any?): ToggleCondition? = when (raw) {
            null -> ANY
            is Boolean -> if (raw) TRUE else FALSE
            is String -> when (raw.trim().lowercase(Locale.ROOT)) {
                "", "any" -> ANY
                "true" -> TRUE
                "false" -> FALSE
                else -> null
            }
            else -> null
        }
    }
}

/**
 * 一个事件税条目的条件集合。
 *
 * 所有条件之间是 **AND**；世界黑白名单同时配置时黑名单优先。
 * 世界/keepInventory/pvp 在事件线程用事实判定；余额门槛在读取余额之后判定。
 */
class EventTaxConditions(
    @JvmField val keepInventory: ToggleCondition,
    @JvmField val worlds: Set<String>,
    @JvmField val ignoredWorlds: Set<String>,
    @JvmField val pvpOnly: Boolean,
    @JvmField val permission: String?,
    @JvmField val exemptPermission: String?,
    @JvmField val minBalance: Double,
    @JvmField val maxBalance: Double,
) {
    /** 不依赖余额的条件（取消由调用方先判）。 */
    fun matchesFacts(facts: EventTaxFacts): Boolean {
        val worldName = facts.worldName
        if (worldName != null && ignoredWorlds.contains(worldName)) {
            return false
        }
        if (worlds.isNotEmpty() && (worldName == null || !worlds.contains(worldName))) {
            return false
        }
        if (pvpOnly && facts.pvpKill != true) {
            return false
        }
        return when (keepInventory) {
            ToggleCondition.ANY -> true
            ToggleCondition.TRUE -> facts.keepInventory == true
            ToggleCondition.FALSE -> facts.keepInventory == false
        }
    }

    /** 余额门槛：`0` 表示不启用该侧。 */
    fun matchesBalance(balance: Double): Boolean {
        if (minBalance > 0.0 && balance < minBalance) {
            return false
        }
        if (maxBalance > 0.0 && balance > maxBalance) {
            return false
        }
        return true
    }

    companion object {
        @JvmStatic
        fun defaults(): EventTaxConditions = EventTaxConditions(
            keepInventory = ToggleCondition.ANY,
            worlds = emptySet(),
            ignoredWorlds = emptySet(),
            pvpOnly = false,
            permission = null,
            exemptPermission = null,
            minBalance = 0.0,
            maxBalance = 0.0,
        )
    }
}
