package org.cubexmc.ecobalancer.tax

enum class TaxOperationType(val configKey: String) {
    CHECK_ALL("checkall"),
    CHECK_PLAYER("checkplayer"),
    POLICY_EXECUTE("policy"),
    SCHEDULED("scheduled"),
    GUI("gui"),

    /**
     * 事件税（`event-tax`）：由游戏事件触发、单玩家、不进入批量列表。
     *
     * `configKey = "event"` 同时就是 operation 免税节点的一部分：
     * `ecobalancer.exempt.operation.event` 可以豁免全部事件税。
     */
    EVENT("event"),
}
