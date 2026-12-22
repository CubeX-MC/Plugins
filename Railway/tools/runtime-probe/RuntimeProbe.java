package org.cubexmc.railwayprobe;

import org.bukkit.*;
import org.bukkit.block.data.Rail;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.*;
import org.cubexmc.metro.service.*;
import org.cubexmc.metro.train.*;
import org.cubexmc.metro.util.MinecartNmsUtil;
import org.cubexmc.metro.physics.ConnectedRailPath;
import org.cubexmc.metro.physics.RailPathUtil;
import org.cubexmc.metro.integration.VaultIntegration;
import org.cubexmc.metro.estimation.TravelTimeEstimator;
import net.milkbowl.vault.economy.Economy;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Test-only fixture. Never included in Railway's release jar. */
public final class RuntimeProbe extends JavaPlugin {
    private Metro railway;
    private World world;
    private World destinationWorld;
    private TrainInstance train;
    private boolean running;
    private int failures;
    private Object originalSpacing;
    private Object originalDisplayConfig;
    private Object originalLeadControl;
    private Object originalSafeMode;
    private boolean speedFixture;
    private final List<String> temporaryIds = new ArrayList<>();
    private PrintWriter report;
    private Player probePlayer;
    private org.bukkit.permissions.PermissionAttachment probePermission;
    private double originalBalance;
    private Location originalPlayerLocation;
    private GameMode originalGameMode;
    private TravelTimeEstimator originalEstimator;
    private Object originalTravelTimeEnabled;
    private boolean journeyFixture;
    private boolean etaFixture;
    private String etaLine;
    private File etaDirectory;
    private TravelTimeEstimator.Settings etaSettings;
    private MultiPassengerProbe multiProbe;
    private DispatchProbe dispatchProbe;
    private FineSectionProbe sectionProbe;
    private ModeReloadProbe modeProbe;
    private final java.util.List<String> autorunCommands = new java.util.ArrayList<>();
    private BukkitRunnable autorunTask;
    private int autorunIndex;
    private final double[] etaDurationTotals = new double[2];
    private final int[] etaDurationCounts = new int[2];

    @Override public void onEnable() {
        railway = (Metro) Bukkit.getPluginManager().getPlugin("Railway");
        getCommand("rwprobe").setExecutor(this);
        getCommand("rwprobeplayer").setExecutor(this);
        getCommand("rwprobejourney").setExecutor(this);
        getCommand("rwprobeeta").setExecutor(this);
        getCommand("rwprobefares").setExecutor(this);
        getCommand("rwprobemulti").setExecutor(this);
        getCommand("rwprobedispatch").setExecutor(this);
        getCommand("rwprobeloop").setExecutor(this);
        getCommand("rwprobesections").setExecutor(this);
        getCommand("rwprobemodes").setExecutor(this);
        scheduleAutorun();
    }

    /** Executes autorun.txt one console command at a time, then stops the server. */
    private void scheduleAutorun() {
        java.io.File file = new java.io.File(getDataFolder(), "autorun.txt");
        if (!file.isFile()) {
            return;
        }
        try {
            for (String raw : java.nio.file.Files.readAllLines(file.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                autorunCommands.add(line);
            }
        } catch (Exception ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "Cannot read autorun.txt", ex);
            return;
        }
        getLogger().info("[Autorun] " + autorunCommands.size() + " command(s): " + autorunCommands);
        autorunTask = new BukkitRunnable() {
            int watchdog;
            @Override public void run() {
                watchdog++;
                if (watchdog > 20 * 900) {
                    getLogger().severe("[Autorun] watchdog timeout; stopping server for cleanup");
                    writeAutorunMarker("timeout");
                    Bukkit.shutdown();
                    cancel();
                    return;
                }
                if (probeBusy()) return;
                if (autorunIndex >= autorunCommands.size()) {
                    finishAutorun();
                    return;
                }
                String command = autorunCommands.get(autorunIndex++);
                getLogger().info("[Autorun] executing: " + command);
                if (command.equalsIgnoreCase("shutdown")) {
                    finishAutorun();
                    return;
                }
                try {
                    if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                        getLogger().warning("[Autorun] command returned false: " + command);
                    }
                } catch (Exception ex) {
                    getLogger().log(java.util.logging.Level.SEVERE, "[Autorun] command failed: " + command, ex);
                }
            }
        };
        autorunTask.runTaskTimer(this, 60L, 10L);
    }

    private boolean probeBusy() {
        return running
            || multiProbe != null && multiProbe.isRunning()
            || dispatchProbe != null && dispatchProbe.isRunning()
            || sectionProbe != null && sectionProbe.isRunning()
            || modeProbe != null && modeProbe.isRunning();
    }

    private void finishAutorun() {
        if (autorunTask != null) { autorunTask.cancel(); autorunTask = null; }
        writeAutorunMarker("complete");
        getLogger().info("[Autorun] all commands finished; stopping server normally");
        Bukkit.shutdown();
    }

    private void writeAutorunMarker(String state) {
        try {
            java.nio.file.Files.writeString(new java.io.File(getDataFolder(), "autorun-complete.txt").toPath(),
                "state=" + state + " index=" + autorunIndex + " at=" + new java.util.Date() + System.lineSeparator());
        } catch (Exception ex) {
            getLogger().warning("[Autorun] cannot write completion marker: " + ex.getMessage());
        }
    }


    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (probeBusy()) { sender.sendMessage("Probe already running"); return true; }
        if (!(sender instanceof ConsoleCommandSender)) { sender.sendMessage("Console only"); return true; }
        if (cmd.getName().equals("rwprobesections")) {
            sectionProbe = new FineSectionProbe(this, railway);
            try { sectionProbe.start(); }
            catch (Exception ex) { getLogger().log(java.util.logging.Level.SEVERE, "Section probe failed", ex); }
            return true;
        }
        if (cmd.getName().equals("rwprobemodes")) {
            modeProbe = new ModeReloadProbe(this, railway);
            try { modeProbe.start(args.length > 0 ? args[0] : "auto"); }
            catch (Exception ex) { getLogger().log(java.util.logging.Level.SEVERE, "Mode reload probe failed", ex); }
            return true;
        }
        if (cmd.getName().equals("rwprobedispatch") || cmd.getName().equals("rwprobeloop")) {
            if (args.length != 1 || !args[0].matches("RWProbe[0-9a-f]{6}")) { sender.sendMessage("Use the newly generated probe identity only"); return true; }
            dispatchProbe = new DispatchProbe(this, railway, cmd.getName().equals("rwprobeloop"));
            try { dispatchProbe.start(args[0]); } catch (Exception ex) { dispatchProbe.fail(ex); }
            return true;
        }
        if (cmd.getName().equals("rwprobefares")) {
            try { FareFaultProbe.run(this, railway); }
            catch (Exception ex) { getLogger().log(java.util.logging.Level.SEVERE, "Fare fault probe failed", ex); }
            return true;
        }
        if (cmd.getName().equals("rwprobemulti")) {
            if (args.length != 3 || Arrays.stream(args).anyMatch(name -> !name.matches("RWProbe[0-9a-f]{6}")) || Arrays.stream(args).distinct().count() != 3) {
                sender.sendMessage("Use three newly generated probe identities only"); return true;
            }
            multiProbe = new MultiPassengerProbe(this, railway);
            try { multiProbe.start(args); }
            catch (Exception ex) { multiProbe.fail(ex); }
            return true;
        }
        if (cmd.getName().equals("rwprobeplayer") || cmd.getName().equals("rwprobejourney") || cmd.getName().equals("rwprobeeta")) {
            if (args.length != 1 || !args[0].matches("RWProbe[0-9a-f]{6}")) { sender.sendMessage("Use the newly generated probe identity only"); return true; }
            try {
                etaFixture = cmd.getName().equals("rwprobeeta");
                journeyFixture = etaFixture || cmd.getName().equals("rwprobejourney");
                if (etaFixture) {
                    etaLine = "__rw_probe_eta_" + UUID.randomUUID().toString().replace("-", "");
                    Arrays.fill(etaDurationTotals, 0); Arrays.fill(etaDurationCounts, 0);
                }
                playerStart(args[0]);
            } catch (Exception ex) { fail(ex); }
            return true;
        }
        try { start(args.length > 0 && args[0].equals("speeds") ? 33 : args.length > 0 && args[0].equals("bends") ? 27 : args.length > 0 && args[0].equals("quick") ? 32 : args.length > 0 && args[0].equals("native") ? 30 : 0); } catch (Exception ex) { fail(ex); }
        return true;
    }

    private void start(int firstCase) throws Exception {
        running = true;
        failures = 0;
        originalSpacing = railway.getConfig().get("train-spacing");
        originalLeadControl = railway.getConfig().get("train.physics-lead-kinematic");
        originalSafeMode = railway.getConfig().get("train.safe-speed-mode");
        speedFixture = firstCase == 33;
        Field display = railway.getEntityModelController().getClass().getDeclaredField("displayConfig");
        display.setAccessible(true);
        originalDisplayConfig = display.get(railway.getEntityModelController());
        Class<?> displayClass = Class.forName("org.cubexmc.metro.model.EntityDisplayConfig", true, railway.getClass().getClassLoader());
        Object companion = displayClass.getField("Companion").get(null);
        display.set(railway.getEntityModelController(), companion.getClass().getMethod("empty").invoke(companion));
        getDataFolder().mkdirs();
        report = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(getDataFolder(), speedFixture ? "speed-results.csv" : "results.csv")), StandardCharsets.UTF_8), true);
        report.println(speedFixture ? "case,elapsed-ticks,update-period,configured-cap,safe-mode,max-step-distance,max-observed-velocity,max-spacing-error,stop-error,remaining-owned-entities,result" : "case,ticks,lead_distance,max_spacing_error,finished,remaining_entities");
        world = Bukkit.createWorld(new WorldCreator("railway_probe_20261007").generator(new ChunkGenerator() {
            @Override public ChunkData generateChunkData(World w, Random r, int x, int z, BiomeGrid b) { return createChunkData(w); }
            @Override public Location getFixedSpawnLocation(World w, Random r) { return new Location(w, .5, 66, .5); }
        }));
        world.setAutoSave(false);
        world.setSpawnLocation(0, 66, 0);
        for (int x = -7; x <= (speedFixture ? 70 : 14); x++) for (int z = 0; z <= 3; z++) world.addPluginChunkTicket(x, z, this);
        for (Entity entity : world.getEntities()) entity.remove();
        for (int x = -110; x <= (speedFixture ? 1100 : 220); x++) {
            world.getBlockAt(x, 63, 0).setType(Material.STONE, false);
            world.getBlockAt(x, 64, 0).setType(Material.RAIL, false);
            Rail data = (Rail) world.getBlockAt(x, 64, 0).getBlockData();
            data.setShape(Rail.Shape.EAST_WEST);
            world.getBlockAt(x, 64, 0).setBlockData(data, false);
        }
        for (int x = -110; x < 10; x++) rail(x, 64, 50, Rail.Shape.EAST_WEST);
        rail(10, 64, 50, Rail.Shape.SOUTH_WEST);
        rail(10, 64, 51, Rail.Shape.NORTH_SOUTH);
        rail(10, 64, 52, Rail.Shape.NORTH_EAST);
        for (int x = 11; x < 40; x++) rail(x, 64, 52, Rail.Shape.EAST_WEST);
        for (int x = 40; x < 48; x++) rail(x, 64 + x - 40, 52, Rail.Shape.ASCENDING_EAST);
        for (int x = 48; x < 71; x++) rail(x, 72, 52, Rail.Shape.EAST_WEST);
        for (int x = 71; x < 79; x++) rail(x, 71 - (x - 71), 52, Rail.Shape.ASCENDING_WEST);
        for (int x = 79; x <= 220; x++) rail(x, 64, 52, Rail.Shape.EAST_WEST);
        Minecart adapter = world.spawn(new Location(world, .5, 64.0625, .5), Minecart.class);
        boolean nms = MinecartNmsUtil.snap(adapter, new Location(world, 10.5, 64.0625, .5), new Vector(), 0, 0);
        getLogger().info("NMS position=" + nms + " actual=" + adapter.getLocation());
        if (!nms || Math.abs(adapter.getLocation().getX() - 10.5) > .001) throw new IllegalStateException("NMS position probe failed");
        adapter.remove();
        if (speedFixture) nextSpeed(0); else next(firstCase);
    }

    private void nextSpeed(int index) throws Exception {
        cleanupTrain();
        if (index >= 48) { shapes(); finish(); return; }
        String[] modes = {"KINEMATIC", "REACTIVE", "LEASHED"};
        double[] caps = {.2, .4, 1.2, 3.0, 8.0};
        boolean longApproach = index >= 42;
        boolean delayed = index >= 30 && !longApproach;
        int row = longApproach ? index - 42 : delayed ? index - 30 : index;
        String mode = modes[longApproach ? row / 2 : delayed ? row / 4 : row / 10];
        double cap = delayed || longApproach ? 8.0 : caps[(row % 10) / 2];
        boolean safe = row % 2 == 0;
        int period = delayed ? ((row % 4) / 2 == 0 ? 2 : 5) : 1;
        railway.getConfig().set("train-spacing", 1.6);
        railway.getConfig().set("train.physics-lead-kinematic", true);
        railway.getConfig().set("train.safe-speed-mode", safe);
        train = create(mode, 4, "MINECART");
        TrainInstance current = train;
        current.getLine().setMaxSpeed(cap);
        Stop stop = railway.getStopManager().getStop(current.getLine().getOrderedStopIds().get(1));
        stop.setStopPointLocation(new Location(world, longApproach ? 1000.5 : 60.5, 64.0625, .5));
        current.refreshPhysicsEngine();
        String name = mode + "-cap-" + cap + "-safe-" + safe + "-period-" + period + (longApproach ? "-1000-blocks" : "");
        new BukkitRunnable() {
            int ticks;
            double maxStep, maxVelocity, maxSpacing;
            Location previous = current.getConsist().getLeadCar().getLocation();
            public void run() {
                try {
                    ticks++;
                    if (ticks % period != 0) return;
                    current.update(Bukkit.getCurrentTick());
                    List<Minecart> cars = current.getConsist().getCars();
                    Location actual = cars.getFirst().getLocation();
                    maxStep = Math.max(maxStep, actual.distance(previous)); previous = actual;
                    maxVelocity = Math.max(maxVelocity, cars.getFirst().getVelocity().length());
                    for (int i = 1; i < cars.size(); i++) {
                        Location rear = cars.get(i).getLocation(), front = cars.get(i - 1).getLocation();
                        Double gap = ConnectedRailPath.INSTANCE.distance(rear, front, front.toVector().subtract(rear.toVector()), 20);
                        maxSpacing = Math.max(maxSpacing, gap == null ? 999 : Math.abs(gap - 1.6));
                    }
                    if (!current.isMoving() || ticks >= 500) {
                        cancel();
                        double stopError = actual.distance(stop.getStopPointLocation());
                        boolean arrived = current.getNavigator().getCurrentIndex() == 1;
                        cleanupTrain();
                        long remaining = countRailwayEntities(world);
                        boolean passed = arrived && stopError < 1e-6 && maxStep <= cap * period + .251 && maxVelocity <= cap + 1e-6 && maxSpacing < .35 && remaining == 0 && (!longApproach || maxStep >= 7.9);
                        report.println(name + "," + ticks + "," + period + "," + cap + "," + safe + "," + maxStep + "," + maxVelocity + "," + maxSpacing + "," + stopError + "," + remaining + "," + (passed ? "PASS" : "FAIL"));
                        getLogger().info("Speed " + name + " arrived=" + arrived + " stopError=" + stopError + " spacing=" + maxSpacing + " maxStep=" + maxStep + " passed=" + passed);
                        if (!passed) failures++;
                        Bukkit.getScheduler().runTaskLater(RuntimeProbe.this, () -> { try { nextSpeed(index + 1); } catch (Exception ex) { fail(ex); } }, 2);
                    }
                } catch (Exception ex) { cancel(); fail(ex); }
            }
        }.runTaskTimer(this, 1, 1);
    }

    private void shapes() throws Exception {
        int errors = 0;
        try (PrintWriter shapes = new PrintWriter(new File(getDataFolder(), "shape-results.csv"), StandardCharsets.UTF_8)) {
            shapes.println("case,direction,configured-cap,position-error,finished,remaining-owned-entities,result");
            for (String mode : new String[]{"KINEMATIC", "REACTIVE", "LEASHED"}) for (Rail.Shape shape : Rail.Shape.values()) for (int sign : new int[]{1, -1}) {
                double error = Double.NaN;
                boolean finished = true;
                try {
                    int x = 250 + shape.ordinal() * 3;
                    rail(x, 64, 100, shape);
                    List<Vector> points = RailPathUtil.INSTANCE.pointsFor(world.getBlockAt(x, 64, 100));
                    Vector origin = sign > 0 ? points.getFirst() : points.getLast();
                    Vector next = sign > 0 ? points.get(1) : points.get(points.size() - 2);
                    Vector direction = next.clone().subtract(origin).normalize();
                    Vector start = origin.clone().add(direction.clone().multiply(.1));
                    Location source = new Location(world, start.getX(), start.getY(), start.getZ());
                    Vector expected = start.clone().add(direction.clone().multiply(.2));
                    train = create(mode, 1, "MINECART");
                    train.getLine().setMaxSpeed(.2);
                    require(train.getConsist().getLeadCar().teleport(source), "shape initial placement");
                    train.getNavigator().setTravelDirection(direction);
                    train.refreshPhysicsEngine();
                    train.update(Bukkit.getCurrentTick() + 1L);
                    error = train.getConsist().getLeadCar().getLocation().toVector().distance(expected);
                    finished = train.isFinished();
                } catch (Exception ex) { getLogger().log(java.util.logging.Level.SEVERE, "Shape " + mode + " " + shape + " " + sign, ex); }
                finally { cleanupTrain(); }
                long remaining = countRailwayEntities(world);
                boolean passed = !finished && error < 1e-6 && remaining == 0;
                if (!passed) { errors++; failures++; }
                shapes.println(mode + "-" + shape + "," + sign + ",0.2," + error + "," + finished + "," + remaining + "," + (passed ? "PASS" : "FAIL"));
            }
            shapes.println("acceptance-failures," + errors + ",0,0,false,0," + (errors == 0 ? "PASS" : "FAIL"));
        }
        getLogger().info("[ShapeProbe] complete failures=" + errors + " cases=60");
    }

    private void next(int index) throws Exception {
        cleanupTrain();
        if (index >= 32) { economy(); cycles(); return; }
        String[] modes = {"KINEMATIC", "REACTIVE", "LEASHED"};
        int[] counts = {1, 4, 32};
        double[] spacings = {.8, 1.6, 3.0};
        boolean nativeLead = index >= 30;
        boolean bends = (index >= 27 && index < 30) || index == 31;
        String mode = nativeLead ? "KINEMATIC" : modes[bends ? index - 27 : index / 9];
        int cars = bends || nativeLead ? 4 : counts[(index % 9) / 3];
        double spacing = bends || nativeLead ? 1.6 : spacings[index % 3];
        railway.getConfig().set("train-spacing", spacing);
        railway.getConfig().set("train.physics-lead-kinematic", !nativeLead);
        train = create(mode, cars, "MINECART", bends);
        String name = mode + "-" + cars + "-" + spacing + (bends ? "-bends-slopes" : "") + (nativeLead ? "-native" : "");
        TrainInstance current = train;
        double start = current.getConsist().getLeadCar().getLocation().getX();
        new BukkitRunnable() {
            int ticks;
            double error;
            boolean loggedGeometryFailure;
            public void run() {
                try {
                    ticks++;
                    current.getPhysicsEngine().tick(current, 1, Bukkit.getCurrentTick());
                    List<Minecart> carts = current.getConsist().getCars();
                    for (int i = 1; i < carts.size(); i++) {
                        Location rear = carts.get(i).getLocation(), front = carts.get(i - 1).getLocation();
                        if (nativeLead) { rear = RailPathUtil.project(rear); front = RailPathUtil.project(front); }
                        Double gap = ConnectedRailPath.INSTANCE.distance(rear, front, front.toVector().subtract(rear.toVector()), spacing * 4 + 4);
                        if (gap == null && !loggedGeometryFailure) {
                            loggedGeometryFailure = true;
                            getLogger().warning("Missing arc gap tick=" + ticks + " rear=" + rear + " front=" + front + " projected rear=" + RailPathUtil.project(rear) + " projected front=" + RailPathUtil.project(front));
                        }
                        error = Math.max(error, gap == null ? 999 : Math.abs(gap - spacing));
                    }
                    if (ticks == (bends ? 300 : 100) || current.isFinished()) {
                        cancel();
                        double distance = carts.get(0).getLocation().getX() - start;
                        boolean finished = current.isFinished();
                        cleanupTrain();
                        long remaining = world.getEntities().stream().filter(e -> !(e instanceof Player)).count();
                        report.println(name + "," + ticks + "," + distance + "," + error + "," + finished + "," + remaining);
                        getLogger().info(name + " distance=" + distance + " max spacing error=" + error + " finished=" + finished + " remaining=" + remaining);
                        if (finished || distance < 5 || error > .35 || remaining != 0) { failures++; getLogger().severe("Physics acceptance failed: " + name); }
                        Bukkit.getScheduler().runTaskLater(RuntimeProbe.this, () -> { try { next(index + 1); } catch (Exception ex) { fail(ex); } }, 2);
                    }
                } catch (Exception ex) { cancel(); fail(ex); }
            }
        }.runTaskTimer(this, 1, 1);
    }

    private TrainInstance create(String mode, int cars, String model) throws Exception { return create(mode, cars, model, false); }

    private TrainInstance create(String mode, int cars, String model, boolean bends) throws Exception {
        String id = etaFixture ? etaLine : "__rw_probe_" + UUID.randomUUID().toString().replace("-", "");
        temporaryIds.add(id);
        Line line = new Line(id, id);
        line.setMaxSpeed(.4);
        line.setWorldName(world.getName());
        line.setEntityType(model);
        line.setControlMode(TrainControlMode.valueOf(mode));
        for (int i = 0; i < (journeyFixture ? 3 : 2); i++) {
            String stopId = id + "_" + i;
            temporaryIds.add(stopId);
            Stop stop = new Stop(stopId, stopId);
            stop.setStopPointLocation(new Location(world, i * (journeyFixture ? 30 : 1000) + .5, 64.0625, bends ? 50.5 : .5));
            stop.setLaunchYaw(-90);
            mutableMap(railway.getStopManager(), "stops").put(stopId, stop);
            line.addStop(stopId, -1);
        }
        mutableMap(railway.getLineManager(), "lines").put(id, line);
        LineService service = new LineService(railway, railway.getLineServiceManager(), id, 120, 20, cars,
            speedFixture ? new org.cubexmc.metro.service.strategy.GlobalDispatchStrategy() : null);
        TrainConsist consist = new TrainConsist();
        for (int i = 0; i < cars; i++) {
            Minecart cart = world.spawn(new Location(world, .5 - i * service.getTrainSpacing(), 64.0625, bends ? 50.5 : .5), Minecart.class);
            cart.setGravity(false);
            cart.setVelocity(new Vector());
            consist.addCar(cart);
        }
        TrainInstance result = new TrainInstance(service, line, consist, line.getOrderedStopIds(), Bukkit.getCurrentTick(), 20);
        railway.getLineServiceManager().registerTrain(result);
        result.getNavigator().setTargetIndex(1);
        result.getNavigator().setTravelDirection(new Vector(1, 0, 0));
        result.refreshPhysicsEngine();
        result.setState(TrainInstance.TrainState.MOVING, Bukkit.getCurrentTick());
        getLogger().info("Created " + mode + " spacing=" + service.getTrainSpacing() + " initial=" + consist.getCars().stream().map(c -> c.getLocation().getX()).toList());
        return result;
    }

    private void rail(int x, int y, int z, Rail.Shape shape) {
        world.getBlockAt(x, y - 1, z).setType(Material.STONE, false);
        world.getBlockAt(x, y, z).setType(Material.RAIL, false);
        Rail data = (Rail) world.getBlockAt(x, y, z).getBlockData(); data.setShape(shape);
        world.getBlockAt(x, y, z).setBlockData(data, false);
    }

    private long countRailwayEntities(World target) {
        return target.getEntities().stream().filter(entity -> entity instanceof Minecart ||
            entity.getType().name().equals("HAPPY_GHAST") || entity.getPersistentDataContainer().getKeys().stream()
                .anyMatch(key -> key.getNamespace().equals("railway"))).count();
    }

    private void playerStart(String name) throws Exception {
        Player connected = Bukkit.getPlayerExact(name);
        if (connected == null) throw new IllegalStateException("Dedicated protocol player is not connected");
        require(!connected.isDead(), "Probe player must respawn before starting");
        probePlayer = connected;
        originalBalance = railway.getVaultIntegration().getEconomy().getBalance(probePlayer);
        originalPlayerLocation = probePlayer.getLocation().clone();
        originalGameMode = probePlayer.getGameMode();
        probePlayer.setGameMode(GameMode.CREATIVE);
        running = true; failures = 0;
        originalSpacing = railway.getConfig().get("train-spacing");
        originalLeadControl = railway.getConfig().get("train.physics-lead-kinematic");
        Field display = railway.getEntityModelController().getClass().getDeclaredField("displayConfig"); display.setAccessible(true);
        originalDisplayConfig = display.get(railway.getEntityModelController());
        report = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(getDataFolder(), etaFixture ? "eta-results.csv" : journeyFixture ? "journey-results.csv" : "player-results.csv")), StandardCharsets.UTF_8), true);
        report.println(etaFixture ? "case,trip,speed,section,observed_seconds,posterior_seconds" :
            "case,ticks,lead_distance,max_spacing_error,finished," + (journeyFixture ? "remaining_owned_entities" : "remaining_entities"));
        world = Bukkit.getWorld("railway_probe_20261007");
        if (world == null) world = Bukkit.createWorld(new WorldCreator("railway_probe_20261007").generator(new ChunkGenerator() {
            @Override public ChunkData generateChunkData(World w, Random r, int x, int z, BiomeGrid b) { return createChunkData(w); }
            @Override public Location getFixedSpawnLocation(World w, Random r) { return new Location(w, .5, 66, .5); }
        }));
        world.setSpawnFlags(false, false);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        for (int x = -1; x <= 5; x++) world.addPluginChunkTicket(x, 0, this);
        for (Entity entity : world.getEntities()) if (!(entity instanceof Player)) entity.remove();
        if (etaFixture) for (int x = -16; x <= 65; x++) rail(x, 64, 0, Rail.Shape.EAST_WEST);
        probePermission = probePlayer.addAttachment(this);
        if (!railway.getVaultIntegration().getEconomy().depositPlayer(probePlayer, 100).transactionSuccess()) throw new IllegalStateException("Player funding failed");
        if (journeyFixture) {
            originalEstimator = railway.getTravelTimeEstimator();
            originalTravelTimeEnabled = railway.getConfig().get("travel-time.enabled");
            railway.getConfig().set("travel-time.enabled", true);
            File directory = new File(getDataFolder(), "journey-estimates-" + UUID.randomUUID());
            etaDirectory = directory;
            Field estimatorField = Metro.class.getDeclaredField("travelTimeEstimator"); estimatorField.setAccessible(true);
            etaSettings = new TravelTimeEstimator.Settings() {
                public boolean enabled() { return true; }
                public double defaultSectionSeconds() { return 10; }
                public double priorStrength() { return 3; }
                public double outlierSigma() { return 4; }
                public double decayPerDay() { return .05; }
            };
            estimatorField.set(railway, new TravelTimeEstimator(etaSettings, directory, java.time.Clock.systemUTC()));
            if (etaFixture) etaCase(0); else journeyCase(0);
        } else playerCase(0);
    }

    private void later(Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, () -> { try { action.run(); } catch (Exception ex) { fail(ex); } }, 3);
    }

    private void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }

    private void playerCase(int index) throws Exception {
        cleanupTrain();
        if (index >= 2) { finish(); return; }
        String model = index == 0 ? "MINECART" : "HAPPY_GHAST";
        train = create("REACTIVE", 1, model);
        TrainInstance current = train;
        current.getLine().setServiceEnabled(true);
        PriceRule price = new PriceRule(PriceRule.PricingMode.INTERVAL, 2); price.setPerIntervalRate(3);
        current.getLine().setPriceRule(price);
        current.getNavigator().setTargetIndex(-1);
        current.setState(TrainInstance.TrainState.WAITING, Bukkit.getCurrentTick());
        Minecart cart = current.getConsist().getLeadCar();
        Entity mount = index == 0 ? cart : railway.getEntityModelController().getModelEntity(cart);
        probePlayer.teleport(mount.getLocation().clone().add(0, 1, 0));
        double before = railway.getVaultIntegration().getEconomy().getBalance(probePlayer);
        probePermission.setPermission("railway.use", false);
        interact(index, mount);
        later(() -> {
            require(probePlayer.getVehicle() == null && !current.isPassenger(probePlayer), model + " permission denied mount");
            require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before) < .001, model + " denied fare charged");
            probePermission.setPermission("railway.use", true);
            interact(index, mount);
            later(() -> {
                require(probePlayer.getVehicle() == mount && current.isPassenger(probePlayer), model + " mount not confirmed");
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 2) < .001, model + " boarding fare mismatch");
                new ServiceBoarding(railway).commit(current, probePlayer, cart, mount);
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 2) < .001, model + " duplicate boarding charged");
                current.settleArrivalFares();
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 5) < .001, model + " interval fare mismatch");
                destinationWorld = Bukkit.getWorld("railway_probe_dest_20261007");
                if (destinationWorld == null) destinationWorld = Bukkit.createWorld(new WorldCreator("railway_probe_dest_20261007").generator(new ChunkGenerator() {
                    @Override public ChunkData generateChunkData(World w, Random r, int x, int z, BiomeGrid b) { return createChunkData(w); }
                }));
                destinationWorld.setSpawnFlags(false, false);
                destinationWorld.addPluginChunkTicket(0, 0, RuntimeProbe.this);
                destinationWorld.getBlockAt(0, 63, 0).setType(Material.STONE, false);
                destinationWorld.getBlockAt(0, 64, 0).setType(Material.RAIL, false);
                Rail rail = (Rail) destinationWorld.getBlockAt(0, 64, 0).getBlockData(); rail.setShape(Rail.Shape.EAST_WEST);
                destinationWorld.getBlockAt(0, 64, 0).setBlockData(rail, false);
                Portal portal = new Portal("connected_probe_gate");
                portal.setEntrance(cart.getLocation()); portal.setDestination(new Location(destinationWorld, .5, 64.0625, .5, -90, 0));
                current.getLine().addPortal(portal.getId());
                require(ServicePortalTransfer.INSTANCE.transfer(current, portal, Bukkit.getCurrentTick()), model + " connected-player portal failed");
                require(probePlayer.getWorld() == destinationWorld && probePlayer.getVehicle() == mount && current.isPassenger(probePlayer), model + " portal lost connected player");
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 5) < .001, model + " portal billed again");
                probePlayer.leaveVehicle();
                // Check the real server's dismount event before any heartbeat reconciliation can hide a missing handler.
                require(!current.isPassenger(probePlayer), model + " dismount did not clear passenger/journey immediately");
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 5) < .001, model + " exit charged twice");
                cleanupTrain();
                long entities = world.getEntities().stream().filter(RuntimeProbe.this::isRailwayEntity).count() + destinationWorld.getEntities().stream().filter(RuntimeProbe.this::isRailwayEntity).count();
                require(entities == 0, model + " player cycle leaked entities");
                report.println("connected-player-" + model + ",0,0,0,false," + entities);
                getLogger().info("Connected player " + model + " permission/mount/duplicate/interval/cross-world/dismount passed; balance=" + (before - 5));
                later(() -> { try { playerCase(index + 1); } catch (Exception ex) { fail(ex); } });
            });
        });
    }

    private void interact(int index, Entity mount) {
        if (index == 0) mount.addPassenger(probePlayer);
        else Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEntityEvent(probePlayer, mount, org.bukkit.inventory.EquipmentSlot.HAND));
    }

    private void journeyCase(int index) throws Exception {
        cleanupTrain();
        if (index >= 6) { reloadPlayerCase(); return; }
        String mode = new String[]{"KINEMATIC", "REACTIVE", "LEASHED"}[index / 2];
        int cars = index % 2 == 0 ? 1 : 4;
        railway.getConfig().set("train.physics-lead-kinematic", true);
        train = create(mode, cars, "MINECART");
        TrainInstance current = train;
        current.getLine().setServiceEnabled(true);
        PriceRule price = new PriceRule(PriceRule.PricingMode.INTERVAL, 2); price.setPerIntervalRate(3);
        current.getLine().setPriceRule(price);
        current.getNavigator().setTargetIndex(-1);
        current.setState(TrainInstance.TrainState.WAITING, Bukkit.getCurrentTick());
        probePermission.setPermission("railway.use", true);
        Minecart cart = current.getConsist().getLeadCar();
        probePlayer.teleport(cart.getLocation().clone().add(0, 1, 0));
        double before = railway.getVaultIntegration().getEconomy().getBalance(probePlayer);
        require(cart.addPassenger(probePlayer), "Journey fixture mount failed");
        later(() -> {
            require(current.isPassenger(probePlayer), "Journey mount not confirmed");
            new BukkitRunnable() {
                int ticks;
                boolean intermediate;
                double maxGap, maxTickNanos;
                public void run() {
                    try {
                        ticks++;
                        long start = System.nanoTime(); current.update(Bukkit.getCurrentTick());
                        maxTickNanos = Math.max(maxTickNanos, System.nanoTime() - start);
                        railway.getJourneyStore().flush();
                        List<Minecart> carts = current.getConsist().getCars();
                        for (int i = 1; i < carts.size(); i++) {
                            Location rear = carts.get(i).getLocation(), front = carts.get(i - 1).getLocation();
                            Double gap = ConnectedRailPath.INSTANCE.distance(rear, front, new Vector(1, 0, 0), 10);
                            require(gap != null, mode + " journey lost connected gap");
                            maxGap = Math.max(maxGap, Math.abs(gap - current.getService().getTrainSpacing()));
                        }
                        if (current.getNavigator().getCurrentIndex() == 1 && current.isWaiting() && !intermediate) {
                            intermediate = true;
                            require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 5) < .001, mode + " intermediate fare mismatch");
                            Stop middle = railway.getStopManager().getStop(current.getNavigator().getStopIds().get(1));
                            current.handleArrival(middle, Bukkit.getCurrentTick());
                            require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 5) < .001, mode + " duplicate arrival billed twice");
                        }
                        if (current.getNavigator().getCurrentIndex() == 2) {
                            cancel();
                            require(intermediate, mode + " skipped intermediate stop");
                            require(Math.abs(cart.getLocation().getX() - 60.5) <= .25, mode + " terminal stopping error");
                            require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + 8) < .001, mode + " terminal fare mismatch");
                            List<String> stops = current.getNavigator().getStopIds();
                            TravelTimeEstimator estimator = railway.getTravelTimeEstimator();
                            double first = estimator.estimateSeconds(current.getLine().getId(), stops.get(0), stops.get(1));
                            double second = estimator.estimateSeconds(current.getLine().getId(), stops.get(1), stops.get(2));
                            require(first > 0 && first < 10 && second > 0 && second < 10, mode + " complete passenger samples were not learned");
                            estimator.save(); estimator.load();
                            require(Math.abs(estimator.estimateSeconds(current.getLine().getId(), stops.get(0), stops.get(1)) - first) < 1e-9, mode + " ETA changed on data reload");
                            probePlayer.leaveVehicle(); cleanupTrain(); railway.getJourneyStore().flush();
                            long remaining = world.getEntities().stream().filter(RuntimeProbe.this::isRailwayEntity).count();
                            require(remaining == 0 && maxGap <= .35, mode + " journey entity/spacing acceptance failed: gap=" + maxGap + " remaining=" + remaining + " entities=" + world.getEntities().stream().filter(e -> !(e instanceof Player)).map(e -> e.getType() + ":" + e.getLocation().getBlockX() + ":" + e.getLocation().getBlockZ()).limit(40).toList());
                            report.println("three-stop-" + mode + "-" + cars + "," + ticks + ",60," + maxGap + ",false," + remaining);
                            getLogger().info("Three-stop " + mode + " " + cars + " cars passed; fare=8 ETA=" + first + "/" + second + " maxTickMs=" + maxTickNanos / 1e6 + " spacingError=" + maxGap);
                            later(() -> { try { journeyCase(index + 1); } catch (Exception ex) { fail(ex); } });
                        } else require(!current.isFinished() && ticks < 600, mode + " terminated/stalled before terminal");
                    } catch (Exception ex) { cancel(); fail(ex); }
                }
            }.runTaskTimer(RuntimeProbe.this, 1, 1);
        });
    }

    private void etaCase(int index) throws Exception {
        cleanupTrain();
        if (index >= 32) { finish(); return; }
        int regime = index < 8 ? 0 : 1;
        double speed = regime == 0 ? .2 : .8;
        railway.getConfig().set("train.physics-lead-kinematic", true);
        train = create("KINEMATIC", 1, "MINECART");
        TrainInstance current = train;
        current.getLine().setMaxSpeed(speed);
        current.getLine().setServiceEnabled(true);
        PriceRule price = new PriceRule(PriceRule.PricingMode.INTERVAL, 0); price.setPerIntervalRate(0);
        current.getLine().setPriceRule(price);
        current.getNavigator().setTargetIndex(-1);
        current.setState(TrainInstance.TrainState.WAITING, Bukkit.getCurrentTick());
        probePermission.setPermission("railway.use", true);
        Minecart cart = current.getConsist().getLeadCar();
        probePlayer.teleport(cart.getLocation().clone().add(0, 1, 0));
        require(cart.addPassenger(probePlayer), "ETA fixture mount failed");
        Field startField = TrainInstance.class.getDeclaredField("segmentStartNanos"); startField.setAccessible(true);
        later(() -> {
            require(current.isPassenger(probePlayer), "ETA fixture passenger not confirmed");
            new BukkitRunnable() {
                int ticks, lastStop;
                public void run() {
                    try {
                        ticks++;
                        current.update(Bukkit.getCurrentTick());
                        int stopIndex = current.getNavigator().getCurrentIndex();
                        if (stopIndex > lastStop) {
                            double observed = (System.nanoTime() - startField.getLong(current)) / 1e9;
                            require(observed > 0, "ETA fixture used no monotonic duration");
                            etaDurationTotals[regime] += observed; etaDurationCounts[regime]++;
                            List<String> stops = current.getNavigator().getStopIds();
                            double posterior = railway.getTravelTimeEstimator().estimateSeconds(etaLine, stops.get(lastStop), stops.get(stopIndex));
                            report.println("real-journey-eta," + index + "," + speed + "," + lastStop + "," + observed + "," + posterior);
                            lastStop = stopIndex;
                        }
                        if (stopIndex == 2) {
                            cancel();
                            TravelTimeEstimator estimator = railway.getTravelTimeEstimator();
                            List<String> stops = current.getNavigator().getStopIds();
                            double[] before = {estimator.estimateSeconds(etaLine, stops.get(0), stops.get(1)),
                                estimator.estimateSeconds(etaLine, stops.get(1), stops.get(2))};
                            current.handleArrival(railway.getStopManager().getStop(stops.get(2)), Bukkit.getCurrentTick());
                            estimator.save();
                            // Reconstruct a new estimator, including after two pending changed-regime samples.
                            TravelTimeEstimator loaded = new TravelTimeEstimator(etaSettings, etaDirectory, java.time.Clock.systemUTC());
                            loaded.load();
                            Field field = Metro.class.getDeclaredField("travelTimeEstimator"); field.setAccessible(true); field.set(railway, loaded);
                            for (int section = 0; section < 2; section++) {
                                double after = loaded.estimateSeconds(etaLine, stops.get(section), stops.get(section + 1));
                                require(Math.abs(after - before[section]) < 1e-9, "ETA changed on estimator reconstruction or duplicate arrival");
                                if (index == 7 || index == 31) require(Math.abs(after - etaDurationTotals[regime] / etaDurationCounts[regime]) < .8,
                                    "ETA did not converge after regime " + regime + ": " + after + " observed=" + etaDurationTotals[regime] / etaDurationCounts[regime]);
                            }
                            getLogger().info("ETA trip=" + index + " speed=" + speed + " posterior=" + Arrays.toString(before) +
                                " observedMean=" + etaDurationTotals[regime] / etaDurationCounts[regime]);
                            probePlayer.leaveVehicle(); cleanupTrain(); railway.getJourneyStore().flush();
                            require(world.getEntities().stream().noneMatch(RuntimeProbe.this::isRailwayEntity), "ETA fixture retained train entities");
                            later(() -> { try { etaCase(index + 1); } catch (Exception ex) { fail(ex); } });
                        } else require(!current.isFinished() && ticks < 800, "ETA train terminated/stalled before terminal");
                    } catch (Exception ex) { cancel(); fail(ex); }
                }
            }.runTaskTimer(RuntimeProbe.this, 1, 1);
        });
    }

    private boolean isRailwayEntity(Entity entity) {
        return entity instanceof Minecart || entity.getType().name().equals("HAPPY_GHAST") ||
            entity.getPersistentDataContainer().getKeys().stream().anyMatch(key -> key.getNamespace().equals("railway"));
    }

    private void reloadPlayerCase() throws Exception {
        // This fixture is registered with the real service heartbeat so reload owns its lifecycle.
        Field estimatorField = Metro.class.getDeclaredField("travelTimeEstimator"); estimatorField.setAccessible(true);
        estimatorField.set(railway, originalEstimator); originalEstimator = null;
        railway.getConfig().set("travel-time.enabled", originalTravelTimeEnabled);
        train = create("REACTIVE", 4, "MINECART");
        TrainInstance current = train;
        current.getLine().setServiceEnabled(true);
        PriceRule price = new PriceRule(PriceRule.PricingMode.DISTANCE, 2); price.setPerBlockRate(.5);
        current.getLine().setPriceRule(price);
        current.getNavigator().setTargetIndex(-1);
        current.setState(TrainInstance.TrainState.WAITING, Bukkit.getCurrentTick());
        railway.getLineServiceManager().registerService(current.getLine().getId(), current.getService());
        current.getService().addTrain(current, Bukkit.getCurrentTick());
        Minecart cart = current.getConsist().getLeadCar();
        probePlayer.teleport(cart.getLocation().clone().add(0, 1, 0));
        double before = railway.getVaultIntegration().getEconomy().getBalance(probePlayer);
        require(cart.addPassenger(probePlayer), "Reload fixture mount failed");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                require(current.isPassenger(probePlayer) && current.isMoving(), "Reload fixture was not traveling");
                Field journeysField = TrainInstance.class.getDeclaredField("journeys"); journeysField.setAccessible(true);
                Object journey = ((Map<?, ?>) journeysField.get(current)).get(probePlayer.getUniqueId());
                UUID journeyId = (UUID) journey.getClass().getMethod("getId").invoke(journey);
                JourneyStore.Checkpoint checkpoint = railway.getJourneyStore().get(journeyId);
                require(checkpoint != null && checkpoint.getDistance() > 5, "Reload fixture did not persist actual mileage");
                double expected = checkpoint.getExpected();
                var result = railway.reloadRailway();
                require(result.failureSummaries().isEmpty(), "Passenger reload stages failed: " + result.failureSummaries());
                require(probePlayer.getVehicle() == null && !current.isPassenger(probePlayer), "Reload retained passenger mount/index");
                require(railway.getLineServiceManager().getTrainByMinecart(cart.getUniqueId()) == null, "Reload retained cart UUID index");
                Field ownersField = PluginChunkTickets.class.getDeclaredField("owners"); ownersField.setAccessible(true);
                require(((Map<?, ?>) ownersField.get(railway.getLineServiceManager().getChunkTickets())).values().stream().noneMatch(value -> ((Set<?>) value).contains(current.getId())), "Reload retained train chunk ticket ownership");
                require(railway.getJourneyStore().get(journeyId) == null, "Reload retained settled active journey");
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + expected) < .001, "Reload distance fare mismatch");
                cleanupTrain();
                var again = railway.reloadRailway();
                require(again.failureSummaries().isEmpty(), "Repeated reload failed");
                require(Math.abs(railway.getVaultIntegration().getEconomy().getBalance(probePlayer) - before + expected) < .001, "Repeated reload charged again");
                long remaining = world.getEntities().stream().filter(this::isRailwayEntity).count();
                require(remaining == 0, "Reload left Railway entities");
                report.println("connected-player-distance-reload,45," + checkpoint.getDistance() + ",0,false," + remaining);
                getLogger().info("Connected player moving reload/repeated reload passed; distance=" + checkpoint.getDistance() + " fare=" + expected);
                finish();
            } catch (Exception ex) { fail(ex); }
        }, 45);
    }

    private void economy() throws Exception {
        // Three new UUIDs only; no existing player/account balances are touched.
        Object cmi = Bukkit.getPluginManager().getPlugin("CMI");
        Object manager = cmi.getClass().getMethod("getPlayerManager").invoke(cmi);
        Class<?> userType = Class.forName("com.Zrips.CMI.Containers.CMIUser", true, cmi.getClass().getClassLoader());
        List<Object> users = new ArrayList<>();
        List<OfflinePlayer> accounts = new ArrayList<>();
        Economy provider = railway.getVaultIntegration().getEconomy();
        try {
            for (int i = 0; i < 3; i++) {
                UUID uuid = UUID.randomUUID();
                Object user = userType.getConstructor(UUID.class).newInstance(uuid);
                userType.getMethod("setName", String.class).invoke(user, "rwprobe" + i + uuid.toString().substring(0, 6));
                manager.getClass().getMethod("addUser", userType).invoke(manager, user);
                users.add(user); accounts.add(Bukkit.getOfflinePlayer(uuid));
            }
            if (!provider.depositPlayer(accounts.get(0), 100).transactionSuccess()) throw new IllegalStateException("CMI test funding failed");
            Player payer = (Player) java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getUniqueId": return accounts.get(0).getUniqueId();
                    case "getName": return "rwprobe_payer";
                    case "getWorld": return world;
                    case "getServer": return Bukkit.getServer();
                    case "getPlayer": return proxy;
                    case "isOnline": return false;
                    case "hashCode": return accounts.get(0).getUniqueId().hashCode();
                    case "equals": return proxy == args[0];
                    case "toString": return "Railway probe payer";
                }
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == int.class) return 0;
                if (method.getReturnType() == long.class) return 0L;
                if (method.getReturnType() == double.class) return 0.0;
                return null;
            });
            FareJournal journal = new FareJournal(new File(getDataFolder(), "fare-probe-" + UUID.randomUUID() + ".tsv"));
            TicketService tickets = new TicketService(railway::getVaultIntegration, () -> true, journal);
            Line line = new Line("probe_fare", "probe_fare"); line.setOwner(accounts.get(1).getUniqueId());
            double payerBefore = provider.getBalance(accounts.get(0)), ownerBefore = provider.getBalance(accounts.get(1));
            UUID operation = UUID.randomUUID();
            if (tickets.chargeDueFare(payer, line, 7, operation) != TicketService.TicketChargeStatus.CHARGED ||
                tickets.chargeDueFare(payer, line, 7, operation) != TicketService.TicketChargeStatus.CHARGED ||
                Math.abs(provider.getBalance(accounts.get(0)) - (payerBefore - 7)) > .001 ||
                Math.abs(provider.getBalance(accounts.get(1)) - (ownerBefore + 7)) > .001) throw new IllegalStateException("Owner fare/idempotency mismatch");
            getLogger().info("CMI owner payment/idempotency passed: payer=" + provider.getBalance(accounts.get(0)) + " owner=" + provider.getBalance(accounts.get(1)));
            VaultIntegration vault = railway.getVaultIntegration();
            Field accountField = vault.getClass().getDeclaredField("account"); accountField.setAccessible(true);
            Object original = accountField.get(vault);
            try {
                // Discover the relocated module prefix from the actual field type.
                Class<?> accountClass = accountField.getType();
                Object companion = accountClass.getField("Companion").get(null);
                Object destination = companion.getClass().getMethod("parse", String.class).invoke(companion, "uuid:" + accounts.get(2).getUniqueId());
                vault.getClass().getMethod("useAccount", accountClass).invoke(vault, destination);
                line.setOwner(null);
                double systemBefore = provider.getBalance(accounts.get(2));
                if (tickets.chargeDueFare(payer, line, 5, UUID.randomUUID()) != TicketService.TicketChargeStatus.CHARGED ||
                    Math.abs(provider.getBalance(accounts.get(2)) - systemBefore - 5) > .001) throw new IllegalStateException("System routing mismatch");
                getLogger().info("CMI system routing passed: payer=" + provider.getBalance(accounts.get(0)) + " system=" + provider.getBalance(accounts.get(2)));
            } finally { vault.getClass().getMethod("useAccount", accountField.getType()).invoke(vault, original); }
            report.println("CMI-owner-system-idempotency,0,0,0,false,0");
        } finally {
            for (OfflinePlayer account : accounts) {
                double balance = provider.getBalance(account);
                if (balance > 0 && !provider.withdrawPlayer(account, balance).transactionSuccess()) getLogger().severe("Failed to zero probe account " + account.getUniqueId());
            }
            for (Object user : users) manager.getClass().getMethod("removeUser", userType).invoke(manager, user);
        }
    }

    private void cycles() throws Exception {
        railway.getConfig().set("train.physics-lead-kinematic", true);
        railway.getConfig().set("train-spacing", 1.6);
        for (int i = 0; i < 100; i++) {
            train = create(i % 2 == 0 ? "LEASHED" : "KINEMATIC", 4, i % 2 == 0 ? "MINECART" : "HAPPY_GHAST");
            cleanupTrain();
        }
        Bukkit.getScheduler().runTaskLater(this, () -> {
            long entities = world.getEntities().stream().filter(e -> !(e instanceof Player)).count();
            report.println("100-cleanup-cycles,0,0,0,false," + entities);
            getLogger().info("100 cleanup cycles remaining=" + entities);
            if (entities != 0) fail(new IllegalStateException("Cleanup leaked entities"));
            else { try { portals(); } catch (Exception ex) { fail(ex); } }
        }, 5);
    }

    private void portals() throws Exception {
        destinationWorld = Bukkit.createWorld(new WorldCreator("railway_probe_dest_20261007").generator(new ChunkGenerator() {
            @Override public ChunkData generateChunkData(World w, Random r, int x, int z, BiomeGrid b) { return createChunkData(w); }
            @Override public Location getFixedSpawnLocation(World w, Random r) { return new Location(w, .5, 66, .5); }
        }));
        destinationWorld.setAutoSave(false);
        for (Entity entity : destinationWorld.getEntities()) entity.remove();
        for (int x = -14; x <= 1; x++) destinationWorld.addPluginChunkTicket(x, 0, this);
        for (int x = -220; x <= 20; x++) {
            destinationWorld.getBlockAt(x, 63, 0).setType(Material.STONE, false);
            destinationWorld.getBlockAt(x, 64, 0).setType(Material.RAIL, false);
            Rail data = (Rail) destinationWorld.getBlockAt(x, 64, 0).getBlockData(); data.setShape(Rail.Shape.EAST_WEST);
            destinationWorld.getBlockAt(x, 64, 0).setBlockData(data, false);
        }
        for (int count : new int[]{1, 4, 32}) {
            for (String model : new String[]{"MINECART", "HAPPY_GHAST"}) {
                train = create("KINEMATIC", count, model);
                Portal portal = new Portal("probe_gate");
                portal.setEntrance(train.getConsist().getLeadCar().getLocation());
                Location target = new Location(destinationWorld, .5, 64.0625, .5, -90, 0);
                portal.setDestination(target);
                train.getLine().addPortal(portal.getId());
                Entity vehicle = model.equals("MINECART") ? train.getConsist().getLeadCar() : railway.getEntityModelController().getModelEntity(train.getConsist().getLeadCar());
                Zombie rider = world.spawn(vehicle.getLocation(), Zombie.class); rider.setAI(false); rider.setGravity(false);
                if (!vehicle.addPassenger(rider)) throw new IllegalStateException("Fixture passenger mount failed");
                if (!ServicePortalTransfer.INSTANCE.transfer(train, portal, Bukkit.getCurrentTick())) throw new IllegalStateException("Consist portal failed");
                for (Minecart cart : train.getConsist().getCars()) {
                    if (cart.getWorld() != destinationWorld) throw new IllegalStateException("Cart remained in source world");
                    if (model.equals("HAPPY_GHAST") && railway.getEntityModelController().getModelEntity(cart).getWorld() != destinationWorld) throw new IllegalStateException("Model remained in source world");
                }
                if (rider.getVehicle() != vehicle || rider.getWorld() != destinationWorld) throw new IllegalStateException("Passenger tree was not restored");
                rider.remove(); cleanupTrain();
                long remaining = world.getEntities().size() + destinationWorld.getEntities().size();
                report.println("portal-" + count + "-" + model + ",0,0,0,false," + remaining);
                if (remaining != 0) throw new IllegalStateException("Portal cleanup leak");
                getLogger().info("Cross-world portal " + count + " " + model + " passenger tree/cleanup passed");
            }
        }
        finish();
    }

    @SuppressWarnings("unchecked") private Map<String, Object> mutableMap(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true);
        return (Map<String, Object>) field.get(owner);
    }

    private void cleanupTrain() {
        if (train != null) { railway.getLineServiceManager().unregisterTrain(train); train.cleanup(); train = null; }
        try {
            for (String id : temporaryIds) {
                mutableMap(railway.getLineManager(), "lines").remove(id);
                mutableMap(railway.getStopManager(), "stops").remove(id);
            }
        } catch (Exception ex) { getLogger().severe(ex.toString()); }
        temporaryIds.clear();
    }

    private void fail(Exception ex) {
        getLogger().log(java.util.logging.Level.SEVERE, "PROBE FAILED", ex);
        if (running) { failures++; finish(); }
    }
    private void finish() {
        cleanupTrain();
        if (originalEstimator != null) {
            try {
                Field estimatorField = Metro.class.getDeclaredField("travelTimeEstimator"); estimatorField.setAccessible(true);
                estimatorField.set(railway, originalEstimator); originalEstimator = null;
            } catch (Exception ex) { getLogger().log(java.util.logging.Level.SEVERE, "Cannot restore estimator", ex); }
            railway.getConfig().set("travel-time.enabled", originalTravelTimeEnabled);
        }
        if (probePlayer != null) {
            probePlayer.leaveVehicle();
            if (probePermission != null) probePlayer.removeAttachment(probePermission);
            Economy provider = railway.getVaultIntegration().getEconomy();
            double difference = provider.getBalance(probePlayer) - originalBalance;
            boolean restored = difference >= 0 ? provider.withdrawPlayer(probePlayer, difference).transactionSuccess() : provider.depositPlayer(probePlayer, -difference).transactionSuccess();
            if (!restored) { failures++; getLogger().severe("Probe player balance restoration failed"); }
            probePlayer.teleport(originalPlayerLocation);
            probePlayer.setGameMode(originalGameMode);
            probePlayer = null; probePermission = null;
        }
        railway.getConfig().set("train-spacing", originalSpacing);
        railway.getConfig().set("train.physics-lead-kinematic", originalLeadControl);
        if (speedFixture) railway.getConfig().set("train.safe-speed-mode", originalSafeMode);
        try {
            Field display = railway.getEntityModelController().getClass().getDeclaredField("displayConfig");
            display.setAccessible(true); display.set(railway.getEntityModelController(), originalDisplayConfig);
        } catch (Exception ex) { getLogger().severe(ex.toString()); }
        if (world != null) world.removePluginChunkTickets(this);
        if (destinationWorld != null) destinationWorld.removePluginChunkTickets(this);
        if (report != null) { report.println(speedFixture ? "acceptance-failures," + failures + ",0,0,false,0,0,0,0,0," + (failures == 0 ? "PASS" : "FAIL") : "acceptance-failures," + failures + ",0,0,false,0"); report.close(); report = null; }
        running = false;
        journeyFixture = false;
        etaFixture = false; etaLine = null; etaDirectory = null; etaSettings = null;
        speedFixture = false;
        getLogger().info("Probe finished. Results: " + new File(getDataFolder(), "results.csv"));
    }
    @Override public void onDisable() {
        if (autorunTask != null) { autorunTask.cancel(); autorunTask = null; }
        if (running) finish();
        if (multiProbe != null) multiProbe.finish();
        if (dispatchProbe != null) dispatchProbe.finish();
        if (sectionProbe != null) sectionProbe.finish();
        if (modeProbe != null) modeProbe.shutdown();
    }
}
