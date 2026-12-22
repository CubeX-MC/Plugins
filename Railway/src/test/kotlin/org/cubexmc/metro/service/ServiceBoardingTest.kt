package org.cubexmc.metro.service

import org.bukkit.entity.Minecart
import org.bukkit.entity.Player
import org.cubexmc.metro.Metro
import org.cubexmc.metro.manager.LanguageManager
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.LineStatus
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.train.TrainNavigator
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*

class ServiceBoardingTest {
    private val plugin = mock(Metro::class.java)
    private val train = mock(TrainInstance::class.java)
    private val player = mock(Player::class.java)
    private val cart = mock(Minecart::class.java)
    private val tickets = mock(TicketService::class.java)
    private val service = mock(LineService::class.java)
    private val navigator = mock(TrainNavigator::class.java)
    private val line = Line("red", "Red").apply { color = "&c" }
    private val boarding: ServiceBoarding

    init {
        line.isServiceEnabled = true
        line.setLineStatus(LineStatus.NORMAL)
        `when`(plugin.languageManager).thenReturn(mock(LanguageManager::class.java))
        `when`(plugin.ticketService).thenReturn(tickets)
        `when`(train.line).thenReturn(line)
        `when`(train.service).thenReturn(service)
        `when`(train.navigator).thenReturn(navigator)
        `when`(navigator.stopIds).thenReturn(listOf("a", "b"))
        `when`(train.getCurrentStopId()).thenReturn("a")
        `when`(train.isWaiting).thenReturn(true)
        `when`(player.hasPermission("railway.use")).thenReturn(true)
        `when`(player.isOnline).thenReturn(true)
        `when`(player.vehicle).thenReturn(cart)
        `when`(tickets.checkCanBoard(player, line)).thenReturn(
            TicketService.TicketCheck(TicketService.TicketCheckStatus.OK, 2.0, "2"))
        boarding = ServiceBoarding(plugin)
    }

    @Test fun deniedPermissionNeverTouchesPayment() {
        `when`(player.hasPermission("railway.use")).thenReturn(false)
        assertFalse(boarding.commit(train, player, cart, cart))
        verifyNoInteractions(tickets)
        verify(cart).removePassenger(player)
        verify(train, never()).addPassenger(player, cart)
    }

    @Test fun cancelledOrFailedMountNeverCreatesTransaction() {
        `when`(player.vehicle).thenReturn(null)
        assertFalse(boarding.commit(train, player, cart, cart))
        verifyNoInteractions(tickets)
        verify(train, never()).addPassenger(player, cart)
    }

    @Test fun rejectedPaymentEjectsAndDoesNotRegisterPassenger() {
        val transaction = TicketService.TicketTransaction.create(player, line, 2.0)
        `when`(tickets.createTransaction(player, line)).thenReturn(transaction)
        `when`(tickets.charge(transaction)).thenReturn(TicketService.TicketChargeStatus.TRANSACTION_FAILED)
        assertFalse(boarding.commit(train, player, cart, cart))
        verify(cart).removePassenger(player)
        verify(train, never()).addPassenger(player, cart)
    }

    @Test fun repeatedConfirmedEventDoesNotPayTwice() {
        val transaction = TicketService.TicketTransaction.create(player, line, 2.0)
        `when`(tickets.createTransaction(player, line)).thenReturn(transaction)
        `when`(tickets.charge(transaction)).thenReturn(TicketService.TicketChargeStatus.CHARGED)
        `when`(train.isPassenger(player)).thenReturn(false, true)
        assertTrue(boarding.commit(train, player, cart, cart))
        assertTrue(boarding.commit(train, player, cart, cart))
        verify(tickets, times(1)).charge(transaction)
        verify(train, times(1)).addPassenger(player, cart)
        verify(train, times(1)).startJourney(player, 2.0, true)
    }

    @Test fun foliaDeferredCommitCapturesPlayerDataThenRunsOnTrainThread() {
        val world = mock(org.bukkit.World::class.java)
        `when`(player.world).thenReturn(world)
        `when`(world.time).thenReturn(1234L)
        `when`(train.isFoliaRuntime()).thenReturn(true)
        doAnswer { it.getArgument<Runnable>(0).run(); null }
            .`when`(train).runOnTrainThread(any(Runnable::class.java) ?: Runnable {})
        `when`(train.isPassenger(player)).thenReturn(false)
        val transaction = TicketService.TicketTransaction.create(player, line, 2.0)
        `when`(tickets.createTransaction(player, line)).thenReturn(transaction)
        `when`(tickets.charge(transaction)).thenReturn(TicketService.TicketChargeStatus.CHARGED)
        var done = false

        boarding.commitDeferred(train, player, cart, cart) { done = true }

        assertTrue(done)
        verify(tickets, times(1)).charge(transaction)
        verify(train, times(1)).addPassenger(player, cart)
        verify(train, times(1)).startJourneyAt(player, 2.0, true, 1234L)
    }

    @Test fun foliaDeferredCommitEjectsWithoutRegisteringOnRejectedPayment() {
        `when`(player.world).thenReturn(mock(org.bukkit.World::class.java))
        `when`(train.isFoliaRuntime()).thenReturn(true)
        doAnswer { it.getArgument<Runnable>(0).run(); null }
            .`when`(train).runOnTrainThread(any(Runnable::class.java) ?: Runnable {})
        `when`(train.isPassenger(player)).thenReturn(false)
        val transaction = TicketService.TicketTransaction.create(player, line, 2.0)
        `when`(tickets.createTransaction(player, line)).thenReturn(transaction)
        `when`(tickets.charge(transaction)).thenReturn(TicketService.TicketChargeStatus.TRANSACTION_FAILED)

        boarding.commitDeferred(train, player, cart, cart)

        verify(train).ejectPassenger(cart, player)
        verify(train, never()).addPassenger(player, cart)
    }
}
