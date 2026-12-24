package org.cubexmc.regions.mode

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.cubexmc.regions.match.MatchPhase
import org.cubexmc.regions.match.ParticipantState
import org.cubexmc.regions.match.SpectateResult
import org.cubexmc.regions.service.AuthorityDecision
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.nio.file.Path
import java.util.UUID

/**
 * 竞速与捉迷藏里"谁还算在比赛里"。
 *
 * 结果记录要一直保留全部名单，但指令封锁与伤害隔离只该管**还在场上**的人：
 * 出局的人拿回自己的背包之后就是普通玩家，不能到整局结束都用不了 /home、也打不到别人。
 */
class ModeMembershipTest {

    @TempDir
    lateinit var tempDir: Path

    private fun raceRegion() = ModeServiceHarness.region(
        "track",
        "run_race",
        mapOf("min-players" to "2", "require-start" to "false", "vehicle" to "pass", "replace-gear" to "true"),
    )

    private fun hideRegion() = ModeServiceHarness.region(
        "hide",
        "hide_and_seek",
        mapOf(
            "min-players" to "3",
            "seekers" to "1",
            "hide-seconds" to "5",
            "round-seconds" to "30",
            "replace-gear" to "true",
            "found-becomes-seeker" to "false",
        ),
    )

    @Test
    fun `a racer who left with their own gear back is an ordinary player again`() {
        val h = ModeServiceHarness(tempDir, "ModeMembershipTest")
        val region = raceRegion()
        val runner = ModeServiceHarness.player("Runner").player
        val quitter = ModeServiceHarness.player("Quitter").player
        h.register(region, runner, quitter)
        val service = RaceModeService(h.plugin)
        for (player in listOf(runner, quitter)) service.join(player, region.id)
        for (player in listOf(runner, quitter)) service.ready(player, region.id)
        assertEquals(MatchPhase.RUNNING, service.phaseOf(region.id))

        service.leave(quitter, region.id)

        assertFalse(service.isGearEscrowed(quitter.uniqueId))
        assertFalse(service.isRacing(quitter.uniqueId), "退赛并拿回装备的人不该继续被封指令")
        assertNull(service.membership(quitter.uniqueId), "退赛的人不该一直打不到也不会被打")
        assertTrue(service.isRacing(runner.uniqueId))
        assertNotNull(service.membership(runner.uniqueId))
        assertEquals(ParticipantState.LEFT, service.participantState(region.id, quitter.uniqueId), "结果名单仍要保留他")
    }

    @Test
    fun `a hider who is caught out gets their gear back at once`() {
        val h = ModeServiceHarness(tempDir, "ModeMembershipTest")
        val region = hideRegion()
        val roles = recordRoles(h)
        val players = listOf("One", "Two", "Three").map { ModeServiceHarness.player(it).player }
        h.register(region, *players.toTypedArray())
        val service = RoundModeService(h.plugin)
        players.forEach { service.join(it, region.id) }
        players.forEach { service.ready(it, region.id) }
        h.delayedAt(5 * 20L).run()
        val seeker = players.single { roles[it.uniqueId] == "seeker" }
        val caught = players.first { roles[it.uniqueId] == "hider" }

        assertTrue(service.onDamage(hit(seeker, caught)))

        assertEquals(MatchPhase.RUNNING, service.phaseOf(region.id), "还有一个躲藏者没被找到")
        assertEquals(ParticipantState.ELIMINATED, service.participantState(region.id, caught.uniqueId))
        assertFalse(service.isGearEscrowed(caught.uniqueId), "提示说'已离开本局'，背包却还扣着")
        assertFalse(service.isPlaying(caught.uniqueId))
        assertNull(service.membership(caught.uniqueId))
        assertTrue(service.isPlaying(seeker.uniqueId))
    }

    /** 观战就是被送到**场外**观战点，"离开场地"不能反过来把观战取消掉。 */
    @Test
    fun `being sent to the outside viewing spot does not end spectating`() {
        val h = ModeServiceHarness(tempDir, "ModeMembershipTest")
        val region = raceRegion()
        val hide = hideRegion()
        val player = ModeServiceHarness.player("Player").player
        val hider = ModeServiceHarness.player("Hider").player
        val watcher = ModeServiceHarness.player("Watcher").player
        h.register(region, player, watcher)
        h.register(hide, hider)
        val races = RaceModeService(h.plugin)
        val rounds = RoundModeService(h.plugin)
        races.join(player, region.id)
        rounds.join(hider, hide.id)

        assertTrue(races.spectate(watcher, region.id) is SpectateResult.Joined)
        races.onLeave(watcher, region.id, "region-leave")
        assertTrue(races.isSpectating(region.id, watcher.uniqueId))
        assertTrue(races.leave(watcher, region.id))
        assertFalse(races.isSpectating(region.id, watcher.uniqueId))

        assertTrue(rounds.spectate(watcher, hide.id) is SpectateResult.Joined)
        rounds.onLeave(watcher, hide.id, "region-leave")
        assertTrue(rounds.isSpectating(hide.id, watcher.uniqueId))
        rounds.onDisconnect(watcher, "quit")
        assertFalse(rounds.isSpectating(hide.id, watcher.uniqueId))
    }

    /** 裁判多半不在名单里：人数不够时只广播给选手，发令的人什么都看不到。 */
    @Test
    fun `a judge is told why the start command did nothing`() {
        val h = ModeServiceHarness(tempDir, "ModeMembershipTest")
        val region = raceRegion()
        val hide = hideRegion()
        val player = ModeServiceHarness.player("Player").player
        h.register(region, player)
        h.register(hide)
        val judge = mock(CommandSender::class.java)
        `when`(h.authority.canJudge(judge, region)).thenReturn(AuthorityDecision.allow())
        `when`(h.authority.canJudge(judge, hide)).thenReturn(AuthorityDecision.allow())
        val races = RaceModeService(h.plugin)
        races.join(player, region.id)

        races.startCommand(judge, region.id)
        RoundModeService(h.plugin).startCommand(judge, hide.id)

        val lang = h.plugin.lang()
        verify(lang).messageFor(judge, "game.race.waiting-players", mapOf("current" to "1", "required" to "2"))
        verify(lang).messageFor(judge, "game.round.waiting-players", mapOf("current" to "0", "required" to "3"))
    }

    /** 省略场地 ID 的指令、大厅的"我的比赛"和报名页都靠这两个查询认人。 */
    @Test
    fun `races and rounds report who is on their roster and where a player is playing`() {
        val h = ModeServiceHarness(tempDir, "ModeMembershipTest")
        val region = raceRegion()
        val hide = hideRegion()
        val runner = ModeServiceHarness.player("Runner").player
        val hider = ModeServiceHarness.player("Hider").player
        val watcher = ModeServiceHarness.player("Watcher").player
        h.register(region, runner, watcher)
        h.register(hide, hider)
        val races = RaceModeService(h.plugin)
        val rounds = RoundModeService(h.plugin)
        races.join(runner, region.id)
        rounds.join(hider, hide.id)
        races.spectate(watcher, region.id)

        assertEquals(region.id, races.activeRegionId(runner.uniqueId))
        assertEquals(region.id, races.activeRegionId(watcher.uniqueId))
        assertNull(races.activeRegionId(hider.uniqueId))
        assertEquals(hide.id, rounds.activeRegionId(hider.uniqueId))
        assertEquals(listOf("Runner" to ParticipantState.WAITING), races.participants(region.id).map { it.name to it.state })
        assertEquals(listOf("Hider"), rounds.participants(hide.id).map { it.name })
        assertTrue(rounds.participants("nowhere").isEmpty())

        races.leave(runner, region.id)
        assertNull(races.activeRegionId(runner.uniqueId))
        assertFalse(races.leave(runner, region.id), "没在名单里要如实说明")
    }

    private fun recordRoles(h: ModeServiceHarness): Map<UUID, String> {
        val roles = HashMap<UUID, String>()
        doAnswer { call ->
            roles[call.getArgument<Player>(0).uniqueId] = call.getArgument(3)
            true
        }.`when`(h.sessions).setMetadata(anyK(), anyK(), eq("round_role") ?: "round_role", anyK())
        return roles
    }

    private fun hit(attacker: Player, victim: Player): EntityDamageByEntityEvent {
        val event = mock(EntityDamageByEntityEvent::class.java)
        `when`(event.damager).thenReturn(attacker)
        `when`(event.entity).thenReturn(victim)
        return event
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyK(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
