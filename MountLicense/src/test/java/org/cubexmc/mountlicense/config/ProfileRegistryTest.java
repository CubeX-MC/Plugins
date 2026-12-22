package org.cubexmc.mountlicense.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.cubexmc.mountlicense.MountLicensePlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileRegistryTest {

    @TempDir
    Path tempDir;

    @Test
    void loadSkipsUnknownEntityTypesWithoutDroppingValidEntries() throws Exception {
        Files.writeString(tempDir.resolve("vehicle-profiles.yml"), """
                profiles:
                  mixed:
                    entityTypes:
                      - HORSE
                      - NOT_A_REAL_ENTITY
                    features:
                      register: true
                      summon: true
                    requiresTamedOwner: true
                    requiresSaddle: true
                  futureOnly:
                    entityTypes:
                      - NOT_A_REAL_ENTITY
                    features:
                      register: true
                    requiresTamedOwner: false
                """);

        MountLicensePlugin plugin = mock(MountLicensePlugin.class);
        when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("ProfileRegistryTest"));

        ProfileRegistry registry = new ProfileRegistry(plugin);
        registry.load();

        assertNotNull(registry.byEntityType(EntityType.HORSE));
        assertTrue(registry.byId("mixed").matches(EntityType.HORSE));
        assertTrue(registry.byId("mixed").requiresSaddle());
        assertNotNull(registry.byId("futureOnly"));
        assertTrue(registry.byId("futureOnly").entityTypes().isEmpty());
        assertNull(registry.byEntityType(EntityType.PIG));
    }

    @Test
    void namesFromTheShippedFileAreSkippedQuietlyButTyposAreReported() throws Exception {
        Files.writeString(tempDir.resolve("vehicle-profiles.yml"), """
                profiles:
                  mine:
                    entityTypes: [HORSE, FUTURE_BEAST, HORSEE]
                """);
        List<LogRecord> records = new ArrayList<>();
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        MountLicensePlugin plugin = mock(MountLicensePlugin.class);
        when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        when(plugin.getLogger()).thenReturn(logger);
        when(plugin.getResource("vehicle-profiles.yml")).thenReturn(new ByteArrayInputStream(
                "profiles:\n  beast:\n    entityTypes: [FUTURE_BEAST]\n".getBytes(StandardCharsets.UTF_8)));

        new ProfileRegistry(plugin).load();

        List<String> warnings = records.stream().filter(r -> r.getLevel() == Level.WARNING).map(LogRecord::getMessage).toList();
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("HORSEE"));
        assertFalse(warnings.get(0).contains("FUTURE_BEAST"));
        assertTrue(records.stream().anyMatch(r -> r.getLevel() == Level.INFO && r.getMessage().contains("FUTURE_BEAST")));
    }

    /** Bukkit 1.20.5 renamed MINECART_CHEST to CHEST_MINECART; either spelling must work on either side. */
    @Test
    void renamedEntityTypesResolveUnderBothNames() {
        assertNotNull(EntityTypeNames.INSTANCE.resolve("CHEST_MINECART"));
        assertEquals(EntityTypeNames.INSTANCE.resolve("CHEST_MINECART"), EntityTypeNames.INSTANCE.resolve("minecart_chest"));
        assertNull(EntityTypeNames.INSTANCE.resolve("HORSEE"));
    }

    @Test
    void bundledDefaultProfilesCoverRideableEntityNames() {
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(
                Path.of("src/main/resources/vehicle-profiles.yml").toFile());

        assertTrue(cfg.getStringList("profiles.llama.entityTypes").contains("LLAMA"));
        assertTrue(cfg.getStringList("profiles.llama.entityTypes").contains("TRADER_LLAMA"));
        assertTrue(cfg.getStringList("profiles.pig.entityTypes").contains("PIG"));
        assertTrue(cfg.getStringList("profiles.strider.entityTypes").contains("STRIDER"));
        assertTrue(cfg.getStringList("profiles.camel.entityTypes").contains("CAMEL"));
        assertTrue(cfg.getStringList("profiles.camel.entityTypes").contains("CAMEL_HUSK"));
        assertTrue(cfg.getStringList("profiles.nautilus.entityTypes").contains("NAUTILUS"));
        assertTrue(cfg.getStringList("profiles.nautilus.entityTypes").contains("ZOMBIE_NAUTILUS"));
        assertTrue(cfg.getStringList("profiles.happy_ghast.entityTypes").contains("HAPPY_GHAST"));
        assertTrue(cfg.getBoolean("profiles.pig.requiresSaddle"));
        assertTrue(cfg.getBoolean("profiles.strider.requiresSaddle"));
    }
}
