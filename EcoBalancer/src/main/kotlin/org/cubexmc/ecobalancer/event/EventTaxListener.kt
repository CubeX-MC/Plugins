package org.cubexmc.ecobalancer.event

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerDeathEvent

/**
 * 事件税的 Bukkit 监听器：**只有一层薄映射**，没有任何税目/条件/税率。
 *
 * 在 `MONITOR` 优先级读取 `PlayerDeathEvent#getKeepInventory()` 的最终值——
 * 所有可能改写 keepInventory 的插件都已经跑完，因此这里拿到的就是本次死亡实际生效的状态。
 *
 * 事件分发线程上只捕获纯数据（事实），Vault/余额/记账全部交给 [EventTaxService] 在
 * 玩家所属线程继续处理；监听器本身不做任何 I/O。
 */
class EventTaxListener(private val service: EventTaxService) : Listener {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    fun onPlayerDeath(event: PlayerDeathEvent) {
        val player = event.entity
        val worldName = try {
            player.world?.name
        } catch (throwable: Throwable) {
            null
        }
        val pvpKill = try {
            player.killer != null
        } catch (throwable: Throwable) {
            null
        }
        val facts = EventTaxFacts(
            source = EventTaxSource.PLAYER_DEATH,
            player = player,
            worldName = worldName,
            // PlayerDeathEvent 在 Bukkit/Paper/Folia 都不可取消；这个分支是给未来可取消事件源留的。
            cancelled = false,
            keepInventory = try {
                event.keepInventory
            } catch (throwable: Throwable) {
                null
            },
            pvpKill = pvpKill,
        )
        service.onPlayerDeath(facts)
    }
}
