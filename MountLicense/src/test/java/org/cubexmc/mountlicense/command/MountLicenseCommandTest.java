package org.cubexmc.mountlicense.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.cubexmc.mountlicense.MountLicensePlugin;
import org.cubexmc.mountlicense.lang.LanguageManager;
import org.cubexmc.mountlicense.model.VehicleRecord;
import org.junit.jupiter.api.Test;

class MountLicenseCommandTest {

    @Test
    void usePermissionCoversBasicQueryCommands() {
        assertTrue(MountLicenseCommand.requiresUsePermission("help"));
        assertTrue(MountLicenseCommand.requiresUsePermission("list"));
        assertTrue(MountLicenseCommand.requiresUsePermission("info"));
        assertTrue(MountLicenseCommand.requiresUsePermission("locate"));
        assertFalse(MountLicenseCommand.requiresUsePermission("recall"));
        assertFalse(MountLicenseCommand.requiresUsePermission("admin"));
    }

    @Test
    void listIsRejectedBeforeVehicleLookupWithoutUsePermission() {
        MountLicensePlugin plugin = mock(MountLicensePlugin.class);
        LanguageManager language = mock(LanguageManager.class);
        Player sender = mock(Player.class);
        Command command = mock(Command.class);

        when(plugin.languageManager()).thenReturn(language);
        when(sender.hasPermission("mountlicense.use")).thenReturn(false);

        MountLicenseCommand executor = new MountLicenseCommand(plugin);
        assertTrue(executor.onCommand(sender, command, "ml", new String[] {"list"}));

        verify(language).send(sender, "commands.no_permission");
        verify(plugin, never()).vehicleIndex();
    }

    @Test
    void adminReloadDelegatesToPluginReloadAll() {
        MountLicensePlugin plugin = mock(MountLicensePlugin.class);
        LanguageManager language = mock(LanguageManager.class);
        Player sender = mock(Player.class);
        Command command = mock(Command.class);

        when(plugin.languageManager()).thenReturn(language);
        when(sender.hasPermission("mountlicense.admin.reload")).thenReturn(true);
        when(plugin.reloadAll()).thenReturn(true);

        MountLicenseCommand executor = new MountLicenseCommand(plugin);
        assertTrue(executor.onCommand(sender, command, "ml", new String[] {"admin", "reload"}));

        verify(plugin).reloadAll();
        verify(language).send(sender, "admin.reload.success");
    }

    @Test
    void completionFollowsPermissionsAtEveryLevel() {
        Player sender = mock(Player.class);
        Command command = mock(Command.class);
        when(sender.hasPermission("mountlicense.admin.reload")).thenReturn(true);
        MountLicenseCommand executor = new MountLicenseCommand(mock(MountLicensePlugin.class));

        assertEquals(List.of("help", "admin"), executor.onTabComplete(sender, command, "ml", new String[] {""}));
        assertEquals(List.of("reload"), executor.onTabComplete(sender, command, "ml", new String[] {"admin", ""}));
        assertEquals(List.of(), executor.onTabComplete(sender, command, "ml", new String[] {"admin", "give", ""}));
    }

    @Test
    void shortPlatePrefersOwnVehiclesAndReportsAmbiguity() {
        UUID me = UUID.randomUUID();
        VehicleRecord mine = record("abc111", me);
        VehicleRecord strangers = record("abc222", UUID.randomUUID());
        VehicleRecord another = record("abc333", UUID.randomUUID());
        List<VehicleRecord> all = List.of(strangers, mine, another);

        assertEquals(List.of(mine), MountLicenseCommand.Companion.matchVehicles$MountLicense("ABC", me, all));
        assertEquals(List.of(strangers, another),
                MountLicenseCommand.Companion.matchVehicles$MountLicense("abc", UUID.randomUUID(), List.of(strangers, another)));
        assertEquals(List.of(), MountLicenseCommand.Companion.matchVehicles$MountLicense("", me, all));
    }

    private static VehicleRecord record(String shortId, UUID owner) {
        VehicleRecord record = mock(VehicleRecord.class);
        when(record.shortId()).thenReturn(shortId);
        when(record.vehicleId()).thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        when(record.ownerUuid()).thenReturn(owner);
        return record;
    }
}
