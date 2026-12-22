package org.cubexmc.railwayprobe;

import org.bukkit.*;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.*;
import org.cubexmc.metro.physics.CartPositionControl;
import org.cubexmc.metro.physics.ConnectedRailPath;
import org.cubexmc.metro.service.LineService;
import org.cubexmc.metro.service.strategy.GlobalDispatchStrategy;
import org.cubexmc.metro.train.*;
import org.cubexmc.metro.util.MinecartNmsUtil;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Java 17 / Spigot 1.18.2 compiled fixture for isolated, fresh server directories only. */
public final class CompatibilityProbe extends JavaPlugin {
    private Metro railway;
    private World world, destination;
    private PrintWriter report;
    private TrainInstance train;
    private Zombie rider;
    private final List<String> ids = new ArrayList<>();
    private int failures;
    private boolean finished;
    private Object spacing, nativeLead, leashType;

    @Override public void onEnable() {
        railway = (Metro) Bukkit.getPluginManager().getPlugin("Railway");
        Bukkit.getScheduler().runTaskLater(this, () -> { try { start(); } catch (Exception ex) { fail(ex); } }, 20);
    }
    private void start() throws Exception {
        getDataFolder().mkdirs();
        report = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(getDataFolder(), "compatibility.csv")), StandardCharsets.UTF_8), true);
        report.println("case,ticks,distance,max-spacing-error,remaining-owned-entities,result");
        getLogger().info("[CompatibilityProbe] platform=" + Bukkit.getVersion() + " java=" + System.getProperty("java.version"));
        spacing = railway.getConfig().get("train-spacing");
        nativeLead = railway.getConfig().get("train.physics-lead-kinematic");
        leashType = railway.getConfig().get("train.leash-mob-type");
        railway.getConfig().set("train-spacing", 1.6);
        railway.getConfig().set("train.physics-lead-kinematic", true);
        railway.getConfig().set("train.leash-mob-type", "PIG");
        world = newWorld("railway_compat_probe"); destination = newWorld("railway_compat_destination");
        for (int x = -5; x <= 10; x++) world.addPluginChunkTicket(x, 0, this);
        for (int x = -70; x <= 160; x++) {
            world.getBlockAt(x, 95, 0).setType(Material.STONE, false);
            world.getBlockAt(x, 96, 0).setType(Material.RAIL, false);
            Rail data = (Rail) world.getBlockAt(x, 96, 0).getBlockData(); data.setShape(Rail.Shape.EAST_WEST);
            world.getBlockAt(x, 96, 0).setBlockData(data, false);
        }
        Minecart cart = world.spawn(new Location(world, .5, 96.0625, .5), Minecart.class);
        Zombie passenger = world.spawn(cart.getLocation(), Zombie.class); passenger.setAI(false); passenger.setGravity(false);
        check(cart.addPassenger(passenger), "adapter initial mount");
        Location target = new Location(world, 10.5, 96.0625, .5);
        boolean nms = MinecartNmsUtil.snap(cart, target, new Vector(), 0, 0);
        check(CartPositionControl.INSTANCE.snap(cart, target, new Vector(), railway, true), "checked position fallback");
        check(cart.getLocation().distance(target) < 1e-7 && passenger.getVehicle() == cart, "position and mount acknowledgement");
        report.println("position-adapter-" + (nms ? "native" : "checked-fallback") + ",0,0,0,0,PASS");
        Location crossing = new Location(destination, .5, 96.0625, .5);
        check(CartPositionControl.INSTANCE.snap(cart, crossing, new Vector(), railway, true), "cross-world fallback");
        check(cart.getWorld() == destination && passenger.getWorld() == destination && passenger.getVehicle() == cart, "cross-world passenger");
        passenger.remove(); cart.remove();
        report.println("cross-world-position-and-passenger,0,0,0,0,PASS");
        next(0);
    }
    private World newWorld(String name) {
        World created = Bukkit.createWorld(new WorldCreator(name).generator(new ChunkGenerator() {
            @Override public ChunkData generateChunkData(World w, Random r, int x, int z, BiomeGrid b) { return createChunkData(w); }
            @Override public Location getFixedSpawnLocation(World w, Random r) { return new Location(w, .5, 98, .5); }
        }));
        created.setAutoSave(false); return created;
    }
    private void next(int index) throws Exception {
        cleanup();
        if (index == 9) { finish(); return; }
        String mode = new String[]{"KINEMATIC", "REACTIVE", "LEASHED"}[index / 3];
        int count = new int[]{1, 4, 32}[index % 3];
        train = create(mode, count);
        TrainInstance current = train;
        rider = world.spawn(current.getConsist().getLeadCar().getLocation(), Zombie.class);
        rider.setAI(false); rider.setGravity(false);
        check(current.getConsist().getLeadCar().addPassenger(rider), "physics initial mount");
        new BukkitRunnable() {
            int ticks;
            double error;
            @Override public void run() {
                try {
                    ticks++;
                    current.update(org.cubexmc.metro.util.SchedulerUtil.getCurrentTick());
                    List<Minecart> cars = current.getConsist().getCars();
                    for (int i = 1; i < cars.size(); i++) {
                        Location rear = cars.get(i).getLocation(), front = cars.get(i - 1).getLocation();
                        Double gap = ConnectedRailPath.INSTANCE.distance(rear, front, new Vector(1, 0, 0), 10);
                        error = Math.max(error, gap == null ? 999 : Math.abs(gap - 1.6));
                    }
                    check(rider.getVehicle() == cars.get(0), "physics retained passenger");
                    if (ticks == 80 || current.isFinished()) {
                        cancel();
                        double distance = cars.get(0).getLocation().getX() - .5;
                        boolean completed = !current.isFinished();
                        cleanup();
                        long remaining = ownedEntities();
                        boolean pass = completed && Math.abs(distance - 32) < .001 && error < .35 && remaining == 0;
                        report.println(mode + "-" + count + "," + ticks + "," + distance + "," + error + "," + remaining + "," + (pass ? "PASS" : "FAIL"));
                        if (!pass) failures++;
                        Bukkit.getScheduler().runTaskLater(CompatibilityProbe.this, () -> { try { next(index + 1); } catch (Exception ex) { fail(ex); } }, 2);
                    }
                } catch (Exception ex) { cancel(); fail(ex); }
            }
        }.runTaskTimer(this, 1, 1);
    }
    private TrainInstance create(String mode, int count) throws Exception {
        String id = "__rw_compat_" + UUID.randomUUID().toString().replace("-", ""); ids.add(id);
        Line line = new Line(id, id); line.setWorldName(world.getName()); line.setMaxSpeed(.4);
        line.setEntityType("MINECART"); line.setControlMode(TrainControlMode.valueOf(mode));
        for (int i = 0; i < 2; i++) {
            String stopId = id + "_" + i; ids.add(stopId);
            Stop stop = new Stop(stopId, stopId); stop.setStopPointLocation(new Location(world, i * 1000 + .5, 96.0625, .5)); stop.setLaunchYaw(-90);
            map(railway.getStopManager(), "stops").put(stopId, stop); line.addStop(stopId, -1);
        }
        map(railway.getLineManager(), "lines").put(id, line);
        LineService service = new LineService(railway, railway.getLineServiceManager(), id, 120, 20, count, new GlobalDispatchStrategy());
        TrainConsist consist = new TrainConsist();
        for (int i = 0; i < count; i++) {
            Minecart cart = world.spawn(new Location(world, .5 - i * service.getTrainSpacing(), 96.0625, .5), Minecart.class);
            cart.setGravity(false); cart.setVelocity(new Vector()); consist.addCar(cart);
        }
        TrainInstance current = new TrainInstance(service, line, consist, line.getOrderedStopIds(), org.cubexmc.metro.util.SchedulerUtil.getCurrentTick(), 20);
        railway.getLineServiceManager().registerTrain(current);
        current.getNavigator().setTargetIndex(1); current.getNavigator().setTravelDirection(new Vector(1, 0, 0));
        current.refreshPhysicsEngine(); current.setState(TrainInstance.TrainState.MOVING, org.cubexmc.metro.util.SchedulerUtil.getCurrentTick());
        return current;
    }
    @SuppressWarnings("unchecked") private Map<String, Object> map(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<String, Object>) field.get(owner);
    }
    private void cleanup() throws Exception {
        if (rider != null) { rider.remove(); rider = null; }
        if (train != null) { railway.getLineServiceManager().unregisterTrain(train); train.cleanup(); train = null; }
        for (String id : ids) { map(railway.getLineManager(), "lines").remove(id); map(railway.getStopManager(), "stops").remove(id); }
        ids.clear();
    }
    private long ownedEntities() {
        return world.getEntities().stream().filter(entity -> entity instanceof Minecart || entity.getPersistentDataContainer().getKeys().stream().anyMatch(key -> key.getNamespace().equals("railway"))).count();
    }
    private void check(boolean condition, String reason) { if (!condition) throw new IllegalStateException(reason); }
    private void fail(Exception ex) { failures++; getLogger().log(java.util.logging.Level.SEVERE, "Compatibility failure", ex); finish(); }
    private void finish() {
        if (finished) return; finished = true;
        try { cleanup(); } catch (Exception ex) { failures++; getLogger().log(java.util.logging.Level.SEVERE, "Cleanup failure", ex); }
        railway.getConfig().set("train-spacing", spacing); railway.getConfig().set("train.physics-lead-kinematic", nativeLead); railway.getConfig().set("train.leash-mob-type", leashType);
        if (world != null) world.removePluginChunkTickets(this);
        if (report != null) { report.println("acceptance-failures," + failures + ",0,0,0," + (failures == 0 ? "PASS" : "FAIL")); report.close(); }
        getLogger().info("[CompatibilityProbe] complete failures=" + failures);
    }
    @Override public void onDisable() { if (!finished) finish(); }
}
