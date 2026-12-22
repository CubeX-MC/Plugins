package org.cubexmc.railwayprobe;

import org.bukkit.*;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.Minecart;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.*;
import org.cubexmc.metro.service.*;
import org.cubexmc.metro.service.strategy.GlobalDispatchStrategy;
import org.cubexmc.metro.train.TrainInstance;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Two real services, production heartbeat and spawner, no manual train updates. */
public final class ServiceResourceProbe extends JavaPlugin {
    private Metro railway;
    private World world;
    private LineService first, second;
    private final List<String> lines = new ArrayList<>(), stops = new ArrayList<>();
    private PrintWriter report;
    private Object originalLead;
    @Override public void onEnable() {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                railway = (Metro) Bukkit.getPluginManager().getPlugin("Railway");
                check(railway != null && railway.isEnabled(), "Railway required");
                originalLead = railway.getConfig().get("train.physics-lead-kinematic");
                railway.getConfig().set("train.physics-lead-kinematic", true);
                getDataFolder().mkdirs();
                report = new PrintWriter(new File(getDataFolder(), "service-resources.csv"), StandardCharsets.UTF_8);
                report.println("case,ticks,blocked-spawns,first-spawns,second-spawns,remaining-carts,result");
                world = Bukkit.createWorld(new WorldCreator("railway_resource_probe_void").generateStructures(false)
                    .generator(new org.bukkit.generator.ChunkGenerator() {
                        @Override public ChunkData generateChunkData(World world, Random random, int x, int z, BiomeGrid biomes) {
                            return createChunkData(world);
                        }
                    }));
                check(world != null, "fixture world");
                for (int chunk = -1; chunk <= 4; chunk++) world.addPluginChunkTicket(chunk, 0, this);
                for (int x = -16; x <= 80; x++) {
                    for (int y = 65; y <= 67; y++) world.getBlockAt(x, y, 0).setType(Material.AIR, false);
                    world.getBlockAt(x, 63, 0).setType(Material.STONE, false);
                    world.getBlockAt(x, 64, 0).setType(Material.RAIL, false);
                    Rail data = (Rail) world.getBlockAt(x, 64, 0).getBlockData();
                    data.setShape(Rail.Shape.EAST_WEST); world.getBlockAt(x, 64, 0).setBlockData(data, false);
                }
                next(0);
            } catch (Exception ex) { fail(ex); }
        }, 20);
    }
    private void next(int index) throws Exception {
        clear();
        if (index == 3) { finish(); return; }
        TrainControlMode mode = TrainControlMode.valueOf(new String[]{"KINEMATIC", "REACTIVE", "LEASHED"}[index]);
        first = service(mode, false); second = service(mode, true);
        first.spawnTrain(org.cubexmc.metro.util.SchedulerUtil.getCurrentTick());
        check(first.getActiveTrains().size() == 1, "first real four-car spawn");
        new BukkitRunnable() {
            int ticks, blocked; boolean firstArrived, secondArrived; TrainInstance returning;
            @Override public void run() {
                try {
                    ticks++; check(ticks < 1000, "two-service timeout");
                    if (!first.getActiveTrains().isEmpty()) {
                        TrainInstance departing = first.getActiveTrains().get(0);
                        if (departing.getNavigator().getCurrentIndex() == 1) firstArrived = true;
                        second.spawnTrain(org.cubexmc.metro.util.SchedulerUtil.getCurrentTick()); blocked++;
                        check(second.getActiveTrains().isEmpty() && second.getTotalSpawns() == 0, "opposite spawn must remain blocked until whole consist cleanup");
                    } else if (returning == null) {
                        check(firstArrived, "first must reach actual terminal before cleanup");
                        second.spawnTrain(org.cubexmc.metro.util.SchedulerUtil.getCurrentTick());
                        check(second.getActiveTrains().size() == 1, "released resource must admit opposite train");
                        returning = second.getActiveTrains().get(0);
                    } else if (!second.getActiveTrains().isEmpty()) {
                        check(second.getActiveTrains().get(0) == returning, "no unexpected second spawn");
                        if (ticks % 10 == 0) getLogger().info("[ServiceResourceProbe] opposite observation ticks=" + ticks + " moving=" + returning.isMoving() + " index=" + returning.getNavigator().getCurrentIndex() + " lead=" + returning.getConsist().getLeadCar().getLocation());
                        if (returning.getNavigator().getCurrentIndex() == 1) secondArrived = true;
                    } else {
                        check(secondArrived && blocked > 100 && first.getTotalSpawns() == 1 && second.getTotalSpawns() == 1, "two opposite complete journeys: firstArrived=" + firstArrived + " secondArrived=" + secondArrived + " blocked=" + blocked + " spawns=" + first.getTotalSpawns() + "/" + second.getTotalSpawns());
                        long firstSpawns = first.getTotalSpawns(), secondSpawns = second.getTotalSpawns();
                        clear(); cancel(); int completedTicks = ticks, completedBlocked = blocked;
                        Bukkit.getScheduler().runTaskLater(ServiceResourceProbe.this, () -> {
                            try {
                                long remaining = world.getEntitiesByClass(Minecart.class).size();
                                check(remaining == 0, "resource fixture cart cleanup: " + world.getEntitiesByClass(Minecart.class).stream().map(cart -> cart.getLocation() + " dead=" + cart.isDead() + " valid=" + cart.isValid()).toList());
                                report.println(mode + "-opposite-unrecorded-lines-4," + completedTicks + "," + completedBlocked + "," + firstSpawns + "," + secondSpawns + "," + remaining + ",PASS"); report.flush();
                                getLogger().info("[ServiceResourceProbe] " + mode + " PASS blocked=" + completedBlocked + " ticks=" + completedTicks);
                                next(index + 1);
                            } catch (Exception ex) { fail(ex); }
                        }, 2);
                    }
                } catch (Exception ex) { cancel(); fail(ex); }
            }
        }.runTaskTimer(this, 1, 1);
    }
    private LineService service(TrainControlMode mode, boolean reverse) throws Exception {
        String id = "__rw_resource_" + UUID.randomUUID().toString().replace("-", ""); lines.add(id);
        Line line = new Line(id, id); line.setWorldName(world.getName()); line.setMaxSpeed(.4);
        line.setControlMode(mode); line.setEntityType("MINECART"); line.setServiceEnabled(true);
        for (int i = 0; i < 2; i++) {
            String stopId = id + "_" + i; stops.add(stopId); double x = (reverse ? 1 - i : i) * 60 + .5;
            Stop stop = new Stop(stopId, stopId); stop.setStopPointLocation(new Location(world, x, 64.0625, .5));
            stop.setLaunchYaw(reverse ? 90 : -90);
            stop.setCorner1(new Location(world, x - 2, 63, -2)); stop.setCorner2(new Location(world, x + 2, 68, 2));
            map(railway.getStopManager(), "stops").put(stopId, stop); line.addStop(stopId, -1);
        }
        map(railway.getLineManager(), "lines").put(id, line);
        LineService service = new LineService(railway, railway.getLineServiceManager(), id, 120, 20, 4, new GlobalDispatchStrategy());
        service.markDeparture(org.cubexmc.metro.util.SchedulerUtil.getCurrentTick()); // prevent scheduled re-spawn; both explicit calls use production spawner
        railway.getLineServiceManager().registerService(id, service); return service;
    }
    @SuppressWarnings("unchecked") private Map<String, Object> map(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<String, Object>) field.get(owner);
    }
    private void clear() throws Exception {
        if (railway == null) return;
        for (String id : lines) { railway.getLineServiceManager().stopService(id); map(railway.getLineManager(), "lines").remove(id); }
        for (String id : stops) map(railway.getStopManager(), "stops").remove(id);
        lines.clear(); stops.clear(); first = null; second = null;
    }
    private void fail(Exception ex) {
        getLogger().log(java.util.logging.Level.SEVERE, "[ServiceResourceProbe] FAILED", ex);
        if (report != null) { report.println("acceptance-failures,1,0,0,0,0,FAIL"); report.flush(); }
        try { clear(); } catch (Exception cleanup) { ex.addSuppressed(cleanup); }
        finish();
    }
    private void finish() {
        if (railway != null) railway.getConfig().set("train.physics-lead-kinematic", originalLead);
        if (report != null) { report.close(); report = null; }
        if (world != null) for (int chunk = -1; chunk <= 4; chunk++) world.removePluginChunkTicket(chunk, 0, this);
        Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 20);
    }
    @Override public void onDisable() { try { clear(); } catch (Exception ex) { getLogger().log(java.util.logging.Level.SEVERE, "cleanup", ex); } }
    private static void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
}
