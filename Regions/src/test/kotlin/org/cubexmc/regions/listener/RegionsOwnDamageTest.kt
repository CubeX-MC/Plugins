package org.cubexmc.regions.listener

import org.bukkit.entity.Player
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.cubexmc.regions.RegionsPlugin
import org.cubexmc.regions.match.DamageDecision
import org.cubexmc.regions.mode.CombatModeService
import org.cubexmc.regions.mode.RaceModeService
import org.cubexmc.regions.mode.RoundModeService
import org.cubexmc.regions.service.RegionFlagService
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID

/**
 * 活动进行中由 Regions 主导伤害（2026-12-01 用户决定）。
 *
 * 实服基线：Lands 9.4.0 的领地访客没有 ATTACK_PLAYER 时，同一场决斗里的两名选手互相打不动，
 * 比赛只能等超时。参赛者之间只看 Regions 的规则；与活动无关的伤害继续尊重其他插件的取消。
 */
class RegionsOwnDamageTest {

    private val plugin: RegionsPlugin = mock(RegionsPlugin::class.java)
    private val combat: CombatModeService = mock(CombatModeService::class.java)
    private val rounds: RoundModeService = mock(RoundModeService::class.java)
    private val races: RaceModeService = mock(RaceModeService::class.java)
    private val flags: RegionFlagService = mock(RegionFlagService::class.java)
    private val listener = PlayerLifecycleListener(plugin)

    private val attacker = player()
    private val victim = player()

    init {
        `when`(plugin.combatModes()).thenReturn(combat)
        `when`(plugin.roundModes()).thenReturn(rounds)
        `when`(plugin.raceModes()).thenReturn(races)
        `when`(plugin.flagRules()).thenReturn(flags)
    }

    @Test
    fun `live opponents still fight after territory protection cancelled the hit`() {
        decide(DamageDecision.ALLOW)
        val event = hit(cancelledByAnotherPlugin = true)

        listener.onDamage(event)

        verify(event).setCancelled(false)
    }

    @Test
    fun `the venue's own pvp flag still applies to live opponents`() {
        decide(DamageDecision.ALLOW)
        `when`(flags.isDenied(victim, "pvp")).thenReturn(true)
        val event = hit(cancelledByAnotherPlugin = true)

        listener.onDamage(event)

        verify(event).setCancelled(true)
        verify(event, never()).setCancelled(false)
    }

    @Test
    fun `regions isolation is enforced even when nothing else cancelled the hit`() {
        decide(DamageDecision.DENY)
        val event = hit(cancelledByAnotherPlugin = false)

        listener.onDamage(event)

        verify(event).setCancelled(true)
    }

    @Test
    fun `damage outside any activity keeps another plugin's cancellation`() {
        decide(DamageDecision.UNRELATED)
        val event = hit(cancelledByAnotherPlugin = true)

        listener.onDamage(event)

        verify(event, never()).setCancelled(anyBoolean())
    }

    @Test
    fun `a seeker tag counts even if territory protection cancelled the hit`() {
        decide(DamageDecision.UNRELATED)
        val event = hit(cancelledByAnotherPlugin = true)
        `when`(rounds.onDamage(event)).thenReturn(true)

        listener.onDamage(event)

        verify(rounds).onDamage(event)
        verify(event, never()).setCancelled(false)
    }

    @Test
    fun `a hit an anti-cheat rejected before territory protection stays rejected`() {
        decide(DamageDecision.ALLOW)
        val event = hit(cancelledByAnotherPlugin = true)

        // LOW 阶段已经是取消状态：说明是更早的检查（反作弊在 LOWEST）驳回的，不是领地保护。
        listener.recordEarlyCancellation(event)
        listener.onDamage(event)

        verify(event, never()).setCancelled(anyBoolean())
    }

    @Test
    fun `a seeker hit rejected early is not counted as a tag`() {
        decide(DamageDecision.UNRELATED)
        val event = hit(cancelledByAnotherPlugin = true)

        listener.recordEarlyCancellation(event)
        listener.onDamage(event)

        verify(rounds, never()).onDamage(event)
    }

    @Test
    fun `live opponents never reach the hide and seek or race checks`() {
        decide(DamageDecision.ALLOW)
        val event = hit(cancelledByAnotherPlugin = false)

        listener.onDamage(event)

        verify(rounds, never()).onDamage(event)
        verify(races, never()).membership(attacker.uniqueId)
    }

    @Test
    fun `outside any activity the venue pvp flag still blocks an uncancelled hit`() {
        decide(DamageDecision.UNRELATED)
        `when`(flags.isDenied(victim, "pvp")).thenReturn(true)
        val event = hit(cancelledByAnotherPlugin = false)

        listener.onDamage(event)

        verify(event).setCancelled(true)
    }

    private fun decide(decision: DamageDecision) {
        `when`(combat.damageDecision(attacker.uniqueId, victim.uniqueId, true)).thenReturn(decision)
    }

    private fun hit(cancelledByAnotherPlugin: Boolean): EntityDamageByEntityEvent {
        val event = mock(EntityDamageByEntityEvent::class.java)
        `when`(event.entity).thenReturn(victim)
        `when`(event.damager).thenReturn(attacker)
        `when`(event.isCancelled).thenReturn(cancelledByAnotherPlugin)
        return event
    }

    private fun player(): Player = mock(Player::class.java).also {
        `when`(it.uniqueId).thenReturn(UUID.randomUUID())
    }
}
