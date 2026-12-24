package org.cubexmc.contract.service;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.cubexmc.contract.ContractPlugin;
import org.cubexmc.contract.config.LanguageManager;
import org.cubexmc.contract.economy.EconomyService;
import org.cubexmc.contract.integration.regions.RegionFundingMetadata;
import org.cubexmc.contract.model.Asset;
import org.cubexmc.contract.model.Contract;
import org.cubexmc.contract.model.ContractStatus;
import org.cubexmc.contract.model.ContractType;
import org.cubexmc.contract.model.Participant;
import org.cubexmc.contract.model.ParticipantRole;
import org.cubexmc.contract.model.PayoutCondition;
import org.cubexmc.contract.model.PayoutRule;
import org.cubexmc.contract.storage.BatchAcceptanceStore;
import org.cubexmc.contract.storage.ContractStorage;
import org.cubexmc.contract.storage.EventLog;
import org.cubexmc.contract.storage.PendingTransactionStore;
import org.cubexmc.core.CubexLogger;
import org.cubexmc.core.CubexText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Every ending of a two-party contract may only move money that was really escrowed:
 * nobody is paid for a stake they never deposited, and no deposited stake disappears.
 */
class EscrowConservationTest {
    private static final BigDecimal START = new BigDecimal("1000.00");
    private static final BigDecimal STAKE = new BigDecimal("100.00");

    @TempDir
    Path directory;

    private final UUID alice = new UUID(0, 1);
    private final UUID bob = new UUID(0, 2);
    private final UUID judge = new UUID(0, 3);
    private final Map<UUID, BigDecimal> balances = new HashMap<>();
    private boolean depositsFail;
    private ContractStorage storage;
    private ContractService service;

    @BeforeEach
    void setUp() {
        ContractPlugin plugin = mock(ContractPlugin.class, RETURNS_DEEP_STUBS);
        CubexLogger logger = new CubexLogger(Logger.getAnonymousLogger());
        LanguageManager lang = mock(LanguageManager.class);
        when(plugin.log()).thenReturn(logger);
        when(plugin.text()).thenReturn(new CubexText());
        when(plugin.lang()).thenReturn(lang);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(lang.ui(anyString(), anyMap())).thenAnswer(call -> call.getArgument(0));
        balances.put(alice, START);
        balances.put(bob, START);
        storage = new ContractStorage(directory.resolve("contract.yml").toFile(), logger);
        PendingTransactionStore pending = new PendingTransactionStore(directory.resolve("pending.yml").toFile(), logger);
        service = new ContractService(plugin, storage, ledger(), pending, mock(EventLog.class), mock(BatchAcceptanceStore.class));
    }

    private EconomyService ledger() {
        EconomyService economy = mock(EconomyService.class);
        when(economy.has(any(), any())).thenReturn(true);
        when(economy.format(any())).thenAnswer(call -> call.getArgument(0).toString());
        when(economy.withdraw(any(), any())).thenAnswer(call -> {
            balances.merge(((Player) call.getArgument(0)).getUniqueId(), ((BigDecimal) call.getArgument(1)).negate(), BigDecimal::add);
            return EconomyService.TransactionResult.ok();
        });
        when(economy.deposit(any(), any())).thenAnswer(call -> {
            if (depositsFail) return EconomyService.TransactionResult.fail("provider error");
            balances.merge(call.getArgument(0), call.getArgument(1), BigDecimal::add);
            return EconomyService.TransactionResult.ok();
        });
        return economy;
    }

    private Player player(UUID id, String name) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.hasPermission(anyString())).thenReturn(true);
        return player;
    }

    private Player alice() { return player(alice, "Alice"); }

    private Player bob() { return player(bob, "Bob"); }

    private Player judge() { return player(judge, "Judge"); }

    /** Alice has paid her stake; Bob has not answered yet. */
    private Contract invited(ContractType type) {
        long now = System.currentTimeMillis();
        long deadline = now + 86_400_000L;
        BigDecimal commission = new BigDecimal("5");
        Contract contract = switch (type) {
            case WAGER -> Contract.createWager("c1", alice, "Alice", bob, "Bob", judge, "Judge", "t", "d", STAKE, commission, now, deadline);
            case PARTNERSHIP -> Contract.createPartnership("c1", alice, "Alice", bob, "Bob", STAKE, STAKE, commission, "t", "d", now, deadline);
            case SALE -> Contract.createSale("c1", alice, "Alice", bob, "Bob", List.of(Asset.money(STAKE)), List.of(Asset.money(STAKE)), "t", "d", now, deadline);
            default -> throw new IllegalArgumentException(type.name());
        };
        if (type != ContractType.WAGER) {
            contract.arbiter(new Participant(ParticipantRole.MEDIATOR, judge, "Judge", List.of()));
        }
        balances.merge(alice, STAKE.negate(), BigDecimal::add);
        storage.put(contract);
        return contract;
    }

    private Contract running(ContractType type) {
        Contract contract = invited(type);
        assertTrue(service.accept(bob(), contract).success());
        assertBalances("900.00", "900.00");
        return contract;
    }

    /** A record written by an earlier build, which let a party dispute before the other had paid. */
    private Contract disputedBeforeAcceptance(ContractType type) {
        Contract contract = invited(type);
        contract.metadata.put("dispute-by", alice.toString());
        contract.metadata.put("dispute-prev-status", ContractStatus.PENDING_ACCEPT.name());
        contract.status(ContractStatus.DISPUTED);
        return contract;
    }

    private void assertBalances(String aliceBalance, String bobBalance) {
        assertEquals(new BigDecimal(aliceBalance), balances.get(alice), "Alice");
        assertEquals(new BigDecimal(bobBalance), balances.get(bob), "Bob");
    }

    @ParameterizedTest
    @EnumSource(value = ContractType.class, names = {"WAGER", "PARTNERSHIP", "SALE"})
    void nobodyCanDisputeAnInvitationThatWasNotAccepted(ContractType type) {
        Contract contract = invited(type);

        assertFalse(service.dispute(alice(), contract, "x").success());
        assertFalse(service.dispute(bob(), contract, "x").success());

        assertEquals(ContractStatus.PENDING_ACCEPT, contract.status());
    }

    @ParameterizedTest
    @EnumSource(value = ContractType.class, names = {"WAGER", "PARTNERSHIP", "SALE"})
    void adminRefundOfAnUnacceptedInvitationPaysOnlyItsCreator(ContractType type) {
        Contract contract = invited(type);

        assertTrue(service.adminRefund(contract, "admin").success());

        assertBalances("1000.00", "1000.00");
        assertEquals(ContractStatus.CANCELLED, contract.status());
    }

    @ParameterizedTest
    @EnumSource(value = ContractType.class, names = {"WAGER", "PARTNERSHIP", "SALE"})
    void adminPayIsRefusedUntilBothSidesPaid(ContractType type) {
        Contract contract = invited(type);

        assertFalse(service.adminPay(contract, "admin").success());

        assertBalances("900.00", "1000.00");
        assertEquals(ContractStatus.PENDING_ACCEPT, contract.status());
    }

    @ParameterizedTest
    @CsvSource({"PARTNERSHIP,a", "PARTNERSHIP,b", "PARTNERSHIP,pay", "SALE,a", "SALE,b", "SALE,pay", "WAGER,a", "WAGER,b"})
    void aMediatorCannotAwardAStakeThatWasNeverPaid(ContractType type, String decision) {
        Contract contract = disputedBeforeAcceptance(type);

        assertFalse(service.mediate(judge(), contract, decision).success());

        assertBalances("900.00", "1000.00");
    }

    @ParameterizedTest
    @EnumSource(value = ContractType.class, names = {"WAGER", "PARTNERSHIP", "SALE"})
    void aMediatorRefundOfAnUnpaidContractReturnsOnlyTheCreatorsStake(ContractType type) {
        Contract contract = disputedBeforeAcceptance(type);

        assertTrue(service.mediate(judge(), contract, "refund").success());

        assertBalances("1000.00", "1000.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "mediator"})
    void refundingARunningWagerReturnsBothStakes(String actor) {
        Contract contract = running(ContractType.WAGER);

        ServiceResult result = actor.equals("admin")
            ? service.adminRefund(contract, "admin")
            : service.mediate(judge(), contract, "refund");

        assertTrue(result.success());
        assertBalances("1000.00", "1000.00");
    }

    @Test
    void aWagerSavedByAnEarlierBuildAlsoReturnsBothStakes() {
        Contract saved = running(ContractType.WAGER);
        List<PayoutRule> earlierRules = saved.payouts().stream()
            .filter(rule -> rule.condition() != PayoutCondition.FAILURE || rule.source() == ParticipantRole.PARTY_A)
            .toList();
        Contract contract = new Contract(saved.id(), saved.type(), "t", "d", saved.participants(), saved.arbiter(),
            saved.resolutionRule(), earlierRules, saved.status(), saved.createdAt(), null, saved.acceptedAt(), null, null,
            saved.expiresAt(), null, null, List.of(), List.of(), List.of());

        assertTrue(service.adminRefund(contract, "admin").success());

        assertBalances("1000.00", "1000.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"alice", "bob"})
    void askingToCancelARunningWagerLeavesTheDecisionToTheArbiter(String who) {
        Contract contract = running(ContractType.WAGER);

        assertTrue(service.cancel(who.equals("bob") ? bob() : alice(), contract).success());

        assertEquals(ContractStatus.DISPUTED, contract.status());
        assertBalances("900.00", "900.00");
        assertTrue(service.resolveWager(judge(), contract, "a").success());
        assertBalances("1090.00", "900.00");
    }

    @Test
    void aLosingSideCannotBlockTheRulingWithADispute() {
        Contract contract = running(ContractType.WAGER);
        assertTrue(service.dispute(bob(), contract, "unfair").success());

        assertTrue(service.resolveWager(judge(), contract, "a").success());

        assertEquals(ContractStatus.COMPLETED, contract.status());
        assertBalances("1090.00", "900.00");
    }

    @Test
    void aWagerLockedByAMatchCannotBeDisputedOrCancelledByAParty() {
        Contract contract = running(ContractType.WAGER);
        contract.metadata.put(RegionFundingMetadata.REGION_ID, "arena");

        assertFalse(service.dispute(bob(), contract, "x").success());
        assertFalse(service.cancel(alice(), contract).success());
        assertFalse(service.cancel(bob(), contract).success());

        assertEquals(ContractStatus.IN_PROGRESS, contract.status());
        assertBalances("900.00", "900.00");
    }

    @ParameterizedTest
    @EnumSource(value = ContractType.class, names = {"WAGER", "PARTNERSHIP", "SALE"})
    void playersCannotSettleAgainAfterAnUncertainPayout(ContractType type) {
        Contract contract = running(type);
        assertTrue(service.dispute(bob(), contract, "x").success());
        depositsFail = true;
        assertFalse(service.mediate(judge(), contract, "refund").success());
        depositsFail = false;

        assertFalse(service.withdrawDispute(bob(), contract).success());
        assertFalse(service.mediate(judge(), contract, "refund").success());
        assertFalse(service.mediate(judge(), contract, "a").success());
        assertFalse(service.resolveWager(judge(), contract, "a").success());

        assertEquals(ContractStatus.DISPUTED, contract.status());
        assertBalances("900.00", "900.00");
        assertTrue(service.adminRefund(contract, "admin").success(), "an admin can still finish it after checking");
        assertBalances("1000.00", "1000.00");
    }
}
