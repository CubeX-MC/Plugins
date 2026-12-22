package org.cubexmc.mountlicense.config

import java.util.Locale
import org.bukkit.entity.EntityType

/** 把 `vehicle-profiles.yml` 里的实体名对应到当前服务端的 [EntityType]。 */
internal object EntityTypeNames {
    /** Bukkit 1.20.5 改了部分枚举名；两边互为别名，同一份配置在新旧版本都能用。 */
    private val RENAMED = listOf(
        "CHEST_MINECART" to "MINECART_CHEST",
        "FURNACE_MINECART" to "MINECART_FURNACE",
        "HOPPER_MINECART" to "MINECART_HOPPER",
        "TNT_MINECART" to "MINECART_TNT",
        "COMMAND_BLOCK_MINECART" to "MINECART_COMMAND",
    ).flatMap { (current, legacy) -> listOf(current to legacy, legacy to current) }.toMap()

    /** 当前服务端没有这种实体时返回 `null`。 */
    fun resolve(name: String): EntityType? {
        val wanted = name.trim().uppercase(Locale.ROOT)
        return find(wanted) ?: RENAMED[wanted]?.let(::find)
    }

    private fun find(name: String): EntityType? = try {
        EntityType.valueOf(name)
    } catch (_: IllegalArgumentException) {
        null
    }
}
