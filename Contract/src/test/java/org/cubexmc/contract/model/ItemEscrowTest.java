package org.cubexmc.contract.model;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItemEscrowTest {
    private ItemStack stack(Material material, int amount) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(material);
        when(item.getAmount()).thenReturn(amount);
        when(item.clone()).thenReturn(item);
        return item;
    }

    private Contract service() {
        return Contract.createService("items", UUID.randomUUID(), "Owner", "Items", "description",
            BigDecimal.ZERO, List.of(stack(Material.DIAMOND, 4)), BigDecimal.ZERO, BigDecimal.ZERO,
            1_000L, 2_000L, null);
    }

    @Test
    void servicePoolsReadTheCurrentParticipantItems() {
        Contract contract = service();
        Participant owner = contract.participant(ParticipantRole.OWNER).orElseThrow();
        owner.stake(List.of(Asset.item(stack(Material.EMERALD, 7))));

        assertEquals(Material.EMERALD, contract.rewardItems().get(0).getType());
        assertEquals(7, contract.rewardItemCount());
        assertEquals(7, contract.escrowedItems(ParticipantRole.OWNER).get(0).getAmount());
    }

    @Test
    void deliveryWritesUpdateParticipantEscrowWithoutChangingOtherAssets() {
        Contract contract = service();
        Participant contractor = contract.participant(ParticipantRole.CONTRACTOR).orElseThrow();
        contractor.addStake(Asset.money(new BigDecimal("12.00")));
        contractor.addStake(Asset.landPermission("world:claim"));

        contract.addDeliveryItems(List.of(stack(Material.STONE, 8)));
        contract.addDeliveryItems(List.of(stack(Material.DIRT, 3)));

        assertEquals(11, contractor.itemStakeAmount());
        assertEquals(11, contract.deliveryItemCount());
        assertEquals(new BigDecimal("12.00"), contractor.moneyStake());
        assertTrue(contractor.stake().stream().anyMatch(a -> a.kind() == AssetKind.LAND_PERMISSION));
    }

    @Test
    void drainingAPoolRetainsItsLabelButCannotRouteItsPhysicalItemsAgain() {
        Contract contract = service();
        Participant owner = contract.participant(ParticipantRole.OWNER).orElseThrow();
        String label = owner.stake().get(0).reference();

        contract.clearRewardItems();

        assertFalse(contract.hasRewardItems());
        assertTrue(owner.itemStake().isEmpty());
        assertEquals(label, owner.stake().get(0).reference());
        assertEquals(1, owner.itemStakeCount());
        assertTrue(ItemClaimPlan.route(contract, contract.payoutsFor(PayoutCondition.SUCCESS)).isEmpty());
    }

    @Test
    void legacyPoolHydratesDisplayOnlyStakeOnce() {
        Contract original = service();
        Participant owner = original.participant(ParticipantRole.OWNER).orElseThrow();
        owner.stake(List.of(Asset.item("Custom legacy reward label")));
        Contract legacy = new Contract("legacy", ContractType.SERVICE, "Legacy", "description",
            original.participants(), null, original.resolutionRule(), original.payouts(), ContractStatus.OPEN,
            1_000L, null, null, null, null, 2_000L, null, null, List.of(), List.of(),
            List.of(stack(Material.DIAMOND, 4)));

        assertEquals(4, legacy.participant(ParticipantRole.OWNER).orElseThrow().itemStakeAmount());
        assertEquals("Custom legacy reward label", owner.stake().get(0).reference());
        assertEquals(1, ItemClaimPlan.route(legacy, legacy.payoutsFor(PayoutCondition.SUCCESS)).claims()
            .get(ParticipantRole.CONTRACTOR).get(ParticipantRole.OWNER).size());
    }
}
