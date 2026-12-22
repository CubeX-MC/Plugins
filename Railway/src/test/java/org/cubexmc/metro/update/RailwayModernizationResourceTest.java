package org.cubexmc.metro.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.cubexmc.config.MigrationContext;
import org.cubexmc.metro.Metro;
import org.junit.jupiter.api.Test;

class RailwayModernizationResourceTest {

    @Test
    void bundledConfigUsesV2OnlyForDisplayWhitelist() {
        YamlConfiguration config = load("config.yml");

        assertEquals(MetroMigrations.CONFIG_VERSION, config.getInt("config-version"));
        assertEquals("<aqua><stop_name>", config.getString("titles.stop_continuous.title"));
        assertEquals("<gold>☛ <bold>", config.getString("scoreboard.styles.current_stop"));
        assertEquals("VANILLA_MOMENTUM", config.getString("speed_control.mode"));
        assertEquals("NOTE,18,1.0,PLING,0", config.getStringList("sounds.departure.notes").get(0));
        assertFalse(config.contains("lines.name"), "data resources must not be folded into config migration");
    }

    @Test
    void bundledLanguageUsesMiniMessageAndEscapesLiteralUsage() {
        YamlConfiguration language = load("lang/en_US.yml");

        assertEquals(MetroMigrations.LANG_VERSION, language.getInt("lang-version"));
        assertEquals("<green>Successfully created line: <line_id>", language.getString("line.create_success"));
        assertEquals("<green>Successfully set line <line_id> color to: <color_code>Example text",
                language.getString("line.setcolor_success"));
        assertTrue(language.getString("line.usage_create").contains("\\<line_id>"));
        assertFalse(language.getString("line.usage_create").contains("&c"));
    }

    @Test
    void entityDefaultsRemainDataOnly() {
        YamlConfiguration entity = load("entity.yml");

        assertEquals(1.6, entity.getDouble("defaults.spacing"));
        assertEquals(0.0, entity.getDouble("defaults.height"));
        assertTrue(entity.getBoolean("entities.happy_ghast.harness"));
        assertFalse(entity.contains("lang-version"));
        assertFalse(entity.contains("config-version"));
    }

    @Test
    void configMigrationConvertsOnlyDisplayWhitelistAndMergesV2Defaults() throws Exception {
        Metro plugin = pluginWithResource("config.yml", """
                config-version: 2
                titles:
                  departure:
                    subtitle: '<green>Default <line_id>'
                speed_control:
                  mode: VANILLA_MOMENTUM
                """);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(new ByteArrayInputStream("""
                titles:
                  departure:
                    title: '&6{line_name}'
                speed_control:
                  mode: '&6NOT_DISPLAY_TEXT'
                """.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));

        new MetroConfigModernizationStep(plugin).migrate(new SimpleMigrationContext("config.yml", yaml));

        assertEquals("<gold><line_name>", yaml.getString("titles.departure.title"));
        assertEquals("<green>Default <line_id>", yaml.getString("titles.departure.subtitle"));
        assertEquals("&6NOT_DISPLAY_TEXT", yaml.getString("speed_control.mode"));
    }

    @Test
    void languageMigrationConvertsExistingKeysBeforeMergingV2Defaults() throws Exception {
        Metro plugin = pluginWithResource("lang/en_US.yml", """
                lang-version: 2
                new_default: '<green>Default <line_id>'
                """);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(new ByteArrayInputStream("""
                line:
                  create_success: '&aCreated {line_id}'
                """.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));

        new MetroLanguageModernizationStep(plugin).migrate(new SimpleMigrationContext("lang/en_US.yml", yaml));

        assertEquals("<green>Created <line_id>", yaml.getString("line.create_success"));
        assertEquals("<green>Default <line_id>", yaml.getString("new_default"));
    }

    @Test
    void serviceLanguageMigrationAddsDefaultsAndPreservesCustomText() throws Exception {
        Metro plugin = pluginWithResource("lang/en_US.yml", """
                gui:
                  line_settings:
                    service_toggle_lore: '<green>Default toggle'
                    service_edit_lore: '<gray>Default edit'
                """);
        YamlConfiguration yaml = yamlOf("""
                lang-version: 2
                gui:
                  line_settings:
                    service_toggle_lore: '<gold>My custom toggle'
                """);
        new RailwayServiceLanguageStep(plugin).migrate(new SimpleMigrationContext("lang/en_US.yml", yaml));
        assertEquals("<gold>My custom toggle", yaml.getString("gui.line_settings.service_toggle_lore"));
        assertEquals("<gray>Default edit", yaml.getString("gui.line_settings.service_edit_lore"));
        assertEquals(2, new MetroLanguageModernizationStep(plugin).toVersion());
        assertEquals(2, new RailwayServiceLanguageStep(plugin).fromVersion());
        assertEquals(3, new RailwayServiceLanguageStep(plugin).toVersion());
        assertEquals(3, new RailwayBrandingLanguageStep().fromVersion());
        assertEquals(4, new RailwayBrandingLanguageStep().toVersion());
        assertEquals(4, new RailwayHelpHeaderLanguageStep().fromVersion());
        assertEquals(MetroMigrations.LANG_VERSION, new RailwayHelpHeaderLanguageStep().toVersion());
    }

    @Test
    void brandingMigrationReplacesOnlyUntouchedMetroDefaults() {
        YamlConfiguration yaml = yamlOf("""
                lang-version: 3
                command:
                  help_header: '<green>===== Metro 管理员命令帮助 ====='
                gui:
                  main_menu:
                    title: '<gold>我的服务器标题'
                """);

        new RailwayBrandingLanguageStep().migrate(new SimpleMigrationContext("lang/zh_CN.yml", yaml));

        // Official default was left untouched -> upgraded to Railway branding.
        assertEquals("<green>===== Railway 管理员命令帮助 =====", yaml.getString("command.help_header"));
        // Operator-customized text must survive the migration untouched.
        assertEquals("<gold>我的服务器标题", yaml.getString("gui.main_menu.title"));
    }

    @Test
    void helpHeaderMigrationRenamesOnlyUntouchedMetroHeaders() {
        YamlConfiguration yaml = yamlOf("""
                lang-version: 4
                line:
                  help_header: '<green>===== Metro Line Management Commands ====='
                stop:
                  help_header: '<gold>Our stops'
                """);

        new RailwayHelpHeaderLanguageStep().migrate(new SimpleMigrationContext("lang/en_US.yml", yaml));

        assertEquals("<green>===== Railway Line Management Commands =====", yaml.getString("line.help_header"));
        assertEquals("<gold>Our stops", yaml.getString("stop.help_header"));
    }

    @Test
    void migrationStepsFormAnUnbrokenChainToTheCurrentConfigVersion() {
        Metro plugin = mock(Metro.class);

        assertEquals(1, new MetroConfigModernizationStep(plugin).fromVersion());
        assertEquals(new MetroConfigModernizationStep(plugin).toVersion(),
                new MetroEconomyAccountStep().fromVersion(),
                "a version with no step leaves upgraded servers without the new keys");
        assertEquals(MetroMigrations.CONFIG_VERSION, new MetroEconomyAccountStep().toVersion());
    }

    @Test
    void economyAccountStepAddsTheNewKeyWithoutChangingFares() {
        YamlConfiguration yaml = yamlOf("""
                config-version: 2
                economy:
                  enabled: true
                """);

        new MetroEconomyAccountStep().migrate(new SimpleMigrationContext("config.yml", yaml));

        // Empty = the pre-v3 behaviour (fares from unowned lines are destroyed).
        assertEquals("", yaml.getString("economy.account"));
        assertTrue(yaml.getBoolean("economy.enabled"));
    }

    @Test
    void economyAccountStepKeepsAnAccountTheOwnerAlreadyConfigured() {
        YamlConfiguration yaml = yamlOf("""
                config-version: 2
                economy:
                  account: 'name:cubex_bank'
                """);

        new MetroEconomyAccountStep().migrate(new SimpleMigrationContext("config.yml", yaml));

        assertEquals("name:cubex_bank", yaml.getString("economy.account"));
    }

    private YamlConfiguration yamlOf(String content) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
    }

    private YamlConfiguration load(String resourcePath) {
        InputStream inputStream = getClass().getClassLoader().getResourceAsStream(resourcePath);
        assertTrue(inputStream != null, () -> "Missing resource: " + resourcePath);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
    }

    private Metro pluginWithResource(String resourcePath, String content) {
        Metro plugin = mock(Metro.class);
        when(plugin.getResource(resourcePath)).thenAnswer(invocation ->
                new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
        return plugin;
    }

    private record SimpleMigrationContext(String resourcePath, YamlConfiguration yaml) implements MigrationContext {
        @Override
        public File file() {
            return new File(resourcePath);
        }

        @Override
        public void warning(String path, String message) {
        }

        @Override
        public void fail(String path, String message) {
            throw new AssertionError(path + ": " + message);
        }
    }
}
