package org.cubexmc.metro.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.bukkit.entity.Player;
import org.cubexmc.metro.integration.VaultIntegration;
import org.cubexmc.metro.model.Line;
import org.cubexmc.metro.model.PriceRule;
import org.cubexmc.metro.service.TicketService.TicketChargeStatus;
import org.cubexmc.metro.service.TicketService.TicketCheckStatus;
import org.junit.jupiter.api.Test;

class TicketServiceTest {

    @Test
    void shouldAllowFreeAndEconomyDisabledRidesWithoutVault() {
        TicketService economyDisabled = new TicketService(() -> null, () -> false);
        Line paidLine = line(12.5);

        assertTrue(economyDisabled.checkCanBoard(player(), paidLine).canBoard());
        assertEquals(TicketChargeStatus.ECONOMY_DISABLED,
                economyDisabled.charge(economyDisabled.createTransaction(player(), paidLine)));

        TicketService freeRide = new TicketService(() -> null, () -> true);
        assertEquals(TicketCheckStatus.FREE, freeRide.checkCanBoard(player(), line(0.0)).getStatus());
        assertEquals(TicketChargeStatus.FREE, freeRide.charge(freeRide.createTransaction(player(), line(0.0))));
    }

    @Test
    void shouldRejectPaidRideWhenVaultUnavailableOrBalanceInsufficient() {
        TicketService withoutVault = new TicketService(() -> null, () -> true);
        assertEquals(TicketCheckStatus.VAULT_UNAVAILABLE,
                withoutVault.checkCanBoard(player(), line(5.0)).getStatus());

        VaultIntegration vault = enabledVault();
        Player player = player();
        when(vault.has(player, 5.0)).thenReturn(false);

        TicketService service = new TicketService(() -> vault, () -> true);

        assertFalse(service.checkCanBoard(player, line(5.0)).canBoard());
        assertEquals(TicketChargeStatus.INSUFFICIENT_FUNDS,
                service.charge(service.createTransaction(player, line(5.0))));
        verify(vault, never()).withdraw(player, 5.0);
    }

    @Test
    void shouldOnlyWithdrawWhenChargeIsCommitted() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        UUID owner = UUID.randomUUID();
        Line line = line(7.0);
        line.setOwner(owner);

        when(vault.has(player, 7.0)).thenReturn(true);
        when(vault.withdraw(player, 7.0)).thenReturn(true);
        when(vault.deposit(owner, 7.0)).thenReturn(true);

        TicketService service = new TicketService(() -> vault, () -> true);

        assertTrue(service.checkCanBoard(player, line).canBoard());
        verify(vault, never()).withdraw(player, 7.0);

        TicketService.TicketTransaction transaction = service.createTransaction(player, line);
        assertEquals(TicketChargeStatus.CHARGED, service.charge(transaction));
        assertTrue(transaction.isCharged());
        verify(vault).withdraw(player, 7.0);
        verify(vault).deposit(owner, 7.0);
    }

    @Test
    void shouldReportTransactionFailureWhenWithdrawFails() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        when(vault.has(player, 3.0)).thenReturn(true);
        when(vault.withdraw(player, 3.0)).thenReturn(false);

        TicketService service = new TicketService(() -> vault, () -> true);
        TicketService.TicketTransaction transaction = service.createTransaction(player, line(3.0));

        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.charge(transaction));
        assertFalse(transaction.isCharged());
    }

    @Test
    void shouldEstimateMinimumPriceForDistanceMode() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        TicketService service = new TicketService(() -> vault, () -> true);

        Line line = new Line("red", "Red");
        PriceRule rule = new PriceRule(PriceRule.PricingMode.DISTANCE, 0.0);
        rule.setPerBlockRate(0.5);
        line.setPriceRule(rule);

        when(vault.has(player, 0.5)).thenReturn(true);

        assertTrue(service.checkCanBoard(player, line).canBoard());
    }

    @Test
    void shouldBlockBoardingIfCantAffordEstimatedMinimum() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        TicketService service = new TicketService(() -> vault, () -> true);

        Line line = new Line("red", "Red");
        PriceRule rule = new PriceRule(PriceRule.PricingMode.INTERVAL, 2.0);
        rule.setPerIntervalRate(5.0);
        line.setPriceRule(rule);

        when(vault.has(player, 7.0)).thenReturn(false);

        assertFalse(service.checkCanBoard(player, line).canBoard());
    }

    @Test
    void shouldOnlyChargeBasePriceForBoarding() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        when(vault.has(player, 3.0)).thenReturn(true);
        // No owner on this line, so the fare goes through the economy.account route.
        when(vault.chargeToAccount(player, 3.0)).thenReturn(true);
        when(vault.format(3.0)).thenReturn("$3.00");

        TicketService service = new TicketService(() -> vault, () -> true);

        Line line = new Line("red", "Red");
        PriceRule rule = new PriceRule(PriceRule.PricingMode.DISTANCE, 3.0);
        rule.setPerBlockRate(0.5);
        line.setPriceRule(rule);

        TicketService.TicketTransaction txn = service.createTransaction(player, line);
        assertEquals(3.0, txn.getPrice());

        assertEquals(TicketChargeStatus.CHARGED, service.charge(txn));
        verify(vault).chargeToAccount(player, 3.0);
    }

    @Test
    void shouldRouteFareToTheConfiguredAccountWhenTheLineHasNoOwner() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        Line unowned = line(6.0);

        when(vault.has(player, 6.0)).thenReturn(true);
        when(vault.chargeToAccount(player, 6.0)).thenReturn(true);

        TicketService service = new TicketService(() -> vault, () -> true);
        TicketService.TicketTransaction transaction = service.createTransaction(player, unowned);

        assertEquals(TicketChargeStatus.CHARGED, service.charge(transaction));
        assertTrue(transaction.isCharged());
        // The fare used to be withdrawn and destroyed; it is now withdrawn and banked in one step.
        verify(vault).chargeToAccount(player, 6.0);
        verify(vault, never()).withdraw(player, 6.0);
    }

    @Test
    void shouldStillPayTheOwnerAndNeverTheAccountWhenTheLineHasOne() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        UUID owner = UUID.randomUUID();
        Line owned = line(9.0);
        owned.setOwner(owner);

        when(vault.has(player, 9.0)).thenReturn(true);
        when(vault.withdraw(player, 9.0)).thenReturn(true);
        when(vault.deposit(owner, 9.0)).thenReturn(true);

        TicketService service = new TicketService(() -> vault, () -> true);

        assertEquals(TicketChargeStatus.CHARGED, service.chargePrice(player, owned, 9.0));
        verify(vault).deposit(owner, 9.0);
        verify(vault, never()).chargeToAccount(player, 9.0);
    }

    private VaultIntegration enabledVault() {
        VaultIntegration vault = mock(VaultIntegration.class);
        when(vault.isEnabled()).thenReturn(true);
        when(vault.format(5.0)).thenReturn("$5.00");
        when(vault.format(7.0)).thenReturn("$7.00");
        return vault;
    }

    @Test
    void shouldRefundFailedOwnerPayoutAndNeverRetrySameTransaction() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        UUID playerId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(playerId);
        when(vault.has(player, 7)).thenReturn(true);
        when(vault.withdraw(player, 7)).thenReturn(true);
        when(vault.deposit(owner, 7)).thenReturn(false);
        when(vault.deposit(playerId, 7)).thenReturn(true);
        FareJournal journal = new FareJournal();
        TicketService service = new TicketService(() -> vault, () -> true, journal);
        Line line = line(7);
        line.setOwner(owner);
        TicketService.TicketTransaction transaction = service.createTransaction(player, line);
        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.charge(transaction));
        assertEquals("REFUNDED", journal.get(transaction.getOperationId()).getStage());
        assertFalse(journal.hasUnresolved(playerId));
        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.charge(transaction));
        verify(vault).withdraw(player, 7);
        verify(vault).deposit(playerId, 7);
    }

    @Test
    void shouldKeepUnknownDepositForReviewWithoutRefundOrSecondWithdrawal() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        UUID playerId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(playerId);
        when(vault.has(player, 7)).thenReturn(true);
        when(vault.withdraw(player, 7)).thenReturn(true);
        when(vault.deposit(owner, 7)).thenThrow(new IllegalStateException("result unknown"));
        FareJournal journal = new FareJournal();
        TicketService service = new TicketService(() -> vault, () -> true, journal);
        Line line = line(7);
        line.setOwner(owner);
        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.chargePrice(player, line, 7));
        assertTrue(journal.hasUnresolved(playerId));
        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.chargePrice(player, line, 7));
        verify(vault).withdraw(player, 7);
        verify(vault, never()).deposit(playerId, 7);
    }

    @Test
    void shouldKeepThrowingWithdrawalForReviewWithoutTryingPayout() {
        VaultIntegration vault = enabledVault();
        Player player = player();
        UUID playerId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(playerId);
        when(vault.has(player, 7)).thenReturn(true);
        when(vault.withdraw(player, 7)).thenThrow(new IllegalStateException("result unknown"));
        FareJournal journal = new FareJournal();
        TicketService service = new TicketService(() -> vault, () -> true, journal);
        Line line = line(7); line.setOwner(owner);
        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.chargePrice(player, line, 7));
        assertTrue(journal.hasUnresolved(playerId));
        assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.chargePrice(player, line, 7));
        verify(vault).withdraw(player, 7);
        verify(vault, never()).deposit(owner, 7);
        verify(vault, never()).deposit(playerId, 7);
    }

    @Test
    void shouldBlockNewChargesWhenRefundIsDeclinedOrThrows() {
        for (boolean throwing : new boolean[] {false, true}) {
            VaultIntegration vault = enabledVault();
            Player player = player();
            UUID playerId = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            when(player.getUniqueId()).thenReturn(playerId);
            when(vault.has(player, 7)).thenReturn(true);
            when(vault.withdraw(player, 7)).thenReturn(true);
            when(vault.deposit(owner, 7)).thenReturn(false);
            if (throwing) when(vault.deposit(playerId, 7)).thenThrow(new IllegalStateException("result unknown"));
            else when(vault.deposit(playerId, 7)).thenReturn(false);
            FareJournal journal = new FareJournal();
            TicketService service = new TicketService(() -> vault, () -> true, journal);
            Line line = line(7); line.setOwner(owner);
            TicketService.TicketTransaction transaction = service.createTransaction(player, line);
            assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.charge(transaction));
            assertEquals("REVIEW_REQUIRED", journal.get(transaction.getOperationId()).getStage());
            assertTrue(journal.hasUnresolved(playerId));
            assertEquals(TicketChargeStatus.TRANSACTION_FAILED, service.chargePrice(player, line, 7));
            verify(vault).withdraw(player, 7);
            verify(vault).deposit(playerId, 7);
        }
    }

    private Player player() {
        return mock(Player.class);
    }

    private Line line(double price) {
        Line line = new Line("red", "Red");
        line.setTicketPrice(price);
        return line;
    }
}
