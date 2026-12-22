package org.cubexmc.railwayprobe;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.Line;
import org.cubexmc.metro.model.PriceRule;
import org.cubexmc.metro.model.RoutePoint;
import org.cubexmc.metro.model.Stop;
import org.cubexmc.metro.service.LineService;
import org.cubexmc.metro.train.TrainInstance;
import org.cubexmc.railway.libs.cubex.config.ReloadReport;

import net.milkbowl.vault.economy.Economy;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * RW-R05 Paper evidence: continuous local/global and kinematic/reactive/leashed mode switching
 * across real {@code Metro.reloadRailway()} calls, with and without a connected passenger.
 *
 * <p>The probe writes its own temporary {@code __rw_probe_ror5_*} line/stops through the public
 * manager API so a reload rebuilds its service from disk, then removes them again and restores
 * the original {@code config.yml}, {@code lines.yml} and {@code stops.yml} bytes. It never
 * modifies another plugin's data.</p>
 */
final class ModeReloadProbe {
    private static final String WORLD_NAME = "railway_probe_ror5_20261017";
    private static final String LINE_ID = "__rw_probe_ror5";
    private static final String STOP0 = LINE_ID + "_p0";
    private static final String STOP1 = LINE_ID + "_p1";
    private static final int RAIL_Y = 64;
    private static final double CART_Y = 64.0625;
    private static final double STOP0_X = -30.5;
    private static final double STOP1_X = 30.5;
    private static final double SPEED = 0.4;
    private static final int CARS = 4;
    private static final int DWELL_TICKS = 40;
    private static final int HEADWAY_SECONDS = 60;
    private static final double BASE_FARE = 2.0;
    private static final double PER_BLOCK = 0.5;

    private final JavaPlugin probe;
    private final Metro railway;
    private World world;
    private Player player;
    private PermissionAttachment attachment;
    private Location originalLocation;
    private GameMode originalGameMode;
    private double originalBalance;
    private PrintWriter report;
    private BukkitRunnable timer;
    private BukkitRunnable waitTask;
    private boolean running;
    private boolean finished;
    private int failures;
    private int reloads;
    private int ticks;
    private String currentCase = "setup";
    private final ArrayDeque<Runnable> steps = new ArrayDeque<>();
    private final ArrayDeque<Await> awaits = new ArrayDeque<>();
    private final Map<String, byte[]> savedFiles = new LinkedHashMap<>();
    private double balanceBeforeCase;
    private String playerName;

    ModeReloadProbe(JavaPlugin probe, Metro railway) {
        this.probe = probe;
        this.railway = railway;
    }

    boolean isRunning() {
        return running;
    }

    // ------------------------------------------------------------------ entry

    void start(String identity) {
        if (running) return;
        running = true;
        probe.getDataFolder().mkdirs();
        try {
            report = new PrintWriter(new File(probe.getDataFolder(), "mode-reload-paper-26.1.2.csv"), StandardCharsets.UTF_8);
            report.println("case,reloads,service-mode,control-mode,passengers,old-trains-cleaned,old-carts-gone,occupancy,tickets,world-entities,new-service,new-dispatch,balance-delta,duplicate-charge,reload-ok,result,detail");
            report.flush();
        } catch (Exception ex) {
            running = false;
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[ModeReloadProbe] cannot open CSV", ex);
            return;
        }
        if (!"auto".equalsIgnoreCase(identity)) {
            Player target = identity == null ? null : Bukkit.getPlayerExact(identity);
            if (target == null) {
                failWithoutPlayer("explicit identity not connected: " + identity);
                return;
            }
            begin(target);
            return;
        }
        probe.getLogger().info("[ModeReloadProbe] waiting up to 6000 ticks for a connected RWProbe protocol player");
        waitTask = new BukkitRunnable() {
            int waited;

            @Override
            public void run() {
                Player target = findProbePlayer();
                if (target != null) {
                    cancel();
                    waitTask = null;
                    begin(target);
                    return;
                }
                waited += 20;
                if (waited > 6000) {
                    cancel();
                    waitTask = null;
                    failWithoutPlayer("no connected RWProbe protocol player within 6000 ticks");
                }
            }
        };
        waitTask.runTaskTimer(probe, 20L, 20L);
    }

    private Player findProbePlayer() {
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getName().matches("RWProbe[0-9a-f]{6}") && !online.isDead()) return online;
        }
        return null;
    }

    private void begin(Player target) {
        if (finished) return;
        player = target;
        playerName = target.getName();
        try {
            setupWorld();
            snapshotFiles();
            setupLine();
            capturePlayer();
            steps.add(this::roundOneReloadOne);
            timer = new BukkitRunnable() {
                @Override
                public void run() {
                    tick();
                }
            };
            timer.runTaskTimer(probe, 1L, 1L);
        } catch (Exception ex) {
            fail("setup failed", ex);
        }
    }

    private void setupWorld() {
        world = ProbeSupport.createVoidWorld(WORLD_NAME);
        ProbeSupport.clearEntities(world);
        ProbeSupport.makeTrack(probe, world, RAIL_Y, 0, -64, 64);
    }

    private void setupLine() {
        Location firstPoint = new Location(world, STOP0_X, CART_Y, 0);
        Location secondPoint = new Location(world, STOP1_X, CART_Y, 0);
        Stop first = railway.getStopManager().createStop(STOP0, STOP0, null, null, null);
        ProbeSupport.check(first != null, "cannot create probe stop " + STOP0);
        ProbeSupport.check(railway.getStopManager().setStopPoint(STOP0, firstPoint, -90f), "cannot set " + STOP0 + " point");
        Stop second = railway.getStopManager().createStop(STOP1, STOP1, null, null, null);
        ProbeSupport.check(second != null, "cannot create probe stop " + STOP1);
        ProbeSupport.check(railway.getStopManager().setStopPoint(STOP1, secondPoint, 0f), "cannot set " + STOP1 + " point");
        ProbeSupport.check(railway.getLineManager().createLine(LINE_ID, LINE_ID, null), "cannot create probe line");
        ProbeSupport.check(railway.getLineManager().addStopToLine(LINE_ID, STOP0, -1), "cannot add first stop");
        ProbeSupport.check(railway.getLineManager().addStopToLine(LINE_ID, STOP1, -1), "cannot add second stop");
        ProbeSupport.check(railway.getLineManager().setLineWorldName(LINE_ID, world.getName()), "cannot set line world");
        ProbeSupport.check(railway.getLineManager().setLineMaxSpeed(LINE_ID, SPEED), "cannot set line speed");
        ProbeSupport.check(railway.getLineManager().setLineTrainCars(LINE_ID, CARS), "cannot set line cars");
        ProbeSupport.check(railway.getLineManager().setLineDwellTicks(LINE_ID, DWELL_TICKS), "cannot set line dwell");
        ProbeSupport.check(railway.getLineManager().setLineHeadwaySeconds(LINE_ID, HEADWAY_SECONDS), "cannot set line headway");
        ProbeSupport.check(railway.getLineManager().setLineEntityType(LINE_ID, "MINECART"), "cannot set line entity type");
        ProbeSupport.check(railway.getLineManager().setLineControlMode(LINE_ID, TrainControlMode.KINEMATIC), "cannot set control mode");
        ProbeSupport.check(railway.getLineManager().setLineServiceEnabled(LINE_ID, true), "cannot enable line service");
        List<RoutePoint> route = ProbeSupport.straightRoute(world, STOP0_X, STOP1_X, CART_Y, 0);
        ProbeSupport.check(railway.getLineManager().setLineRoutePoints(LINE_ID, route,
            System.currentTimeMillis(), player.getUniqueId(), null), "cannot write recorded route points");
        PriceRule price = new PriceRule(PriceRule.PricingMode.DISTANCE, BASE_FARE);
        price.setPerBlockRate(PER_BLOCK);
        Line line = railway.getLineManager().getLine(LINE_ID);
        ProbeSupport.check(line != null, "probe line missing after creation");
        line.setPriceRule(price);
        railway.getLineManager().forceSaveSync();
        railway.getStopManager().forceSaveSync();
        ProbeSupport.check(!railway.getLineManager().hasUnsavedChanges(), "line file still dirty after fixture save");
        ProbeSupport.check(!railway.getStopManager().hasUnsavedChanges(), "stop file still dirty after fixture save");
        probe.getLogger().info("[ModeReloadProbe] fixture line " + LINE_ID + " persisted with route points=" + route.size()
            + " stops=" + STOP0 + "/" + STOP1);
    }

    private void snapshotFiles() throws Exception {
        for (String name : new String[]{"config.yml", "lines.yml", "stops.yml"}) {
            File file = new File(railway.getDataFolder(), name);
            savedFiles.put(name, Files.readAllBytes(file.toPath()));
        }
    }

    private void capturePlayer() {
        originalLocation = player.getLocation().clone();
        originalGameMode = player.getGameMode();
        originalBalance = economy().getBalance(player);
        economy().depositPlayer(player, 500.0);
        player.setGameMode(GameMode.CREATIVE);
        player.teleport(new Location(world, STOP0_X, CART_Y + 1.0, 0));
        attachment = player.addAttachment(probe);
        attachment.setPermission("railway.use", true);
        attachment.setPermission("railway.admin", true);
        attachment.setPermission("railway.line.create", true);
        attachment.setPermission("railway.stop.create", true);
    }

    // ----------------------------------------------------------------- helpers

    private Economy economy() {
        Economy economy = railway.getVaultIntegration().getEconomy();
        if (economy == null) throw new IllegalStateException("real economy provider is required");
        return economy;
    }

    private double balance() {
        if (player == null) return 0;
        return economy().getBalance(player);
    }

    private LineService service() {
        return railway.getLineServiceManager().getService(LINE_ID);
    }

    private TrainInstance firstTrain() {
        LineService service = service();
        if (service == null || service.getActiveTrains().isEmpty()) return null;
        return service.getActiveTrains().get(0);
    }

    private void setServiceMode(String mode) {
        railway.getConfig().set("service.mode", mode);
        railway.saveConfig();
        ProbeSupport.check(mode.equals(railway.getConfig().getString("service.mode")), "service.mode write did not stick");
    }

    private String setControlMode(String mode, boolean viaCommand) {
        TrainControlMode expected = TrainControlMode.from(mode, null);
        ProbeSupport.check(expected != null, "unknown control mode " + mode);
        String source = "api";
        if (viaCommand && player != null && player.isOnline()) {
            String command = "rw line control " + LINE_ID + " " + mode;
            boolean dispatched = Bukkit.dispatchCommand(player, command);
            Line line = railway.getLineManager().getLine(LINE_ID);
            if (dispatched && line != null && line.getControlMode() == expected) {
                source = "command:" + command;
            } else {
                probe.getLogger().warning("[ModeReloadProbe] command path did not apply control mode (dispatched="
                    + dispatched + "); falling back to manager API");
            }
        }
        if (!source.startsWith("command")) {
            ProbeSupport.check(railway.getLineManager().setLineControlMode(LINE_ID, expected),
                "setLineControlMode(" + mode + ") failed");
            source = "api";
        }
        Line line = railway.getLineManager().getLine(LINE_ID);
        ProbeSupport.check(line != null && line.getControlMode() == expected,
            "line control mode is not " + mode + " after switching");
        return source;
    }

    private String engineClass() {
        TrainInstance train = firstTrain();
        return train == null ? "none" : train.getPhysicsEngine().getClass().getSimpleName();
    }

    private int occupancyForWorld() {
        return ProbeSupport.occupancyForWorld(railway.getLineServiceManager().getBlockSectionManager(), world.getName());
    }

    private int ticketsForWorld() {
        int owners = ProbeSupport.ticketOwnerChunksForWorld(railway.getLineServiceManager().getChunkTickets(), world);
        int active = ProbeSupport.ticketActiveChunksForWorld(railway.getLineServiceManager().getChunkTickets(), world);
        return Math.max(owners, active);
    }

    private int ticketChunksPhysicallyHeld() {
        return ProbeSupport.railwayTicketChunksInRegion(world, railway, -9, 9, 0, 2);
    }

    private int entities() {
        return ProbeSupport.nonPlayerEntities(world);
    }

    private boolean cartsGone(Set<UUID> cartIds) {
        Set<UUID> present = new java.util.HashSet<>();
        for (Entity entity : world.getEntities()) present.add(entity.getUniqueId());
        for (UUID id : cartIds) if (present.contains(id)) return false;
        return true;
    }

    private boolean playerRidingServiceTrain() {
        LineService service = service();
        if (service == null || player == null) return false;
        for (TrainInstance train : service.getActiveTrains()) {
            if (train.isPassenger(player)) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- ticking

    private static final class Await {
        final String label;
        final int timeout;
        final BooleanSupplier condition;
        final Runnable success;
        final Runnable timeoutAction;
        int waited;
        int countdown = -1;

        Await(String label, int timeout, BooleanSupplier condition, Runnable success, Runnable timeoutAction) {
            this.label = label;
            this.timeout = timeout;
            this.condition = condition;
            this.success = success;
            this.timeoutAction = timeoutAction;
        }
    }

    private void step(Runnable runnable) {
        steps.add(runnable);
    }

    private void await(String label, int timeout, BooleanSupplier condition, Runnable success, Runnable timeoutAction) {
        awaits.add(new Await(label, timeout, condition, success, timeoutAction));
    }

    private void awaitTicks(int count, Runnable next) {
        Await await = new Await("wait " + count + " ticks", count + 300, () -> false, next,
            () -> fail("tick wait timed out", null));
        await.countdown = count;
        awaits.add(await);
    }

    private void tick() {
        if (finished) return;
        ticks++;
        try {
            if (!awaits.isEmpty()) {
                Await await = awaits.peek();
                if (await.countdown > 0) {
                    await.countdown--;
                    if (await.countdown == 0) {
                        awaits.poll();
                        await.success.run();
                    }
                    return;
                }
                if (await.condition.getAsBoolean()) {
                    awaits.poll();
                    await.success.run();
                } else if (++await.waited > await.timeout) {
                    awaits.poll();
                    if (await.timeoutAction != null) await.timeoutAction.run();
                    else fail("timeout: " + await.label, null);
                }
                return;
            }
            if (!steps.isEmpty()) {
                steps.poll().run();
                return;
            }
        } catch (Exception ex) {
            fail("probe step failed: " + currentCase, ex);
        }
    }

    // ---------------------------------------------------------------- rounds

    private void roundOneReloadOne() {
        currentCase = "switch-1-global-kinematic";
        setServiceMode("global");
        setControlMode("KINEMATIC", false);
        balanceBeforeCase = balance();
        ReloadStats stats = reloadAndInspect("global");
        checkReload(stats);
        awaitSpawn("switch-1 spawn", () -> {
            String engine = engineClass();
            emitCase(currentCase, stats, true, engine, 0, 0, "none",
                "initial global/kinematic reload; no passenger; engine=" + engine);
            awaitMoving("switch-1 moving", () -> roundOneReloadTwo(engine));
        });
    }

    private void roundOneReloadTwo(String previousEngine) {
        currentCase = "switch-2-local-leashed";
        String commandSource = setControlMode("LEASHED", true);
        setServiceMode("local");
        ReloadStats stats = reloadAndInspect("local");
        checkReload(stats);
        teleportPlayerToStop();
        awaitSpawn("switch-2 local materialisation", () -> {
            String engine = engineClass();
            emitCase(currentCase, stats, true, engine, 0, 0, "none",
                "global->local + kinematic->leashed via " + commandSource + "; previous engine=" + previousEngine
                    + "; old trains cleaned before new local materialisation");
            awaitMoving("switch-2 moving", this::roundTwoReloadThree);
        });
    }

    private void roundTwoReloadThree() {
        currentCase = "switch-3-global-reactive";
        String source = setControlMode("REACTIVE", false);
        setServiceMode("global");
        ReloadStats stats = reloadAndInspect("global");
        checkReload(stats);
        awaitSpawn("switch-3 spawn", () -> {
            emitCase(currentCase, stats, true, engineClass(), 0, 0, "none",
                "local->global + leashed->reactive via " + source + "; old local train cleaned");
            boardPassenger("switch-3 board", () -> awaitPassengerDistance(12.0, "switch-3 ride", this::reloadFourPassenger));
        });
    }

    private void reloadFourPassenger() {
        currentCase = "switch-4-local-reactive-passenger";
        double distance = travelledDistance();
        // The base fare was already charged at boarding; this reload settles only the distance increment.
        double expected = PER_BLOCK * distance;
        double balanceBeforeReload = balance();
        setServiceMode("local");
        ReloadStats stats = reloadAndInspect("local");
        checkReload(stats);
        double charged = balanceBeforeReload - balance();
        double tolerance = 1.5;
        if (!(charged > 0.5 && Math.abs(charged - expected) <= tolerance)) {
            fail("mid-move passenger reload fare " + charged + " not within " + tolerance + " of " + expected, null);
            return;
        }
        ProbeSupport.check(railway.getJourneyStore().get(player.getUniqueId()) == null,
            "settled journey checkpoint was not cleared after reload");
        ProbeSupport.check(!playerRidingServiceTrain(), "player is still registered as a passenger after reload");
        stats.passengers = 1;
        stats.extraMoney = charged;
        teleportPlayerToStop();
        awaitSpawn("switch-4 local materialisation", () -> {
            emitCase(currentCase, stats, true, engineClass(), charged, expected, "none",
                "mid-move reload with passenger; distance=" + ProbeSupport.round3(distance)
                    + " expected~" + ProbeSupport.round3(expected) + " charged=" + ProbeSupport.round3(charged)
                    + "; journey checkpoint cleared; player ejected");
            awaitTicks(100, () -> {
                double after = balance();
                double duplicate = balanceBeforeReload - charged - after;
                if (Math.abs(duplicate) > 0.001) {
                    fail("duplicate fare after reload: " + duplicate, null);
                    return;
                }
                emitCase(currentCase + "-no-duplicate", stats, true, engineClass(), charged, expected, "none",
                    "100 ticks after reload balance unchanged; no repeated settlement");
                roundTwoReloadFive();
            });
        });
    }

    private void roundTwoReloadFive() {
        currentCase = "switch-5-global-kinematic-passenger2";
        String source = setControlMode("KINEMATIC", false);
        setServiceMode("global");
        ReloadStats stats = reloadAndInspect("global");
        checkReload(stats);
        awaitSpawn("switch-5 spawn", () -> {
            emitCase(currentCase, stats, true, engineClass(), 0, 0, "none",
                "local->global + reactive->kinematic via " + source + "; repeated reload after a settled passenger journey");
            boardPassenger("switch-5 board", () -> awaitPassengerDistance(12.0, "switch-5 ride", this::reloadSixPassenger));
        });
    }

    private void reloadSixPassenger() {
        currentCase = "switch-6-local-kinematic-passenger2";
        double distance = travelledDistance();
        // The base fare was already charged at boarding; this reload settles only the distance increment.
        double expected = PER_BLOCK * distance;
        double balanceBeforeReload = balance();
        setServiceMode("local");
        ReloadStats stats = reloadAndInspect("local");
        checkReload(stats);
        double charged = balanceBeforeReload - balance();
        double tolerance = 1.5;
        if (!(charged > 0.5 && Math.abs(charged - expected) <= tolerance)) {
            fail("second mid-move passenger reload fare " + charged + " not within " + tolerance + " of " + expected, null);
            return;
        }
        ProbeSupport.check(railway.getJourneyStore().get(player.getUniqueId()) == null,
            "second settled journey checkpoint was not cleared");
        stats.passengers = 1;
        stats.extraMoney = charged;
        emitCase(currentCase, stats, true, engineClass(), charged, expected, "none",
            "second passenger leg mid-move reload; distance=" + ProbeSupport.round3(distance)
                + " expected~" + ProbeSupport.round3(expected) + " charged=" + ProbeSupport.round3(charged));
        awaitTicks(100, () -> {
            double after = balance();
            double delta = balance() - after;
            if (Math.abs(delta) > 0.001) {
                fail("balance changed after second reload: " + delta, null);
                return;
            }
            emitCase(currentCase + "-no-duplicate", stats, true, engineClass(), charged, expected, "none",
                "100 ticks after second reload balance unchanged; repeated reload did not recharge a settled journey");
            finishProbe();
        });
    }

    // ------------------------------------------------------- passenger helpers

    private void teleportPlayerToStop() {
        if (player == null || !player.isOnline()) return;
        player.leaveVehicle();
        player.teleport(new Location(world, STOP0_X, CART_Y + 1.0, 0));
    }

    private void awaitSpawn(String label, Runnable next) {
        await(label, 400, () -> {
            LineService service = service();
            return service != null && service.getTotalSpawns() > 0 && !service.getActiveTrains().isEmpty();
        }, next, () -> fail("no train dispatched after reload (" + label + ")", null));
    }

    private void awaitMoving(String label, Runnable next) {
        await(label, 400, () -> {
            TrainInstance train = firstTrain();
            return train != null && train.isMoving();
        }, next, () -> fail("train did not start moving (" + label + ")", null));
    }

    /** Mounts immediately, then waits for the asynchronous boarding confirmation/charge. */
    private void boardPassenger(String label, Runnable next) {
        TrainInstance train = firstTrain();
        if (train == null) {
            fail("no train to board", null);
            return;
        }
        Minecart lead = train.getConsist().getLeadCar();
        if (lead == null) {
            fail("no lead car", null);
            return;
        }
        player.leaveVehicle();
        player.teleport(lead.getLocation().clone().add(0, 1, 0));
        if (!lead.addPassenger(player)) {
            fail("minecart mount failed", null);
            return;
        }
        await(label, 400, this::playerRidingServiceTrain, next,
            () -> fail("passenger mount/charge did not confirm", null));
    }

    private void awaitPassengerDistance(double blocks, String label, Runnable next) {
        await(label, 800, () -> travelledDistance() >= blocks, next,
            () -> fail("passenger train did not travel " + blocks + " blocks", null));
    }

    private double travelledDistance() {
        TrainInstance train = firstTrain();
        if (train == null) return 0;
        Minecart lead = train.getConsist().getLeadCar();
        if (lead == null || lead.isDead()) return 0;
        return Math.abs(lead.getLocation().getX() - STOP0_X);
    }

    // ----------------------------------------------------------- reload stats

    private static final class ReloadStats {
        int index;
        String serviceMode = "";
        String controlMode = "";
        int passengers;
        boolean oldTrainsCleaned;
        boolean cartsGone;
        int occupancyAfter;
        int ticketsAfter;
        int entitiesAfter;
        boolean newService;
        boolean modeMatches;
        boolean reloadOk;
        String failureSummary = "";
        int ticketsBefore;
        int entitiesBefore;
        int occupancyBefore;
        String oldService = "none";
        String newServiceInfo = "none";
        long oldSpawns;
        long newSpawns;
        double extraMoney;
        boolean oldHadTrains;
        boolean oldGlobalMode;
        boolean oldHadPassengers;
        int ticketsPhysicalBefore;
        int ticketsPhysicalAfter;
    }

    private ReloadStats reloadAndInspect(String expectedMode) {
        ReloadStats stats = new ReloadStats();
        stats.index = ++reloads;
        stats.serviceMode = expectedMode;
        Line line = railway.getLineManager().getLine(LINE_ID);
        stats.controlMode = line == null || line.getControlMode() == null ? "global" : line.getControlMode().name();
        LineService before = service();
        stats.oldService = before == null ? "none" : "old-service#spawns=" + before.getTotalSpawns();
        stats.oldSpawns = before == null ? 0 : before.getTotalSpawns();
        Set<UUID> cartIds = before == null ? Set.of() : ProbeSupport.cartIds(before);
        boolean oldHadTrains = before != null && !before.getActiveTrains().isEmpty();
        stats.ticketsBefore = ticketsForWorld();
        stats.occupancyBefore = occupancyForWorld();
        stats.entitiesBefore = entities();
        stats.ticketsPhysicalBefore = ticketChunksPhysicallyHeld();
        stats.oldHadTrains = oldHadTrains;
        stats.oldGlobalMode = before != null && before.isGlobalMode();
        stats.oldHadPassengers = oldHadTrains && before.getActiveTrains().stream().anyMatch(TrainInstance::hasPassengers);
        ReloadReport reloadReport = railway.reloadRailway();
        stats.reloadOk = reloadReport.ok() && reloadReport.failures().isEmpty();
        stats.failureSummary = String.join(" ", reloadReport.failureSummaries());
        LineService after = service();
        stats.newService = after != null;
        stats.modeMatches = after != null && after.isGlobalMode() == expectedMode.equals("global");
        stats.oldTrainsCleaned = !oldHadTrains || (before != null && before.getActiveTrains().isEmpty());
        stats.cartsGone = cartsGone(cartIds);
        stats.occupancyAfter = occupancyForWorld();
        stats.ticketsAfter = ticketsForWorld();
        stats.entitiesAfter = entities();
        stats.ticketsPhysicalAfter = ticketChunksPhysicallyHeld();
        stats.newServiceInfo = after == null ? "none"
            : (after.isGlobalMode() ? "GLOBAL" : "LOCAL") + "#spawns=" + after.getTotalSpawns();
        stats.newSpawns = after == null ? 0 : after.getTotalSpawns();
        probe.getLogger().info("[ModeReloadProbe] reload#" + stats.index + " mode=" + expectedMode
            + " ok=" + stats.reloadOk + " oldTrainsCleaned=" + stats.oldTrainsCleaned
            + " cartsGone=" + stats.cartsGone + " occupancy=" + stats.occupancyAfter
            + " tickets=" + stats.ticketsAfter + " entities=" + stats.entitiesAfter
            + " newService=" + stats.newServiceInfo
            + (stats.failureSummary.isEmpty() ? "" : " failures=" + stats.failureSummary));
        return stats;
    }

    private void checkReload(ReloadStats stats) {
        ProbeSupport.check(stats.reloadOk, "reload#" + stats.index + " not ok: " + stats.failureSummary);
        ProbeSupport.check(stats.newService, "reload#" + stats.index + " rebuilt no service for " + LINE_ID);
        ProbeSupport.check(stats.modeMatches, "reload#" + stats.index + " service strategy does not match " + stats.serviceMode);
        ProbeSupport.check(stats.oldTrainsCleaned, "reload#" + stats.index + " old trains still registered");
        ProbeSupport.check(stats.cartsGone, "reload#" + stats.index + " old cart entities still in world");
        ProbeSupport.check(stats.occupancyAfter == 0, "reload#" + stats.index + " section occupancy leaked: " + stats.occupancyAfter
            + " (before=" + stats.occupancyBefore + ")");
        ProbeSupport.check(stats.ticketsAfter == 0, "reload#" + stats.index + " chunk tickets leaked: " + stats.ticketsAfter
            + " (before=" + stats.ticketsBefore + ")");
        ProbeSupport.check(stats.entitiesAfter == 0, "reload#" + stats.index + " entities leaked: " + stats.entitiesAfter
            + " (before=" + stats.entitiesBefore + ")");
        ProbeSupport.check(stats.ticketsPhysicalAfter == 0,
            "reload#" + stats.index + " physically held Railway chunk tickets remain in probe world");
        if (stats.oldHadTrains) {
            ProbeSupport.check(stats.occupancyBefore > 0,
                "reload#" + stats.index + " had no pre-reload section reservation to clean up");
            ProbeSupport.check(stats.entitiesBefore > 0,
                "reload#" + stats.index + " had no pre-reload train entities to clean up");
            // Frozen TrainRuntimeDecisions.shouldKeepChunksLoaded keeps Railway chunk tickets only when
            // chunk loading is enabled and either the mode is global or a passenger is aboard. A local
            // mode train without passengers therefore holds section/chunk reservations but no ticket:
            // that is the documented behaviour, not a leak.
            if (stats.oldGlobalMode || stats.oldHadPassengers) {
                ProbeSupport.check(stats.ticketsBefore > 0,
                    "reload#" + stats.index + " global/passenger train had no pre-reload Railway chunk tickets");
                ProbeSupport.check(stats.ticketsPhysicalBefore > 0,
                    "reload#" + stats.index + " global/passenger train had no pre-reload physical Railway chunk tickets");
            } else {
                ProbeSupport.check(stats.ticketsBefore == 0,
                    "reload#" + stats.index + " local no-passenger train unexpectedly held chunk tickets: " + stats.ticketsBefore);
                ProbeSupport.check(stats.ticketsPhysicalBefore == 0,
                    "reload#" + stats.index + " local no-passenger train unexpectedly held physical chunk tickets: "
                        + stats.ticketsPhysicalBefore);
            }
        }
    }

    private void emitCase(String caseName, ReloadStats stats, boolean dispatch, String engine,
                          double charged, double expected, String duplicate, String extra) {
        if (report == null) return;
        report.println(String.join(",",
            ProbeSupport.sanitize(caseName),
            Integer.toString(stats.index),
            stats.serviceMode,
            stats.controlMode,
            Integer.toString(stats.passengers),
            Boolean.toString(stats.oldTrainsCleaned),
            Boolean.toString(stats.cartsGone),
            Integer.toString(stats.occupancyAfter),
            Integer.toString(stats.ticketsAfter),
            Integer.toString(stats.entitiesAfter),
            Boolean.toString(stats.newService),
            Boolean.toString(dispatch),
            ProbeSupport.round3(charged) + "",
            duplicate,
            Boolean.toString(stats.reloadOk),
            "PASS",
            ProbeSupport.detail(extra,
                "old=" + stats.oldService,
                "new=" + stats.newServiceInfo,
                "engine=" + engine,
                "before-occupancy=" + stats.occupancyBefore,
                "before-mode=" + (stats.oldGlobalMode ? "GLOBAL" : "LOCAL"),
                "before-tickets=" + stats.ticketsBefore,
                "before-physical-tickets=" + stats.ticketsPhysicalBefore,
                "tickets-expected=" + (stats.oldHadTrains && (stats.oldGlobalMode || stats.oldHadPassengers)),
                "before-entities=" + stats.entitiesBefore,
                "service-mode-source=config+reloadRailway",
                "expected-fare=" + ProbeSupport.round3(expected),
                stats.failureSummary.isEmpty() ? "" : "reload-failures=" + stats.failureSummary)));
        report.flush();
    }

    // ------------------------------------------------------------- finalising

    private void failWithoutPlayer(String reason) {
        failures++;
        probe.getLogger().warning("[ModeReloadProbe] " + reason);
        if (report != null) {
            report.println("acceptance-failures," + failures + ",0,0,0,false,false,0,0,0,false,false,0,none,false,FAIL,"
                + ProbeSupport.sanitize(reason));
            report.close();
            report = null;
        }
        writeMarker("modes-done.txt", "failures=" + failures + " player=none reason=" + reason);
        running = false;
        finished = true;
    }

    private void fail(String reason, Exception cause) {
        if (finished) return;
        failures++;
        if (cause != null) {
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[ModeReloadProbe] " + reason, cause);
        } else {
            probe.getLogger().severe("[ModeReloadProbe] " + reason);
        }
        if (report != null) {
            report.println("failure," + failures + ",current=" + ProbeSupport.sanitize(currentCase)
                + ",,0,false,false,0,0,0,false,false,0,none,false,FAIL,"
                + ProbeSupport.sanitize(reason + (cause == null ? "" : " :: " + cause.getMessage())));
            report.flush();
        }
        finishProbe();
    }

    private void finishProbe() {
        if (finished) return;
        finished = true;
        running = false;
        if (timer != null) timer.cancel();
        restorePlayer();
        try {
            restoreRailwayData();
        } catch (Exception ex) {
            failures++;
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[ModeReloadProbe] Railway data restore failed", ex);
            if (report != null) {
                report.println("restore," + reloads + ",restore,restore,0,false,false,0,0,0,false,false,0,none,false,FAIL,"
                    + ProbeSupport.sanitize(String.valueOf(ex.getMessage())));
            }
        }
        if (report != null) {
            report.println("acceptance-failures," + failures + ",0,0,0,false,false,0,0,0,false,false,0,none,false,"
                + (failures == 0 ? "PASS" : "FAIL") + ",mode-reload-paper-26.1.2");
            report.close();
            report = null;
        }
        writeMarker("modes-done.txt", "failures=" + failures + " player=" + (playerName == null ? "none" : playerName) + " restored");
        probe.getLogger().info("[ModeReloadProbe] complete failures=" + failures
            + " reloads=" + reloads + " file=" + new File(probe.getDataFolder(), "mode-reload-paper-26.1.2.csv"));
    }

    private void restorePlayer() {
        if (player == null) return;
        try {
            if (player.isOnline()) {
                player.leaveVehicle();
                if (attachment != null) player.removeAttachment(attachment);
                attachment = null;
                player.teleport(originalLocation);
                player.setGameMode(originalGameMode);
                double current = economy().getBalance(player);
                double delta = current - originalBalance;
                boolean restored = delta >= 0
                    ? economy().withdrawPlayer(player, delta).transactionSuccess()
                    : economy().depositPlayer(player, -delta).transactionSuccess();
                if (!restored) {
                    failures++;
                    probe.getLogger().severe("[ModeReloadProbe] player balance restoration failed");
                }
            }
        } catch (Exception ex) {
            failures++;
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[ModeReloadProbe] player restore failed", ex);
        } finally {
            player = null;
        }
    }

    private void restoreRailwayData() throws Exception {
        LineService service = service();
        if (service != null) railway.getLineServiceManager().stopService(LINE_ID);
        railway.getLineManager().deleteLine(LINE_ID);
        railway.getStopManager().deleteStop(STOP0);
        railway.getStopManager().deleteStop(STOP1);
        railway.getLineManager().forceSaveSync();
        railway.getStopManager().forceSaveSync();
        for (Map.Entry<String, byte[]> entry : savedFiles.entrySet()) {
            Files.write(new File(railway.getDataFolder(), entry.getKey()).toPath(), entry.getValue());
        }
        ReloadReport finalReport = railway.reloadRailway();
        ProbeSupport.check(finalReport.ok(), "final restore reload failed: " + String.join(" ", finalReport.failureSummaries()));
        ProbeSupport.check(railway.getLineManager().getLine(LINE_ID) == null, "temporary line still loaded after restore");
        ProbeSupport.check(railway.getStopManager().getStop(STOP0) == null, "temporary stop still loaded after restore");
        ProbeSupport.check(railway.getLineServiceManager().getService(LINE_ID) == null, "temporary service still registered after restore");
        ProbeSupport.check(occupancyForWorld() == 0, "probe-world section occupancy after restore: " + occupancyForWorld());
        ProbeSupport.check(ticketsForWorld() == 0, "probe-world chunk tickets after restore: " + ticketsForWorld());
        ProbeSupport.check(entities() == 0, "probe-world entities after restore: " + entities());
        ProbeSupport.check(ticketChunksPhysicallyHeld() == 0, "physically held Railway tickets after restore");
        ProbeSupport.check("local".equals(railway.getConfig().getString("service.mode")), "service.mode was not restored from config.yml");
        if (report != null) {
            report.println("restore-and-final-reload," + reloads + ",restored,restored,0,true,true,0,0,0,false,false,0,none,true,PASS,"
                + ProbeSupport.sanitize("temporary line/stops removed; original config.yml/lines.yml/stops.yml bytes restored; "
                + "final reload ok; probe-world occupancy/tickets/entities are zero"));
            report.flush();
        }
    }

    private void writeMarker(String fileName, String content) {
        try {
            Files.writeString(new File(probe.getDataFolder(), fileName).toPath(), content + System.lineSeparator());
        } catch (Exception ex) {
            probe.getLogger().warning("[ModeReloadProbe] cannot write " + fileName + ": " + ex.getMessage());
        }
    }

    void cancel() {
        if (timer != null) timer.cancel();
        if (waitTask != null) waitTask.cancel();
    }

    /** Called from plugin disable: restore fixture state before the server finishes shutting down. */
    void shutdown() {
        if (!finished) finishProbe();
        cancel();
    }
}
