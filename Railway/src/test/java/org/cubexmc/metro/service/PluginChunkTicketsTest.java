package org.cubexmc.metro.service;

import static org.mockito.Mockito.*;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.cubexmc.metro.Metro;
import org.cubexmc.scheduler.CubexScheduler;
import org.cubexmc.scheduler.CubexTask;
import org.junit.jupiter.api.Test;

class PluginChunkTicketsTest {
    @Test void worldUuidIdentifiesTicketsAcrossWorldHandles() {
        World firstWorld = mock(World.class), sameWorld = mock(World.class), anotherWorld = mock(World.class);
        UUID worldId = UUID.randomUUID();
        when(firstWorld.getUID()).thenReturn(worldId);
        when(sameWorld.getUID()).thenReturn(worldId);
        when(anotherWorld.getUID()).thenReturn(UUID.randomUUID());
        org.junit.jupiter.api.Assertions.assertEquals(new PluginChunkTickets.Key(firstWorld, 0, 0), new PluginChunkTickets.Key(sameWorld, 0, 0));
        org.junit.jupiter.api.Assertions.assertNotEquals(new PluginChunkTickets.Key(firstWorld, 0, 0), new PluginChunkTickets.Key(anotherWorld, 0, 0));
    }
    @Test void releasesOnlyAfterLastOwnerAndKeepsWorldsIndependent() {
        Metro plugin = mock(Metro.class);
        CubexScheduler nativeScheduler = mock(CubexScheduler.class);
        when(plugin.getTaskScheduler$Railway()).thenReturn(nativeScheduler);
        when(nativeScheduler.runAtLocation(any(Location.class), any(Runnable.class)))
            .thenAnswer(call -> { call.getArgument(1, Runnable.class).run(); return mock(CubexTask.class); });
        World firstWorld = mock(World.class), secondWorld = mock(World.class);
        when(firstWorld.addPluginChunkTicket(0, 0, plugin)).thenReturn(true);
        when(secondWorld.addPluginChunkTicket(0, 0, plugin)).thenReturn(true);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        PluginChunkTickets tickets = new PluginChunkTickets(plugin);
        PluginChunkTickets.Key key = new PluginChunkTickets.Key(firstWorld, 0, 0);
        tickets.acquire(first, key);
        tickets.acquire(second, key);
        tickets.acquire(first, new PluginChunkTickets.Key(secondWorld, 0, 0));
        tickets.release(first, key);
        verify(firstWorld, never()).removePluginChunkTicket(0, 0, plugin);
        tickets.release(second, key);
        verify(firstWorld).removePluginChunkTicket(0, 0, plugin);
        verify(secondWorld, never()).removePluginChunkTicket(0, 0, plugin);
        verify(firstWorld, never()).setChunkForceLoaded(anyInt(), anyInt(), anyBoolean());
    }
}
