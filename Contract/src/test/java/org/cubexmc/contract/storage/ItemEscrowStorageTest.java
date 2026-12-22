package org.cubexmc.contract.storage;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.cubexmc.contract.model.*;
import org.cubexmc.core.CubexLogger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

class ItemEscrowStorageTest {
    @TempDir Path tempDir;

    private ContractStorage storage() {
        return new ContractStorage(tempDir.resolve("contract.yml").toFile(),
            new CubexLogger(Logger.getAnonymousLogger()));
    }

    private Map<String, Object> payload(Material material, int amount) {
        return Map.of("type", material.name(), "amount", amount, "meta",
            Map.of("display-name", "Custom reward", "lore", List.of("Line one", "Line two"),
                "PublicBukkitValues", Map.of("contract:serial", "original-id")));
    }

    private ItemStack stack(Map<String, Object> payload) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(Material.valueOf(payload.get("type").toString()));
        when(item.getAmount()).thenReturn(((Number) payload.get("amount")).intValue());
        when(item.clone()).thenReturn(item);
        when(item.serialize()).thenReturn(payload);
        return item;
    }

    private Contract service(ItemStack reward) {
        return Contract.createService("stored-items", UUID.randomUUID(), "Owner", "Items", "description",
            BigDecimal.ZERO, List.of(reward), BigDecimal.ZERO, BigDecimal.ZERO, 1_000L, 2_000L, null);
    }

    private YamlConfiguration yaml() {
        return YamlConfiguration.loadConfiguration(tempDir.resolve("contract.yml").toFile());
    }

    private Contract reload() {
        try (MockedStatic<ItemStack> items = mockStatic(ItemStack.class)) {
            items.when(() -> ItemStack.deserialize(anyMap())).thenAnswer(call -> stack(call.getArgument(0)));
            ContractStorage loaded = storage();
            loaded.load();
            return loaded.findById("stored-items").orElseThrow();
        }
    }

    @Test
    void serviceWritesEachPhysicalPayloadOnceAndRoundTripsItsMetadata() throws IOException {
        Map<String, Object> reward = payload(Material.DIAMOND, 4);
        Map<String, Object> delivery = payload(Material.STONE, 32);
        Contract contract = service(stack(reward));
        contract.addDeliveryItems(List.of(stack(delivery)));
        ContractStorage store = storage();
        store.put(contract);
        store.save();

        List<Map<?, ?>> participants = yaml().getMapList("contracts.stored-items.participants");
        for (Map<?, ?> participant : participants) {
            for (Object raw : (List<?>) participant.get("stake")) {
                assertFalse(((Map<?, ?>) raw).containsKey("item"), "SERVICE payload belongs only in its legacy pool");
            }
        }
        Contract loaded = reload();
        assertEquals(reward, loaded.rewardItems().get(0).serialize());
        assertEquals(delivery, loaded.deliveryItems().get(0).serialize());
        assertEquals(reward, loaded.participant(ParticipantRole.OWNER).orElseThrow().itemStake().get(0).serialize());
        assertEquals(delivery, loaded.participant(ParticipantRole.CONTRACTOR).orElseThrow().itemStake().get(0).serialize());
    }

    @Test
    void legacyPoolsOverrideStaleDuplicatePayloadsAndRetainLabels() throws IOException {
        Contract contract = service(stack(payload(Material.DIAMOND, 4)));
        ContractStorage store = storage();
        store.put(contract);
        store.save();
        YamlConfiguration old = yaml();
        old.set("contracts.stored-items.participants", contract.participants().stream().map(Participant::toMap).toList());
        Map<String, Object> actual = payload(Material.EMERALD, 7);
        old.set("contracts.stored-items.reward-items", List.of(actual));
        old.save(tempDir.resolve("contract.yml").toFile());

        Contract loaded = reload();

        assertEquals(actual, loaded.rewardItems().get(0).serialize());
        assertEquals(actual, loaded.escrowedItems(ParticipantRole.OWNER).get(0).serialize());
        assertEquals("DIAMOND x 4", loaded.participant(ParticipantRole.OWNER).orElseThrow().stake().get(0).reference());
    }

    @Test
    void missingLegacyPoolNeverRevivesPreviouslyClaimedStakeOnRepeatedReload() throws IOException {
        Contract contract = service(stack(payload(Material.DIAMOND, 4)));
        contract.status(ContractStatus.COMPLETED);
        ContractStorage store = storage();
        store.put(contract);
        store.save();
        YamlConfiguration old = yaml();
        old.set("contracts.stored-items.participants", contract.participants().stream().map(Participant::toMap).toList());
        old.set("contracts.stored-items.reward-items", null);
        old.save(tempDir.resolve("contract.yml").toFile());

        Contract loaded = reload();
        assertFalse(loaded.hasStoredItems());
        assertTrue(loaded.escrowedItems(ParticipantRole.OWNER).isEmpty());
        assertTrue(loaded.participant(ParticipantRole.OWNER).orElseThrow().itemStake().isEmpty());
        store.put(loaded);
        store.save();
        assertFalse(reload().hasStoredItems());
        assertTrue(reload().escrowedItems(ParticipantRole.OWNER).isEmpty());
    }

    @Test
    void displayOnlyLegacyServiceRetainsItsPoolAcrossSaveAndReload() throws IOException {
        Contract contract = service(stack(payload(Material.DIAMOND, 4)));
        ContractStorage store = storage();
        store.put(contract);
        store.save();
        YamlConfiguration old = yaml();
        Map<String, Object> participant = new LinkedHashMap<>(contract.participants().get(0).toMap());
        participant.put("stake", List.of(Map.of("kind", "ITEM", "reference", "Legacy description")));
        old.set("contracts.stored-items.participants", List.of(participant, contract.participants().get(1).toMap()));
        old.save(tempDir.resolve("contract.yml").toFile());

        Contract loaded = reload();
        assertEquals(4, loaded.participant(ParticipantRole.OWNER).orElseThrow().itemStakeAmount());
        store.put(loaded);
        store.save();
        assertEquals("Legacy description", reload().participants().get(0).stake().get(0).reference());
        assertEquals(payload(Material.DIAMOND, 4), reload().rewardItems().get(0).serialize());
    }
}
