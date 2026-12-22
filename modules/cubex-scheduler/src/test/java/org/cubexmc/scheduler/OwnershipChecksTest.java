package org.cubexmc.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OwnershipChecksTest {
    @Test void oldSpigotFallbackRequiresPrimaryThreadAndNeverReadsEntityOrWorld() {
        Plugin plugin = mock(Plugin.class);
        Entity entity = mock(Entity.class);
        World world = mock(World.class);
        CubexScheduler scheduler = CubexScheduler.create(plugin);
        Location location = new Location(world, 16, 64, 0);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
            assertTrue(scheduler.ownsEntity(entity));
            assertTrue(scheduler.ownsLocation(location));
            bukkit.when(Bukkit::isPrimaryThread).thenReturn(false);
            assertFalse(scheduler.ownsEntity(entity));
            assertFalse(scheduler.ownsLocation(location));
            verifyNoInteractions(entity, world);
        }
    }
}
