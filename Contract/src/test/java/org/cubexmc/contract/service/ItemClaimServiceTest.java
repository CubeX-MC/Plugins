package org.cubexmc.contract.service;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.cubexmc.contract.ContractPlugin;
import org.cubexmc.contract.config.LanguageManager;
import org.cubexmc.contract.economy.EconomyService;
import org.cubexmc.contract.model.*;
import org.cubexmc.contract.storage.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ItemClaimServiceTest {
    private final ContractPlugin plugin = mock(ContractPlugin.class);
    private final ContractStorage storage = mock(ContractStorage.class);
    private final ContractService service = new ContractService(plugin, storage, mock(EconomyService.class),
        mock(PendingTransactionStore.class), mock(EventLog.class), mock(BatchAcceptanceStore.class));
    private final UUID ownerId = UUID.randomUUID();
    private final UUID recipientId = UUID.randomUUID();
    private final Player player = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final ItemStack reward = mock(ItemStack.class);

    @BeforeEach
    void setup() {
        LanguageManager language = mock(LanguageManager.class);
        when(plugin.lang()).thenReturn(language);
        when(language.ui(anyString(), anyMap())).thenAnswer(call -> call.getArgument(0));
        when(player.getUniqueId()).thenReturn(recipientId);
        when(player.getName()).thenReturn("Recipient");
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getStorageContents()).thenReturn(new ItemStack[36]);
        when(inventory.addItem(any(ItemStack[].class))).thenReturn(new HashMap<>());
        when(reward.clone()).thenReturn(reward);
        when(reward.getType()).thenReturn(Material.DIAMOND);
        when(reward.getAmount()).thenReturn(4);
    }

    private Contract completedService() {
        Contract contract = Contract.createService("service-claim", ownerId, "Owner", "Items", "description",
            BigDecimal.ZERO, List.of(reward), BigDecimal.ZERO, BigDecimal.ZERO, 1_000L, 2_000L, null);
        contract.contractorUuid(recipientId);
        contract.status(ContractStatus.COMPLETED);
        contract.itemClaims(ItemClaimPlan.route(contract, contract.payoutsFor(PayoutCondition.SUCCESS)).claims());
        return contract;
    }

    @Test
    void successDrainsBothViewsAndASecondClaimDeliversNothing() throws IOException {
        Contract contract = completedService();

        assertTrue(service.claimDeliveryItems(player, contract).success());
        assertFalse(service.claimDeliveryItems(player, contract).success());

        assertTrue(contract.escrowedItems(ParticipantRole.OWNER).isEmpty());
        assertTrue(contract.participant(ParticipantRole.OWNER).orElseThrow().itemStake().isEmpty());
        assertFalse(contract.hasStoredItems());
        verify(inventory, times(1)).addItem(any(ItemStack[].class));
        verify(storage).save();
    }

    @Test
    void failedSaveRestoresClaimsEscrowAndInventoryBeforeRetry() throws IOException {
        Contract contract = completedService();
        List<Asset> terms = contract.participant(ParticipantRole.OWNER).orElseThrow().stake();
        doThrow(new IOException("disk full")).doNothing().when(storage).save();

        assertFalse(service.claimDeliveryItems(player, contract).success());

        assertEquals(terms, contract.participant(ParticipantRole.OWNER).orElseThrow().stake());
        assertEquals(4, contract.rewardItemCount());
        assertEquals(4, contract.itemClaims(ParticipantRole.CONTRACTOR).get(0).getAmount());
        verify(inventory).setStorageContents(any(ItemStack[].class));
        assertTrue(service.claimDeliveryItems(player, contract).success());
        assertFalse(contract.hasStoredItems());
    }

    @Test
    void inventoryFullLeavesBothViewsUntouched() throws IOException {
        Contract contract = completedService();
        when(inventory.addItem(any(ItemStack[].class))).thenReturn(new HashMap<>(java.util.Map.of(0, reward)));

        assertFalse(service.claimDeliveryItems(player, contract).success());

        assertEquals(4, contract.rewardItemCount());
        assertTrue(contract.hasItemClaims(ParticipantRole.CONTRACTOR));
        verify(storage, never()).save();
    }

    @Test
    void saleRefundClaimAlsoDrainsItsParticipantPayload() {
        Contract sale = Contract.createSale("sale-refund", recipientId, "Seller", ownerId, "Buyer",
            List.of(Asset.item(reward)), List.of(Asset.money(new BigDecimal("50.00"))),
            "Sale", "description", 1_000L, 2_000L);
        sale.status(ContractStatus.CANCELLED);
        sale.itemClaims(ItemClaimPlan.route(sale, sale.payoutsFor(PayoutCondition.FAILURE)).claims());

        assertTrue(service.claimDeliveryItems(player, sale).success());
        assertFalse(service.claimDeliveryItems(player, sale).success());
        assertTrue(sale.escrowedItems(ParticipantRole.PARTY_A).isEmpty());
    }

    @Test
    void deliverySaveFailureRestoresExactParticipantTermsAndProgress() throws IOException {
        Contract contract = Contract.createService("delivery-rollback", ownerId, "Owner", "Delivery", "description",
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 1_000L, Long.MAX_VALUE,
            ContractObjective.of(ObjectiveType.DELIVER_ITEM, "DIAMOND", 4));
        contract.contractorUuid(recipientId);
        contract.status(ContractStatus.IN_PROGRESS);
        Participant contractor = contract.participant(ParticipantRole.CONTRACTOR).orElseThrow();
        contractor.addStake(Asset.money(new BigDecimal("12.00")));
        List<Asset> originalTerms = contractor.stake();
        when(inventory.getStorageContents()).thenReturn(new ItemStack[]{reward});
        doThrow(new IOException("disk full")).when(storage).save();

        assertFalse(service.submit(player, contract).success());

        assertEquals(originalTerms, contractor.stake());
        assertEquals(0, contract.objective().progress());
        assertFalse(contract.hasDeliveryItems());
        assertEquals(ContractStatus.IN_PROGRESS, contract.status());
        verify(inventory, times(2)).setStorageContents(any(ItemStack[].class));
    }
}
