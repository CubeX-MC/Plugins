package org.cubexmc.railwayprobe;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.cubexmc.metro.model.RoutePoint;
import org.cubexmc.metro.service.BlockSectionManager;
import org.cubexmc.metro.service.PluginChunkTickets;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Test-only helpers shared by the 2026-10-17 Railway Paper probes.
 *
 * <p>Everything here inspects real production objects (through private-field reflection
 * where the plugin exposes no counters). It never changes Railway source behaviour.</p>
 */
final class ProbeSupport {
    private ProbeSupport() {
    }

    static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }

    static String sanitize(String value) {
        if (value == null) return "";
        return value.replace(',', ';').replace('\n', ' ').replace('\r', ' ').replace('|', '/');
    }

    static String detail(String... parts) {
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            if (builder.length() > 0) builder.append(';');
            builder.append(part);
        }
        return sanitize(builder.toString());
    }

    static double round3(double value) {
        if (!Double.isFinite(value)) return value;
        return Math.round(value * 1000.0) / 1000.0;
    }

    // ---------------------------------------------------------------- worlds

    static World createVoidWorld(String name) {
        World existing = Bukkit.getWorld(name);
        if (existing != null) return existing;
        World world = Bukkit.createWorld(new WorldCreator(name).generator(new ChunkGenerator() {
            @Override
            public ChunkData generateChunkData(World world, Random random, int chunkX, int chunkZ, BiomeGrid biome) {
                return createChunkData(world);
            }

            @Override
            public Location getFixedSpawnLocation(World world, Random random) {
                return new Location(world, 0.5, 66, 0.5);
            }
        }));
        if (world == null) throw new IllegalStateException("Cannot create probe world " + name);
        world.setAutoSave(false);
        world.setSpawnLocation(0, 66, 0);
        return world;
    }

    static void clearEntities(World world) {
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player)) entity.remove();
        }
    }

    static void makeTrack(JavaPlugin probe, World world, int railY, int z, int xFrom, int xTo) {
        for (int chunkX = xFrom >> 4; chunkX <= xTo >> 4; chunkX++) {
            world.addPluginChunkTicket(chunkX, z >> 4, probe);
        }
        for (int x = xFrom; x <= xTo; x++) {
            for (int y = railY + 1; y <= railY + 4; y++) {
                world.getBlockAt(x, y, z).setType(Material.AIR, false);
            }
            world.getBlockAt(x, railY - 1, z).setType(Material.STONE, false);
            world.getBlockAt(x, railY, z).setType(Material.RAIL, false);
            Rail data = (Rail) world.getBlockAt(x, railY, z).getBlockData();
            data.setShape(Rail.Shape.EAST_WEST);
            world.getBlockAt(x, railY, z).setBlockData(data, false);
        }
    }

    // ------------------------------------------------------------- route data

    static RoutePoint route(World world, double x, double y, double z) {
        return new RoutePoint(world.getName(), x, y, z);
    }

    static List<RoutePoint> straightRoute(World world, double xFrom, double xTo, double y, double z) {
        List<RoutePoint> points = new ArrayList<>();
        double step = xFrom <= xTo ? 1.0 : -1.0;
        for (double x = xFrom; step > 0 ? x <= xTo + 1.0e-9 : x >= xTo - 1.0e-9; x += step) {
            points.add(route(world, x, y, z));
        }
        return points;
    }

    static int wildcardCount(Set<String> keys) {
        int count = 0;
        for (String key : keys) {
            if (key.startsWith("track:") && key.endsWith(":*")) count++;
        }
        return count;
    }

    static boolean hasWildcard(Set<String> keys) {
        return wildcardCount(keys) > 0;
    }

    // ----------------------------------------------- block section reflection

    private static Map<String, Object> reservationMap(BlockSectionManager manager) {
        try {
            Field field = BlockSectionManager.class.getDeclaredField("occupiedKeys");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Object> reservations = (Map<String, Object>) field.get(manager);
            return reservations;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot inspect BlockSectionManager.occupiedKeys", ex);
        }
    }

    static int occupancy(BlockSectionManager manager) {
        return reservationMap(manager).size();
    }

    private static Object invokeAccessible(Object target, String method) {
        try {
            java.lang.reflect.Method declared = target.getClass().getMethod(method);
            declared.setAccessible(true);
            return declared.invoke(target);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot invoke " + target.getClass().getName() + "#" + method, ex);
        }
    }

    private static Set<String> reservationKeys(Object reservation) {
        @SuppressWarnings("unchecked")
        Set<String> keys = (Set<String>) invokeAccessible(reservation, "getKeys");
        return keys;
    }

    private static UUID reservationOwner(Object reservation) {
        return (UUID) invokeAccessible(reservation, "getOwner");
    }

    /** Every reserved key that belongs to the given world. */
    static Set<String> reservedKeysForWorld(BlockSectionManager manager, String worldName) {
        Set<String> result = new HashSet<>();
        String prefix = "track:" + worldName + ":";
        for (Object reservation : reservationMap(manager).values()) {
            for (String key : reservationKeys(reservation)) {
                if (key.startsWith(prefix)) result.add(key);
            }
        }
        return result;
    }

    /** Number of reservations that reference the given world. */
    static int occupancyForWorld(BlockSectionManager manager, String worldName) {
        int count = 0;
        String prefix = "track:" + worldName + ":";
        for (Object reservation : reservationMap(manager).values()) {
            for (String key : reservationKeys(reservation)) {
                if (key.startsWith(prefix)) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    /** Owner UUIDs of reservations that reference the given world. */
    static List<UUID> ownersForWorld(BlockSectionManager manager, String worldName) {
        List<UUID> owners = new ArrayList<>();
        String prefix = "track:" + worldName + ":";
        for (Object reservation : reservationMap(manager).values()) {
            for (String key : reservationKeys(reservation)) {
                if (key.startsWith(prefix)) {
                    owners.add(reservationOwner(reservation));
                    break;
                }
            }
        }
        return owners;
    }

    static String describeKeys(Set<String> keys, int limit) {
        StringBuilder builder = new StringBuilder();
        int count = 0;
        for (String key : keys) {
            if (count++ >= limit) {
                builder.append("...(+").append(keys.size() - limit).append(')');
                break;
            }
            if (builder.length() > 0) builder.append('+');
            builder.append(key);
        }
        return sanitize(builder.toString());
    }

    // ------------------------------------------------ chunk ticket reflection

    private static Map<Object, Set<UUID>> ticketOwners(PluginChunkTickets tickets) {
        try {
            Field field = PluginChunkTickets.class.getDeclaredField("owners");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<Object, Set<UUID>> owners = (Map<Object, Set<UUID>>) field.get(tickets);
            return owners;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot inspect PluginChunkTickets.owners", ex);
        }
    }

    private static Set<Object> ticketActive(PluginChunkTickets tickets) {
        try {
            Field field = PluginChunkTickets.class.getDeclaredField("active");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Set<Object> active = (Set<Object>) field.get(tickets);
            return active;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot inspect PluginChunkTickets.active", ex);
        }
    }

    private static String ticketKeyWorld(Object key) {
        World world = (World) invokeAccessible(key, "getWorld");
        return world == null ? null : world.getName();
    }

    static int ticketOwnerChunksForWorld(PluginChunkTickets tickets, World world) {
        int count = 0;
        for (Map.Entry<Object, Set<UUID>> entry : ticketOwners(tickets).entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) continue;
            if (world.getName().equals(ticketKeyWorld(entry.getKey()))) count++;
        }
        return count;
    }

    static int ticketActiveChunksForWorld(PluginChunkTickets tickets, World world) {
        int count = 0;
        for (Object key : ticketActive(tickets)) {
            if (world.getName().equals(ticketKeyWorld(key))) count++;
        }
        return count;
    }

    /** Physical check: chunks inside the region that currently hold a Railway plugin ticket. */
    static int railwayTicketChunksInRegion(World world, Plugin railway, int chunkX0, int chunkX1, int chunkZ0, int chunkZ1) {
        int count = 0;
        for (int chunkX = chunkX0; chunkX <= chunkX1; chunkX++) {
            for (int chunkZ = chunkZ0; chunkZ <= chunkZ1; chunkZ++) {
                java.util.Collection<Plugin> plugins = world.getPluginChunkTickets(chunkX, chunkZ);
                if (plugins != null && plugins.contains(railway)) count++;
            }
        }
        return count;
    }

    // --------------------------------------------------------------- entities

    static int nonPlayerEntities(World world) {
        int count = 0;
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Player) continue;
            count++;
        }
        return count;
    }

    static int railwayEntities(World world) {
        int count = 0;
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Player) continue;
            if (entity instanceof org.bukkit.entity.Minecart) {
                count++;
                continue;
            }
            if (entity.getType().name().equals("HAPPY_GHAST")) {
                count++;
                continue;
            }
            boolean tagged = entity.getPersistentDataContainer().getKeys().stream()
                .anyMatch(key -> key.getNamespace().equals("railway"));
            if (tagged) count++;
        }
        return count;
    }

    static Set<UUID> cartIds(Object service) {
        Set<UUID> ids = new HashSet<>();
        try {
            @SuppressWarnings("unchecked")
            List<Object> trains = (List<Object>) service.getClass().getMethod("getActiveTrains").invoke(service);
            for (Object train : trains) {
                Object consist = train.getClass().getMethod("getConsist").invoke(train);
                @SuppressWarnings("unchecked")
                List<Object> cars = (List<Object>) consist.getClass().getMethod("getCars").invoke(consist);
                for (Object cart : cars) {
                    ids.add((UUID) cart.getClass().getMethod("getUniqueId").invoke(cart));
                }
            }
            return ids;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot inspect train consist carts", ex);
        }
    }

    /** True while the given world has no entity other than online players. */
    static int entitiesForLog(World world) {
        return nonPlayerEntities(world);
    }
}
