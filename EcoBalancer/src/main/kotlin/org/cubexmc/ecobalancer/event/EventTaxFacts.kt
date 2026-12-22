package org.cubexmc.ecobalancer.event

import org.bukkit.OfflinePlayer

/**
 * 一个事件被翻译成的不可变事实。
 *
 * 监听器只负责填这个对象（在事件线程上做纯数据捕获），不读余额、不调 Vault；
 * 后续处理统一交回 [EventTaxService] 在玩家所属线程执行。
 */
class EventTaxFacts(
    /** 事件源；条目只处理与自己相同来源的事件。 */
    @JvmField val source: EventTaxSource,
    /** 事件的主体玩家。 */
    @JvmField val player: OfflinePlayer,
    /** 事件发生时的世界名；拿不到时为 `null`（此时世界白名单不匹配）。 */
    @JvmField val worldName: String?,
    /** 事件是否已被取消；`player_death` 不可取消，恒为 false，保留给未来可取消的源。 */
    @JvmField val cancelled: Boolean,
    /**
     * keepInventory 在本事件上的**最终**生效值。
     * `null` 表示该事件源不提供这个事实（条件里的 `keep-inventory: true/false` 会因此不匹配）。
     */
    @JvmField val keepInventory: Boolean?,
    /** 是否被另一名玩家击杀；`null` 表示该事件源不提供这个事实。 */
    @JvmField val pvpKill: Boolean?,
)
