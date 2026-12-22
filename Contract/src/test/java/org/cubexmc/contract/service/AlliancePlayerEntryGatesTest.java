package org.cubexmc.contract.service;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.cubexmc.contract.ContractPlugin;
import org.cubexmc.contract.config.LanguageManager;
import org.cubexmc.contract.economy.EconomyService;
import org.cubexmc.contract.model.Contract;
import org.cubexmc.contract.model.ContractStatus;
import org.cubexmc.contract.storage.BatchAcceptanceStore;
import org.cubexmc.contract.storage.ContractStorage;
import org.cubexmc.contract.storage.EventLog;
import org.cubexmc.contract.storage.PendingTransactionStore;
import org.cubexmc.core.CubexLogger;
import org.cubexmc.core.CubexText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Player-entry gate proofs for CT-A02. The command and GUI only build a roster and a confirmation;
 * these tests pin the service behavior those entry points depend on: one withdrawal per signature,
 * approval only after every signature and only with permission, admin-only named breach, and
 * refunds that cover funded members only.
 */
class AlliancePlayerEntryGatesTest {
    @TempDir
    Path directory;

    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CARA = new UUID(0, 3);
    private static final BigDecimal OWNER_STAKE = new BigDecimal("10.00");
    private static final BigDecimal BOB_STAKE = new BigDecimal("20.00");
    private static final BigDecimal CARA_STAKE = new BigDecimal("30.00");

    private EconomyService economy;
    private ContractStorage storage;
    private ContractService service;
    private Player owner;
    private Player bob;
    private Player cara;

    @BeforeEach
    void setUp() {
        ContractPlugin plugin = mock(ContractPlugin.class);
        var logger = new CubexLogger(Logger.getAnonymousLogger());
        when(plugin.log()).thenReturn(logger);
        when(plugin.text()).thenReturn(new CubexText());
        LanguageManager lang = mock(LanguageManager.class);
        when(plugin.lang()).thenReturn(lang);
        when(lang.ui(anyString(), anyMap())).thenAnswer(invocation -> invocation.getArgument(0));
        YamlConfiguration config = new YamlConfiguration();
        config.set("economy.min-reward", 1.0);
        config.set("economy.max-reward", 1000.0);
        when(plugin.getConfig()).thenReturn(config);

        economy = mock(EconomyService.class);
        when(economy.has(any(), any())).thenReturn(true);
        when(economy.withdraw(any(), any())).thenReturn(EconomyService.TransactionResult.ok());
        when(economy.deposit(any(), any())).thenReturn(EconomyService.TransactionResult.ok());
        when(economy.format(any())).thenAnswer(invocation -> invocation.getArgument(0).toString());

        storage = new ContractStorage(directory.resolve("contract.yml").toFile(), logger);
        PendingTransactionStore pending = new PendingTransactionStore(directory.resolve("pending.yml").toFile(), logger);
        service = new ContractService(plugin, storage, economy, pending, mock(EventLog.class), mock(BatchAcceptanceStore.class));

        owner = player(OWNER, "Owner");
        bob = player(BOB, "Bob");
        cara = player(CARA, "Cara");
    }

    private Player player(UUID id, String name) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.hasPermission(anyString())).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        return player;
    }

    private Contract create() {
        try (var bukkit = mockStatic(Bukkit.class)) {
            OfflinePlayer bobOffline = mock(OfflinePlayer.class);
            when(bobOffline.getUniqueId()).thenReturn(BOB);
            when(bobOffline.getName()).thenReturn("Bob");
            when(bobOffline.isOnline()).thenReturn(true);
            OfflinePlayer caraOffline = mock(OfflinePlayer.class);
            when(caraOffline.getUniqueId()).thenReturn(CARA);
            when(caraOffline.getName()).thenReturn("Cara");
            when(caraOffline.isOnline()).thenReturn(true);
            bukkit.when(() -> Bukkit.getOfflinePlayer("Bob")).thenReturn(bobOffline);
            bukkit.when(() -> Bukkit.getOfflinePlayer("Cara")).thenReturn(caraOffline);
            ServiceResult result = service.createAlliance(
                owner, OWNER_STAKE, Map.of("Bob", BOB_STAKE, "Cara", CARA_STAKE), 1, "Alliance", "terms");
            assertTrue(result.success(), result.reason());
            return result.contract();
        }
    }

    private void fullSignature(Contract contract) {
        assertTrue(service.accept(bob, contract).success());
        assertTrue(service.accept(cara, contract).success());
        assertEquals(ContractStatus.IN_PROGRESS, contract.status());
    }

    @Test
    void duplicateSignatureFromThePlayerEntryWithdrawsTheStakeOnlyOnce() {
        Contract contract = create();

        assertTrue(service.accept(bob, contract).success());
        assertFalse(service.accept(bob, contract).success(), "clicking sign again must fail before any withdrawal");
        assertFalse(service.accept(bob, contract).success());

        verify(economy, times(1)).withdraw(bob, BOB_STAKE);
        verify(economy, times(1)).withdraw(owner, OWNER_STAKE);
        verify(economy, never()).withdraw(cara, CARA_STAKE);
    }

    @Test
    void approvalNeedsEverySignatureAndTheApprovePermission() {
        Contract contract = create();
        assertFalse(service.approve(owner, contract).success(), "approval before signatures must fail");

        assertTrue(service.accept(bob, contract).success());
        assertFalse(service.approve(owner, contract).success(), "approval before the last signature must fail");

        assertTrue(service.accept(cara, contract).success());
        Player denied = player(OWNER, "Owner");
        when(denied.hasPermission("contract.approve")).thenReturn(false);
        assertFalse(service.approve(denied, contract).success(), "approval requires contract.approve");

        assertTrue(service.approve(owner, contract).success());
        assertTrue(service.approve(cara, contract).success());
        ServiceResult last = service.approve(bob, contract);
        assertTrue(last.success());
        assertEquals(ContractStatus.COMPLETED, contract.status());
        assertEquals(0, new BigDecimal("60.00").compareTo(last.amount()));
        verify(economy, times(3)).deposit(any(), any());
    }

    @Test
    void namedBreachRulingRequiresAdminPermissionAndAFullySignedDispute() {
        Contract contract = create();
        fullSignature(contract);
        Player nonAdmin = player(CARA, "Cara");
        assertFalse(service.resolveAlliance(nonAdmin, contract, BOB).success(), "active alliance is not disputed");
        assertTrue(service.dispute(bob, contract, "breach").success());

        Player denied = player(CARA, "Cara");
        when(denied.hasPermission("contract.admin.settle")).thenReturn(false);
        assertFalse(service.resolveAlliance(denied, contract, BOB).success(), "requires contract.admin.settle");
        assertFalse(service.resolveAlliance(player(CARA, "Cara"), contract, UUID.randomUUID()).success());

        assertTrue(service.resolveAlliance(player(CARA, "Cara"), contract, BOB).success());
        assertEquals(ContractStatus.COMPLETED, contract.status());
        // The named defaulter (Bob) forfeits their principal; the other members split it.
        verify(economy, times(1)).deposit(eq(OWNER), any());
        verify(economy, times(1)).deposit(eq(CARA), any());
        verify(economy, never()).deposit(eq(BOB), any());
    }

    @Test
    void adminRefundBeforeAllSignaturesReturnsOnlyFundedMembers() {
        Contract contract = create();
        assertTrue(service.accept(bob, contract).success());

        assertTrue(service.adminRefund(contract, "Admin").success());

        assertEquals(ContractStatus.CANCELLED, contract.status());
        verify(economy, times(1)).deposit(eq(OWNER), any());
        verify(economy, times(1)).deposit(eq(BOB), any());
        verify(economy, never()).deposit(eq(CARA), any());
    }

    @Test
    void adminPayHasNoAlliancePathAndExplainsWhy() {
        Contract contract = create();

        ServiceResult result = service.adminPay(contract, "Admin");

        assertFalse(result.success());
        assertEquals("err-alliance-pay-blocked", result.reason());
        verify(economy, never()).deposit(any(), any());
    }

    @Test
    void eachCreateConfirmationFundsItsOwnContractExactlyOnce() {
        Contract first = create();
        Contract second = create();

        assertFalse(first.id().equals(second.id()), "each confirmation is an independent contract");
        assertEquals(2, storage.all().size());
        assertEquals(OWNER, first.ownerUuid());
        verify(economy, times(2)).withdraw(owner, OWNER_STAKE);
        assertTrue(first.allianceAgreement().signatures().containsKey(OWNER));
        assertTrue(second.allianceAgreement().signatures().containsKey(OWNER));
    }
}
