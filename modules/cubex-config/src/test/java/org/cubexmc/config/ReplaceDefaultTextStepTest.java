package org.cubexmc.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ReplaceDefaultTextStepTest {
    private final ReplaceDefaultTextStep step = new ReplaceDefaultTextStep(
            2, 3, "Fix texts", Map.of(
                    "help.a", Map.of("old zh", "new zh", "old en", "new en"),
                    "help.b", Map.of("old", "new"),
                    "help.c", Map.of("old", "new")));

    @Test
    void replacesOldDefaultsAndKeepsCustomOrMissingTexts() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("help.a", "old en");
        yaml.set("help.b", "written by the owner");
        MigrationContext context = mock(MigrationContext.class);
        when(context.yaml()).thenReturn(yaml);

        step.migrate(context);

        assertEquals("new en", yaml.getString("help.a"));
        assertEquals("written by the owner", yaml.getString("help.b"));
        assertFalse(yaml.contains("help.c"));
        assertEquals(2, step.fromVersion());
        assertEquals(3, step.toVersion());
    }
}
