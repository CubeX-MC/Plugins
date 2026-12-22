package org.cubexmc.railwayprobe;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.*;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.*;
import org.cubexmc.metro.service.*;
import org.cubexmc.metro.service.strategy.*;
import org.cubexmc.metro.train.TrainInstance;
import org.cubexmc.metro.physics.ConnectedRailPath;
import org.cubexmc.metro.estimation.TravelTimeEstimator;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Observes production heartbeat/dispatch/spawner; never calls TrainInstance.update itself. */
final class DispatchProbe {
    private final JavaPlugin probe;
    private final Metro railway;
    private Player player;
    private Economy economy;
    private World world;
    private PermissionAttachment permission;
    private Location originalLocation;
    private GameMode originalMode;
    private double originalBalance, caseBalance;
    private final Map<String, Object> settings = new LinkedHashMap<>();
    private final List<String> ids = new ArrayList<>();
    private String lineId;
    private LineService service;
    private BukkitRunnable timer;
    private PrintWriter report;
    private int failures;
    private boolean running;
    private final boolean loop;
    private TravelTimeEstimator originalEstimator;
    private TravelTimeEstimator.Settings estimatorSettings;
    private File estimatorDirectory;
    private org.bukkit.event.Listener exitObserver;
    DispatchProbe(JavaPlugin probe, Metro railway, boolean loop) { this.probe = probe; this.railway = railway; this.loop = loop; }
    boolean isRunning() { return running; }
    void start(String name) throws Exception {
        player = Bukkit.getPlayerExact(name); check(player != null && !player.isDead(), "new live player required");
        economy = railway.getVaultIntegration().getEconomy(); check(economy != null, "real economy required");
        originalLocation = player.getLocation().clone(); originalMode = player.getGameMode(); originalBalance = economy.getBalance(player);
        running = true; probe.getDataFolder().mkdirs();
        report = new PrintWriter(new File(probe.getDataFolder(), loop ? "loop-paper-26.1.2.csv" : "dispatch-paper-26.1.2.csv"), StandardCharsets.UTF_8);
        report.println("case,ticks,cars,spawns,heartbeat-updates,total-fare,max-spacing-error,remaining-owned-entities,result");
        permission = player.addAttachment(probe); permission.setPermission("railway.use", true); player.setGameMode(GameMode.CREATIVE);
        check(economy.depositPlayer(player, 200).transactionSuccess(), "fixture funding");
        for (String key : new String[]{"service.local.spawn-mode", "train.physics-lead-kinematic", "travel-time.enabled"}) settings.put(key, railway.getConfig().get(key));
        railway.getConfig().set("service.local.spawn-mode", "current_stop");
        railway.getConfig().set("train.physics-lead-kinematic", true); railway.getConfig().set("travel-time.enabled", false);
        if (loop) {
            originalEstimator = railway.getTravelTimeEstimator();
            estimatorDirectory = new File(probe.getDataFolder(), "loop-eta-" + UUID.randomUUID());
            estimatorSettings = new TravelTimeEstimator.Settings() {
                public boolean enabled() { return true; }
                public double defaultSectionSeconds() { return 10; }
                public double priorStrength() { return 3; }
                public double outlierSigma() { return 4; }
                public double decayPerDay() { return .05; }
            };
            setEstimator(new TravelTimeEstimator(estimatorSettings, estimatorDirectory, java.time.Clock.systemUTC()));
            railway.getConfig().set("travel-time.enabled", true);
        }
        world = Bukkit.createWorld(new WorldCreator("railway_probe_20261007")); check(world != null, "fixture world"); world.setAutoSave(false);
        if (loop) probe.getLogger().info("[DispatchProbe] loop environment at third stop: " + world.getBlockAt(10, 65, 30).getType() + "/" + world.getBlockAt(10, 64, 30).getType());
        for (int chunk = -4; chunk <= 6; chunk++) world.addPluginChunkTicket(chunk, 0, probe);
        for (int x = -64; x <= 95; x++) {
            world.getBlockAt(x, 63, 0).setType(Material.STONE, false); world.getBlockAt(x, 64, 0).setType(Material.RAIL, false);
            Rail rail = (Rail) world.getBlockAt(x, 64, 0).getBlockData(); rail.setShape(Rail.Shape.EAST_WEST); world.getBlockAt(x, 64, 0).setBlockData(rail, false);
        }
        if (loop) {
            for (int x = 1; x < 30; x++) { rail(x, 0, Rail.Shape.EAST_WEST); rail(x, 30, Rail.Shape.EAST_WEST); }
            for (int z = 1; z < 30; z++) { rail(0, z, Rail.Shape.NORTH_SOUTH); rail(30, z, Rail.Shape.NORTH_SOUTH); }
            rail(0, 0, Rail.Shape.SOUTH_EAST); rail(30, 0, Rail.Shape.SOUTH_WEST);
            rail(30, 30, Rail.Shape.NORTH_WEST); rail(0, 30, Rail.Shape.NORTH_EAST);
            exitObserver = new org.bukkit.event.Listener() {
                @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
                public void exit(org.bukkit.event.vehicle.VehicleExitEvent event) {
                    if (event.getExited() == player) probe.getLogger().info("[DispatchProbe] player exit cancelled=" + event.isCancelled() + " location=" + event.getVehicle().getLocation() + " inWater=" + event.getVehicle().isInWater());
                }
            };
            Bukkit.getPluginManager().registerEvents(exitObserver, probe);
        }
        tickets(); next(0);
    }
    private void rail(int x, int z, Rail.Shape shape) {
        for (int y = 65; y <= 68; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
        world.getBlockAt(x, 63, z).setType(Material.STONE, false); world.getBlockAt(x, 64, z).setType(Material.RAIL, false);
        Rail data = (Rail) world.getBlockAt(x, 64, z).getBlockData(); data.setShape(shape); world.getBlockAt(x, 64, z).setBlockData(data, false);
    }
    private void setEstimator(TravelTimeEstimator estimator) throws Exception {
        Field field = Metro.class.getDeclaredField("travelTimeEstimator"); field.setAccessible(true); field.set(railway, estimator);
    }
    private void tickets() {
        PluginChunkTickets tickets = railway.getLineServiceManager().getChunkTickets();
        PluginChunkTickets.Key key = new PluginChunkTickets.Key(world, 100, 0);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        boolean forced = world.isChunkForceLoaded(100, 0);
        try {
            world.setChunkForceLoaded(100, 0, true); world.addPluginChunkTicket(100, 0, probe);
            tickets.acquire(first, key); tickets.acquire(second, key); tickets.release(UUID.randomUUID(), key);
            check(world.getPluginChunkTickets(100, 0).contains(railway), "wrong owner released Railway ticket");
            tickets.release(first, key); check(world.getPluginChunkTickets(100, 0).contains(railway), "first owner released shared ticket");
            tickets.release(second, key);
            check(!world.getPluginChunkTickets(100, 0).contains(railway), "last owner retained Railway ticket");
            check(world.getPluginChunkTickets(100, 0).contains(probe) && world.isChunkForceLoaded(100, 0), "another plugin/force-load was removed");
            report.println("shared-plugin-ticket-force-load,0,0,0,0,0,0,0,PASS"); report.flush();
        } finally {
            tickets.release(first, key); tickets.release(second, key); world.removePluginChunkTicket(100, 0, probe); world.setChunkForceLoaded(100, 0, forced);
        }
    }
    private void next(int index) throws Exception {
        clearCase();
        if (index == (loop ? 3 : 12)) { finish(); return; }
        boolean local = !loop && index < 6;
        TrainControlMode mode = TrainControlMode.valueOf(new String[]{"KINEMATIC", "REACTIVE", "LEASHED"}[loop ? index : (index % 6) / 2]);
        int cars = loop || index % 2 != 0 ? 4 : 1;
        String caseName = (loop ? "GLOBAL-TWO-LOOPS" : local ? "LOCAL" : "GLOBAL") + "-" + mode + "-" + cars;
        lineId = "__rw_dispatch_" + UUID.randomUUID().toString().replace("-", ""); ids.add(lineId);
        Line line = new Line(lineId, lineId); line.setWorldName(world.getName()); line.setMaxSpeed(.4); line.setControlMode(mode);
        line.setEntityType("MINECART"); line.setServiceEnabled(true);
        PriceRule price = new PriceRule(PriceRule.PricingMode.INTERVAL, 2); price.setPerIntervalRate(3); line.setPriceRule(price);
        for (int stopIndex = 0; stopIndex < 3; stopIndex++) {
            String stopId = lineId + "_" + stopIndex; ids.add(stopId); Stop stop = new Stop(stopId, stopId);
            double x = loop ? (stopIndex == 1 ? 30.5 : 10.5) : .5 + stopIndex * 30;
            double z = loop ? new double[]{.5, 20.5, 30.5}[stopIndex] : .5;
            stop.setStopPointLocation(new Location(world, x, 64.0625, z)); stop.setLaunchYaw(loop ? new float[]{-90, 0, 90}[stopIndex] : -90);
            stop.setCorner1(new Location(world, x - 3, 63, z - 3)); stop.setCorner2(new Location(world, x + 3, 68, z + 3));
            map(railway.getStopManager(), "stops").put(stopId, stop); line.addStop(stopId, -1);
        }
        if (loop) line.addStop(line.getOrderedStopIds().get(0), -1);
        map(railway.getLineManager(), "lines").put(lineId, line);
        service = new LineService(railway, railway.getLineServiceManager(), lineId, 120, 40, cars, local ? new LocalDispatchStrategy() : new GlobalDispatchStrategy());
        caseBalance = economy.getBalance(player); player.teleport(railway.getStopManager().getStop(line.getOrderedStopIds().get(0)).getStopPointLocation().clone().add(0, 1, 0));
        railway.getLineServiceManager().registerService(lineId, service);
        railway.getLineServiceManager().requestStop(lineId, line.getOrderedStopIds().get(0));
        timer = new BukkitRunnable() {
            int ticks, mountedTick = -1, previousStop, arrivals; boolean middle; TrainInstance train; double maxSpacing;
            @Override public void run() {
                try {
                    ticks++; check(player.isOnline() && !player.isDead() && ticks < (loop ? 1600 : 900), "connected journey timeout");
                    if (train == null) {
                        if (service.getActiveTrains().isEmpty()) return;
                        train = service.getActiveTrains().get(0);
                        check(train.getConsist().getCars().size() == cars, "actual spawner car count");
                        check(!local || train.getVirtualTrainId() != null, "local virtual materialization required");
                    }
                    if (mountedTick < 0) {
                        if (!train.isWaiting()) return;
                        Minecart lead = train.getConsist().getLeadCar(); player.teleport(lead.getLocation().clone().add(0, 1, 0));
                        check(lead.addPassenger(player), "actual minecart mount"); mountedTick = ticks; return;
                    }
                    if (ticks > mountedTick + 1) check(train.isPassenger(player), "confirmed passenger must remain registered: moving=" + train.isMoving() + " stop=" + train.getNavigator().getCurrentIndex() + " location=" + train.getConsist().getLeadCar().getLocation() + " actualVehicle=" + player.getVehicle());
                    List<Minecart> carts = train.getConsist().getCars();
                    for (int car = 1; car < carts.size(); car++) {
                        Location front = carts.get(car - 1).getLocation(), rear = carts.get(car).getLocation();
                        Double gap = ConnectedRailPath.INSTANCE.distance(rear, front, front.toVector().subtract(rear.toVector()), 20);
                        check(gap != null, "connected consist spacing"); maxSpacing = Math.max(maxSpacing, Math.abs(gap - service.getTrainSpacing()));
                    }
                    if (loop && train.getNavigator().getCurrentIndex() != previousStop) {
                        previousStop = train.getNavigator().getCurrentIndex(); arrivals++;
                        check(train.isWaiting() && Math.abs(caseBalance - economy.getBalance(player) - (2 + 3 * arrivals)) < .001, "each actual loop interval fare");
                        train.handleArrival(railway.getStopManager().getStop(line.getOrderedStopIds().get(previousStop)), Bukkit.getCurrentTick());
                        check(Math.abs(caseBalance - economy.getBalance(player) - (2 + 3 * arrivals)) < .001, "duplicate loop arrival fare");
                    }
                    if (!loop && !middle && train.getNavigator().getCurrentIndex() == 1) { middle = true; check(Math.abs(caseBalance - economy.getBalance(player) - 5) < .001, "actual intermediate fare"); }
                    if (loop ? arrivals == 6 : train.getNavigator().getCurrentIndex() == 2) {
                        if (loop) { check(previousStop == 0 && train.isWaiting(), "two complete loops"); verifyLoopEstimator(line); }
                        else {
                        check(middle && !train.isMoving(), "actual three-stop arrival");
                        train.handleArrival(railway.getStopManager().getStop(line.getOrderedStopIds().get(2)), Bukkit.getCurrentTick());
                        }
                        double fare = caseBalance - economy.getBalance(player); check(Math.abs(fare - (loop ? 20 : 8)) < .001, "actual total fare: " + fare);
                        check(service.getTotalSpawns() == 1 && service.getTotalTrainUpdates() > 0 && maxSpacing <= .35, "heartbeat/dispatch/spacing");
                        check(railway.getLineServiceManager().estimateNextEtaSeconds(lineId, line.getOrderedStopIds().get(1)) >= 0, "service ETA query");
                        long updates = service.getTotalTrainUpdates(), spawns = service.getTotalSpawns(); cancel(); clearCase();
                        long remaining = remaining(); check(remaining == 0, "dispatch cleanup");
                        report.println(caseName + "," + ticks + "," + cars + "," + spawns + "," + updates + "," + fare + "," + maxSpacing + "," + remaining + ",PASS"); report.flush();
                        probe.getLogger().info("[DispatchProbe] " + caseName + " passed ticks=" + ticks + " updates=" + updates + " fare=" + fare);
                        next(index + 1);
                    } else check(!train.isFinished(), "unexpected early retirement");
                } catch (Exception ex) { fail(ex); }
            }
        }; timer.runTaskTimer(probe, 1, 1);
    }
    private void verifyLoopEstimator(Line line) throws Exception {
        TravelTimeEstimator estimator = railway.getTravelTimeEstimator(); estimator.save();
        org.bukkit.configuration.file.YamlConfiguration yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new File(estimatorDirectory, "travel_times.yml"));
        org.bukkit.configuration.ConfigurationSection sections = yaml.getConfigurationSection("sections");
        // Encoded keys preserve the full line/from/to identity. Every completed loop section has two samples.
        int count = 0;
        for (String key : sections.getKeys(false)) {
            String decoded = new String(Base64.getUrlDecoder().decode(key), StandardCharsets.UTF_8);
            if (decoded.startsWith(line.getId() + ":")) { count++; check(sections.getLong(key + ".sampleCount") == 2, "exactly two completed samples for " + decoded); }
        }
        check(count == 3, "three loop section identities: " + count);
        TravelTimeEstimator loaded = new TravelTimeEstimator(estimatorSettings, estimatorDirectory, java.time.Clock.systemUTC()); loaded.load();
        List<String> stops = line.getOrderedStopIds();
        for (int section = 0; section < 3; section++) check(Math.abs(estimator.estimateSeconds(line.getId(), stops.get(section), stops.get(section + 1)) - loaded.estimateSeconds(line.getId(), stops.get(section), stops.get(section + 1))) < 1e-9, "loop ETA restart");
        setEstimator(loaded);
    }
    @SuppressWarnings("unchecked") private Map<String, Object> map(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<String, Object>) field.get(owner);
    }
    private void clearCase() throws Exception {
        if (player != null) player.leaveVehicle();
        if (lineId != null) railway.getLineServiceManager().stopService(lineId);
        service = null; lineId = null;
        for (String id : ids) { map(railway.getLineManager(), "lines").remove(id); map(railway.getStopManager(), "stops").remove(id); }
        ids.clear(); railway.getJourneyStore().flush();
    }
    private long remaining() { return world.getEntities().stream().filter(e -> e instanceof Minecart || e.getType().name().equals("HAPPY_GHAST") || e.getPersistentDataContainer().getKeys().stream().anyMatch(k -> k.getNamespace().equals("railway"))).count(); }
    private void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    void fail(Exception ex) { failures++; probe.getLogger().log(java.util.logging.Level.SEVERE, "Dispatch probe", ex); finish(); }
    @FunctionalInterface private interface CleanupStep { void run() throws Exception; }
    private void restore(CleanupStep step) { try { step.run(); } catch (Exception ex) { failures++; probe.getLogger().log(java.util.logging.Level.SEVERE, "Dispatch cleanup", ex); } }
    void finish() {
        if (!running) return; running = false; if (timer != null) timer.cancel();
        restore(this::clearCase);
        if (exitObserver != null) org.bukkit.event.HandlerList.unregisterAll(exitObserver);
        restore(() -> { double delta = economy.getBalance(player) - originalBalance; check((delta >= 0 ? economy.withdrawPlayer(player, delta) : economy.depositPlayer(player, -delta)).transactionSuccess(), "restore balance"); });
        restore(() -> { if (permission != null) player.removeAttachment(permission); player.teleport(originalLocation); player.setGameMode(originalMode); });
        settings.forEach((key, value) -> railway.getConfig().set(key, value));
        if (originalEstimator != null) restore(() -> setEstimator(originalEstimator));
        restore(() -> { if (world != null) { world.removePluginChunkTickets(probe); check(remaining() == 0, "remaining owned entities"); } });
        if (report != null) { report.println("acceptance-failures," + failures + ",0,0,0,0,0,0," + (failures == 0 ? "PASS" : "FAIL")); report.close(); }
        probe.getLogger().info("[DispatchProbe] complete failures=" + failures);
    }
}
