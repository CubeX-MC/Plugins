package org.cubexmc.railwayprobe;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import net.milkbowl.vault.economy.Economy;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.event.MetroTrainArrivalEvent;
import org.cubexmc.metro.event.MetroTrainDepartureEvent;
import org.cubexmc.metro.model.Line;
import org.cubexmc.metro.service.LineService;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Build-only Folia lifecycle + real-train probe for Railway RW-R01 / S7.
 *
 * Companion to the patched candidate jar (main = {@link FoliaMetro}). It builds a short
 * straight track on the isolated Folia world, creates a global-mode service line, lets the
 * real heartbeat spawn and move a two-car physical train, samples cart positions/cleanup on
 * region threads, then runs three real {@code /rw reload} round-trips and scans the server
 * log for Folia ownership violations. Never packaged into the release jar.
 */
public final class FoliaLifecycleProbe extends JavaPlugin {
    private static final String LINE_ID = "__rw_folia_probe_line";
    private static final String STOP_A = "__rw_folia_probe_a";
    private static final String STOP_B = "__rw_folia_probe_b";
    private static final String STOP_C = "__rw_folia_probe_c";
    private static final String PREFIX = "[FoliaLifecycleProbe] ";
    private static final int TRACK_Y = 100;
    private static final int TRACK_Z = 16;
    private static final int TRACK_X_START = 4;
    private static final int TRACK_X_END = 76;
    private static final int LARGE_RAIL_START = 0;
    private static final int LARGE_RAIL_END = 120;
    private static final int LARGE_STOP_A_X = 100;
    private static final int LARGE_STOP_B_X = 120;
    private static final int STOP_A_X = 24;
    private static final int STOP_B_X = 68;
    private static final int PLAYER_STOP_B_X = 48;
    private static final int PLAYER_STOP_C_X = 72;
    private static final String[][] MATRIX_CASES = {
        {"KINEMATIC", "1"},
        {"KINEMATIC", "4"},
        {"REACTIVE", "2"},
        {"REACTIVE", "4"},
        {"LEASHED", "2"},
        {"LEASHED", "4"},
        {"REACTIVE_MODEL", "2"},
    };
    private static final String[] FORBIDDEN = {
        "non-owned region",
        "Async chunk retrieval",
        "Cannot teleport entity async",
        "Cannot add entity off-main thread",
        "failed main thread check",
        "Entity is not in this world",
        "must be called from the owning thread",
        "TickThread.ensureTickThread",
    };

    private Metro railway;
    private PrintWriter csv;
    private NamespacedKey trainKey;
    private NamespacedKey controlKey;
    private NamespacedKey modelKey;
    private NamespacedKey leashKey;
    private LineService probeService;
    private boolean matrixMode;
    private boolean matrixFixturesCreated;
    private boolean matrixModelEnabled;
    private int matrixIndex;
    private String matrixCaseLabel = "";
    private int matrixCaseCars;
    private String matrixCaseMode = "";
    private final AtomicInteger eventDepartures = new AtomicInteger();
    private final AtomicInteger eventArrivals = new AtomicInteger();
    private final AtomicInteger portalMoveEvents = new AtomicInteger();
    private final AtomicInteger modelSpawnEvents = new AtomicInteger();
    private volatile String modelSpawnThread;
    private volatile String portalMoveThread;
    private final List<Location> matrixFirstSample = new ArrayList<>();
    private final List<UUID> matrixFirstSampleIds = new ArrayList<>();
    private int matrixTaggedCount;
    private int matrixModelCount;
    private int matrixLeashCount;
    private int matrixAllayCount;
    private boolean playerMode = Boolean.getBoolean("rwprobe.player");
    private boolean localMode = Boolean.getBoolean("rwprobe.local");
    private boolean f7Mode = Boolean.getBoolean("rwprobe.f7");
    private boolean returnObserved;
    private boolean bankMode = Boolean.getBoolean("rwprobe.bank");
    private boolean modeSwitchMode = Boolean.getBoolean("rwprobe.modeswitch");
    private boolean ticketMode = Boolean.getBoolean("rwprobe.tickets");
    private boolean largeMode = Boolean.getBoolean("rwprobe.large");
    private boolean portalMode = Boolean.getBoolean("rwprobe.portal");
    private boolean crossWorldMode = Boolean.getBoolean("rwprobe.crossworld");
    private boolean oneWayMode = Boolean.getBoolean("rwprobe.oneway");
    private boolean cycleMode = Boolean.getBoolean("rwprobe.cycle");
    private boolean cycleModelsMode = Boolean.getBoolean("rwprobe.cyclemodels");
    private boolean reloadOnlyMode = Boolean.getBoolean("rwprobe.reloadonly");
    private final int cycleTarget = Integer.getInteger("rwprobe.cycles", 20);
    private int cycleIndex;
    private int cycleSpawnAttempts;
    private final int probeCars = Integer.getInteger("rwprobe.cars", 2);
    private final boolean portalLarge = Boolean.getBoolean("rwprobe.portal")
        && Integer.getInteger("rwprobe.cars", 2) >= 8;
    private static final int PORTAL_LARGE_TRIGGER_X = 110;
    private static final int PORTAL_LARGE_DEST_X = 1140;
    private static final int CW_DEST_X = 120;
    private static final int CW_DEST_START = 60;
    private static final int CW_DEST_END = 160;
    private static final int CW_DEST_Z = 100;
    private final boolean realEconomy = Boolean.getBoolean("rwprobe.realeconomy");
    private final boolean ownerRouting = Boolean.getBoolean("rwprobe.ownerrouting");
    private java.util.UUID fareOwnerUuid;
    private boolean lowTpsMode = Boolean.getBoolean("rwprobe.lowtps");
    private static final int PORTAL_DEST_X = 1180;
    private static final int PORTAL_DEST_X_END = 1260;
    private static final int PORTAL_DEST_ARRIVAL_X = 1200;
    private static final int PORTAL_DEST_Z = 1200;
    private static final String PORTAL_ID = "__rw_folia_portal";
    private static final String RETURN_PORTAL_ID = "__rw_folia_portal_return";
    private static final int RETURN_TRIGGER_X = 140;
    private static final int RETURN_DEST_X = 60;
    private static final int PORTAL_TRIGGER_X = 40;
    private final java.util.concurrent.atomic.AtomicInteger playerPrepRemaining =
        new java.util.concurrent.atomic.AtomicInteger(0);
    private volatile String largeDepartureThread;
    private volatile String largeArrivalThread;
    private volatile String boardingEventThread;
    private volatile double playerTpsSample = -1.0;
    private volatile String enterStopThread;
    private volatile String exitStopThread;
    private final java.util.concurrent.atomic.AtomicInteger eventEnterStop = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger eventExitStop = new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean eventApiProbeOk = true;
    private volatile String eventApiProbeError;
    private int largeSpawnedCarts;
    private int largeSpawnAttempts;
    private final java.util.concurrent.atomic.AtomicInteger largeChunkRemaining =
        new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.concurrent.atomic.AtomicInteger ticketSetupRemaining =
        new java.util.concurrent.atomic.AtomicInteger(0);
    private static final int OTHER_TICKET_CHUNK_X = 40;
    private static final int OTHER_TICKET_CHUNK_Z = 48;
    private static final int FORCE_CHUNK_X = 60;
    private static final int FORCE_CHUNK_Z = 32;
    private Player probePlayer;
    private boolean playerBoarded;
    private double playerBalanceBefore = Double.NaN;
    private double playerBalanceAfter = Double.NaN;
    private int playerAttempts;
    private int playerEntityId = -1;
    private UUID playerCartUuid;
    private Location playerCartLocation;
    private boolean playerPromptSent;
    private boolean forcePendingBoardings;
    private boolean forceWaiting;
    private boolean forceFinished;
    private int forceDwellRemaining;
    private boolean expectBoardFailure;
    private boolean failurePhaseStarted;
    private int failures;
    private int reloadRound;
    private final int reloadTarget = Integer.getInteger("rwprobe.reloads", 3);
    private int sampledTrains;
    private double sampledMovement;
    private final Map<UUID, Location> firstSample = new HashMap<>();
    private final List<Object> scheduledTasks = new ArrayList<>();

    @Override
    public void onEnable() {
        railway = (Metro) Bukkit.getPluginManager().getPlugin("Railway");
        trainKey = railway == null ? null : new NamespacedKey(railway, "train-id");
        modelKey = railway == null ? null : new NamespacedKey(railway, "visual-model");
        leashKey = railway == null ? null : new NamespacedKey(railway, "leash-dummy");
        controlKey = new NamespacedKey(this, "control-marker");
        getDataFolder().mkdirs();
        try {
            csv = new PrintWriter(new FileWriter(new File(getDataFolder(), "folia-lifecycle.csv")), true);
            row("case", "detail", "result");
        } catch (Exception ex) {
            getLogger().severe("Cannot open CSV: " + ex);
        }
        Bukkit.getPluginManager().registerEvents(new EventCounter(), this);
        Bukkit.getPluginManager().registerEvents(new PlayerGate(), this);
        matrixMode = Boolean.getBoolean("rwprobe.matrix");
        getLogger().info(PREFIX + "waiting for Railway lifecycle");
        if (playerMode) {
            getLogger().info(PREFIX + "player mode: real protocol player, Vault economy, boarding/fare");
            scheduleGlobal(this::playerInitialChecks, 80L);
        } else if (ticketMode) {
            getLogger().info(PREFIX + "ticket mode: chunk-ticket accounting and third-party force-load");
            scheduleGlobal(this::ticketSetup, 80L);
        } else if (modeSwitchMode) {
            getLogger().info(PREFIX + "mode-switch mode: local -> global -> local with reload");
            scheduleGlobal(this::modeSwitchSetup, 80L);
        } else if (reloadOnlyMode) {
            getLogger().info(PREFIX + "reload-only mode: repeated /rw reload with a live service");
            scheduleGlobal(this::reloadOnlySetup, 80L);
        } else if (cycleMode) {
            getLogger().info(PREFIX + "cycle mode: repeated spawn/run/cleanup cycles");
            scheduleGlobal(this::cycleSetup, 80L);
        } else if (largeMode) {
            getLogger().info(PREFIX + "large mode: 32-car service, low tick-rate, event threads");
            scheduleGlobal(this::largeSetup, 80L);
        } else if (matrixMode) {
            getLogger().info(PREFIX + "matrix mode: physics/consist/leash/model scenarios");
            scheduleGlobal(this::matrixSetup, 80L);
        } else if (markerFile().isFile()) {
            getLogger().info(PREFIX + "phase 2: checking restart remnants");
            scheduleGlobal(this::restartRecovery, 120L);
        } else {
            scheduleGlobal(this::initialChecks, 80L);
        }
    }

    /** Records the real protocol player and drives the boarding attempt once a train exists. */
    public final class PlayerGate implements Listener {
        @EventHandler
        public void onPlayerJoin(PlayerJoinEvent event) {
            probePlayer = event.getPlayer();
            probePlayer.setOp(true);
            // Survival zombies can kill the headless test player before boarding; make it safe.
            try {
                probePlayer.setGameMode(org.bukkit.GameMode.CREATIVE);
                probePlayer.setInvulnerable(true);
            } catch (Throwable ignored) {
            }
            getLogger().info(PREFIX + "player joined: " + probePlayer.getName());
            row("player-joined", probePlayer.getName(), "PASS");
        }

        @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
        public void onInteractEntity(org.bukkit.event.player.PlayerInteractEntityEvent event) {
            row("player-interact-event", event.getRightClicked().getType() + " id="
                + event.getRightClicked().getEntityId() + " uuid=" + event.getRightClicked().getUniqueId(), "INFO");
        }

        @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
        public void onVehicleEnter(org.bukkit.event.vehicle.VehicleEnterEvent event) {
            boardingEventThread = Thread.currentThread().getName();
            row("player-vehicle-enter-event",
                event.getVehicle().getType() + " entered=" + event.getEntered().getType()
                    + " thread=" + boardingEventThread, "INFO");
        }
    }

    /** Counts server-side Railway journey events fired while the probe drives matrix cases. */
    public final class EventCounter implements Listener {
        @EventHandler
        public void onDeparture(MetroTrainDepartureEvent event) {
            eventDepartures.incrementAndGet();
            largeDepartureThread = Thread.currentThread().getName();
        }

        @EventHandler
        public void onArrival(MetroTrainArrivalEvent event) {
            eventArrivals.incrementAndGet();
            largeArrivalThread = Thread.currentThread().getName();
        }

        @EventHandler
        public void onEnterStop(org.cubexmc.metro.event.TrainEnterStopEvent event) {
            eventEnterStop.incrementAndGet();
            enterStopThread = Thread.currentThread().getName();
        }

        @EventHandler
        public void onExitStop(org.cubexmc.metro.event.TrainExitStopEvent event) {
            eventExitStop.incrementAndGet();
            exitStopThread = Thread.currentThread().getName();
        }

        @EventHandler
        public void onVehicleMove(org.bukkit.event.vehicle.VehicleMoveEvent event) {
            if (!portalMode) return;
            portalMoveEvents.incrementAndGet();
            if (portalMoveThread == null) portalMoveThread = Thread.currentThread().getName();
        }

        @EventHandler
        public void onModelSpawn(org.bukkit.event.entity.EntitySpawnEvent event) {
            if (!matrixMode) return;
            if (event.getEntity() instanceof org.bukkit.entity.Allay) {
                modelSpawnEvents.incrementAndGet();
                if (modelSpawnThread == null) modelSpawnThread = Thread.currentThread().getName();
            }
        }
    }

    private File markerFile() {
        return new File(getDataFolder(), "dirty-phase1.txt");
    }

    private void initialChecks() {
        try {
            check("railway-enabled", railway != null && railway.isEnabled(), railway == null ? "null" : "enabled");
            boolean commandRegistered = railway != null &&
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rw help");
            check("rw-command", commandRegistered, "dispatch rw help");
            // Physical trains need global dispatch; local mode waits for player demand.
            railway.getConfig().set("service.mode", "global");
            if (realEconomy && !ownerRouting) railway.getConfig().set("economy.account", "bank:railway_fares");
            railway.getConfig().set("settings.debug.enabled", true);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            scheduleRegion(trackBase(world), () -> {
                try {
                    buildTrack(world);
                    check("track-built", true, TRACK_X_START + ".." + TRACK_X_END + " y=" + TRACK_Y);
                } catch (Throwable t) {
                    fail("track-build", t);
                }
                scheduleGlobal(this::startService, 40L);
            });
        } catch (Throwable t) {
            fail("initial-checks", t);
            finish();
        }
    }

    // ------------------------------------------------------------------
    // Matrix mode: three physics modes x consist sizes, plus leash/model cases.
    // ------------------------------------------------------------------

    private void matrixSetup() {
        try {
            railway.getConfig().set("service.mode", "global");
            if (realEconomy && !ownerRouting) railway.getConfig().set("economy.account", "bank:railway_fares");
            railway.getConfig().set("settings.debug.enabled", true);
            railway.getConfig().set("entity-model.enabled", false);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            scheduleRegion(trackBase(world), () -> {
                try {
                    buildTrack(world);
                    check("matrix-track-built", true, TRACK_X_START + ".." + TRACK_X_END + " y=" + TRACK_Y);
                } catch (Throwable t) {
                    fail("matrix-track-build", t);
                }
                scheduleGlobal(this::matrixCreateFixtures, 20L);
            });
        } catch (Throwable t) {
            fail("matrix-setup", t);
            finishMatrix();
        }
    }

    private void matrixCreateFixtures() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, STOP_A_X, TRACK_Y, TRACK_Z);
            Location b = new Location(world, STOP_B_X, TRACK_Y, TRACK_Z);
            railway.getStopManager().createStop(STOP_A, "Folia A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Folia B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Folia Matrix", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            matrixFixturesCreated = true;
            scheduleGlobal(this::matrixNextCase, 20L);
        } catch (Throwable t) {
            fail("matrix-fixtures", t);
            finishMatrix();
        }
    }

    private void matrixNextCase() {
        if (matrixIndex >= MATRIX_CASES.length) {
            finishMatrix();
            return;
        }
        String[] testCase = MATRIX_CASES[matrixIndex];
        matrixCaseMode = testCase[0];
        matrixCaseCars = Integer.parseInt(testCase[1]);
        matrixCaseLabel = matrixCaseMode + "-" + matrixCaseCars;
        try {
            MatrixCaseUi.apply(railway, LINE_ID, matrixCaseMode, matrixCaseCars);
            setEntityModel(matrixCaseMode.endsWith("_MODEL"));
            Line line = railway.getLineManager().getLine(LINE_ID);
            railway.getLineServiceManager().startService(line);
            if (matrixCaseMode.endsWith("_MODEL")) {
                row("matrix-" + matrixCaseLabel + "-model-config",
                    "enabled=" + railway.getConfig().getBoolean("entity-model.enabled", false)
                        + " defaultType=" + railway.getEntityModelController().getDefaultEntityTypeRaw()
                        + " lineType=" + line.getEntityType()
                        + " visual=" + org.cubexmc.metro.model.EntityModelController.usesVisualEntity(line.getEntityType()),
                    "INFO");
            }
            row("matrix-" + matrixCaseLabel + "-started",
                "mode=" + matrixCaseMode + " cars=" + matrixCaseCars, "PASS");
            scheduleGlobal(this::matrixSample1, 60L);
        } catch (Throwable t) {
            fail("matrix-" + matrixCaseLabel + "-start", t);
            matrixIndex++;
            scheduleGlobal(this::matrixNextCase, 10L);
        }
    }

    private void setEntityModel(boolean enabled) {
        if (matrixModelEnabled == enabled) return;
        railway.getConfig().set("entity-model.enabled", enabled);
        railway.saveConfig();
        railway.reloadConfig();
        railway.getConfigFacade().reload();
        railway.getEntityModelController().reload();
        matrixModelEnabled = enabled;
    }

    private void matrixSample1() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            matrixFirstSample.clear();
            matrixFirstSampleIds.clear();
            matrixTaggedCount = 0;
            matrixModelCount = 0;
            matrixLeashCount = 0;
            matrixAllayCount = 0;
            for (Entity entity : nearbyEntities(world)) {
                if (entity.getPersistentDataContainer().getKeys().contains(modelKey)) matrixModelCount++;
                if (entity.getPersistentDataContainer().getKeys().contains(leashKey)) matrixLeashCount++;
                if (entity.getType().name().equals("ALLAY")) matrixAllayCount++;
                if (entity instanceof Minecart && hasTrainTag(entity)) {
                    matrixTaggedCount++;
                    matrixFirstSampleIds.add(entity.getUniqueId());
                    matrixFirstSample.add(entity.getLocation().clone());
                }
            }
            scheduleGlobal(this::matrixSample2, 25L);
        });
    }

    private void matrixSample2() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                double moved = 0.0;
                int stillThere = 0;
                for (Entity entity : nearbyEntities(world)) {
                    if (!(entity instanceof Minecart) || !hasTrainTag(entity)) continue;
                    stillThere++;
                    int index = matrixFirstSampleIds.indexOf(entity.getUniqueId());
                    if (index >= 0) {
                        moved = Math.max(moved, matrixFirstSample.get(index).distance(entity.getLocation()));
                    }
                }
                String label = "matrix-" + matrixCaseLabel;
                check(label + "-spawned", matrixTaggedCount == matrixCaseCars,
                    "tagged carts=" + matrixTaggedCount + " expected=" + matrixCaseCars);
                check(label + "-moved", moved > 1.0, "max displacement=" + round(moved)
                    + " carts=" + stillThere);
                if ("LEASHED".equals(matrixCaseMode)) {
                    check(label + "-leash-dummies", matrixLeashCount > 0,
                        "leash dummy entities=" + matrixLeashCount);
                }
                if (matrixCaseMode.endsWith("_MODEL")) {
                    check(label + "-models", matrixModelCount >= matrixCaseCars,
                        "visual model entities=" + matrixModelCount
                            + " allayEntities=" + matrixAllayCount
                            + " tagged=" + matrixTaggedCount);
                }
                check(label + "-no-thread-errors", countForbidden() == 0, "during run");
            } catch (Throwable t) {
                fail("matrix-" + matrixCaseLabel + "-sample2", t);
            }
            scheduleGlobal(this::matrixStopCase, 5L);
        });
    }

    private void matrixStopCase() {
        try {
            railway.getLineServiceManager().stopService(LINE_ID);
        } catch (Throwable t) {
            fail("matrix-" + matrixCaseLabel + "-stop", t);
        }
        scheduleGlobal(this::matrixCleanup, 50L);
    }

    private void matrixCleanup() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                int tagged = countLargeCarts(world);
                int models = 0;
                int leashes = 0;
                for (Entity entity : nearbyEntities(world)) {
                    if (entity.getPersistentDataContainer().getKeys().contains(modelKey)) models++;
                    if (entity.getPersistentDataContainer().getKeys().contains(leashKey)) leashes++;
                }
                String label = "matrix-" + matrixCaseLabel;
                check(label + "-cleanup-carts", tagged == 0, "tagged carts after stop=" + tagged);
                check(label + "-cleanup-models", models == 0, "visual models after stop=" + models);
                check(label + "-cleanup-leashes", leashes == 0, "leash dummies after stop=" + leashes);
                row(label + "-journey-events",
                    "departures=" + eventDepartures.get() + " arrivals=" + eventArrivals.get()
                        + " (player-only events, informational)", "INFO");
            } catch (Throwable t) {
                fail("matrix-" + matrixCaseLabel + "-cleanup", t);
            }
            matrixIndex++;
            scheduleGlobal(this::matrixNextCase, 10L);
        });
    }

    private void finishMatrix() {
        try {
            row("matrix-journey-events-note",
                "departure/arrival events are fired per passenger; no clients in this isolated run,"
                    + " departures=" + eventDepartures.get() + " arrivals=" + eventArrivals.get(),
                "INFO");
            row("matrix-model-spawn-thread", "allay spawns=" + modelSpawnEvents.get()
                + " thread=" + modelSpawnThread, "INFO");
            check("matrix-model-spawn-events", modelSpawnEvents.get() > 0,
                "third-party EntitySpawnEvent for model entities=" + modelSpawnEvents.get());
            check("matrix-model-spawn-thread-ok", modelSpawnThread != null
                    && !modelSpawnThread.equals("Server thread"),
                "third-party model spawn listener thread=" + modelSpawnThread);
            check("matrix-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            if (matrixFixturesCreated) {
                railway.getLineServiceManager().stopService(LINE_ID);
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
            }
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-matrix", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "matrix complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    /** Applies one matrix case through the public line API. */
    private static final class MatrixCaseUi {
        static void apply(Metro railway, String lineId, String mode, int cars) {
            String rawMode = mode.endsWith("_MODEL") ? mode.substring(0, mode.length() - "_MODEL".length()) : mode;
            railway.getLineManager().setLineControlMode(lineId, TrainControlMode.valueOf(rawMode));
            railway.getLineManager().setLineTrainCars(lineId, cars);
            railway.getLineManager().setLineServiceEnabled(lineId, true);
            railway.getLineManager().setLineHeadwaySeconds(lineId, 3600);
            railway.getLineManager().setLineDwellTicks(lineId, 10);
            railway.getLineManager().setLineMaxSpeed(lineId, 0.4);
            if (mode.endsWith("_MODEL")) {
                // Make the visual entity type explicit so usesVisualEntity() engages the model
                // path even when the line's default entity type is plain MINECART.
                railway.getLineManager().setLineEntityType(lineId, "ALLAY");
            } else {
                railway.getLineManager().setLineEntityType(lineId, null);
            }
        }
    }

    // ------------------------------------------------------------------
    // Player mode: real protocol player boards a real service train on Folia.
    // ------------------------------------------------------------------

    private void playerInitialChecks() {
        try {
            check("railway-enabled", railway != null && railway.isEnabled(), railway == null ? "null" : "enabled");
            railway.getConfig().set("service.mode", localMode ? "local" : "global");
            if (localMode) {
                railway.getConfig().set("service.local.activation-radius", 16.0);
                railway.getConfig().set("service.local.virtualization-enabled", true);
            }
            if ((realEconomy && !ownerRouting) || bankMode) {
                railway.getConfig().set("economy.account", "bank:railway_fares");
            }
            railway.getConfig().set("settings.debug.enabled", true);
            railway.getConfig().set("entity-model.enabled", false);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            playerPrepRemaining.set(portalMode ? 2 : 1);
            scheduleRegion(trackBase(world), () -> {
                try {
                    if (portalLarge) {
                        buildLargePortalSource(world);
                    } else {
                        buildTrack(world);
                        int zChunk = TRACK_Z >> 4;
                        for (int chunkX = TRACK_X_START >> 4; chunkX <= TRACK_X_END >> 4; chunkX++) {
                            world.getChunkAt(chunkX, zChunk).load();
                            world.addPluginChunkTicket(chunkX, zChunk, this);
                        }
                        if (portalMode) {
                            world.getBlockAt(PORTAL_TRIGGER_X, TRACK_Y - 1, TRACK_Z)
                                .setType(Material.CRYING_OBSIDIAN, false);
                        }
                    }
                    check("player-track-built", true,
                        (portalLarge ? "0..120 (32-car source)" : TRACK_X_START + ".." + TRACK_X_END)
                            + " y=" + TRACK_Y);
                } catch (Throwable t) {
                    fail("player-track-build", t);
                } finally {
                    playerPrepDone();
                }
            });
            if (portalMode) {
                if (crossWorldMode) {
                    World nether = Bukkit.getWorlds().get(1);
                    scheduleRegion(new Location(nether, CW_DEST_X, TRACK_Y, CW_DEST_Z), () -> {
                        try {
                            buildCrossWorldDestination(nether);
                        } catch (Throwable t) {
                            fail("player-portal-destination-build", t);
                        } finally {
                            playerPrepDone();
                        }
                    });
                } else {
                    scheduleRegion(new Location(world, PORTAL_DEST_ARRIVAL_X + 30, TRACK_Y, PORTAL_DEST_Z), () -> {
                        try {
                            buildPortalDestination(world, portalLarge ? PORTAL_LARGE_DEST_X : PORTAL_DEST_X);
                        } catch (Throwable t) {
                            fail("player-portal-destination-build", t);
                        } finally {
                            playerPrepDone();
                        }
                    });
                }
            }
        } catch (Throwable t) {
            fail("player-initial-checks", t);
            finishPlayerMode();
        }
    }

    /** Starts the real service only after the protocol player has joined, so the train's initial
     * dwell is spent waiting for the actual boarding instead of racing the player. */
    private void playerWaitForPlayer() {
        if (probePlayer == null || !probePlayer.isOnline()) {
            if (++playerAttempts > 600) {
                fail("player-join-timeout", new IllegalStateException("no protocol player connected"));
                finishPlayerMode();
            } else {
                scheduleGlobal(this::playerWaitForPlayer, 20L);
            }
            return;
        }
        playerAttempts = 0;
        if (realEconomy) {
            Economy economy = economyProvider();
            if (economy == null) {
                fail("player-cmi-economy", new IllegalStateException("Vault economy provider missing"));
            } else if (!ownerRouting) {
                boolean bankSupport = economy.hasBankSupport();
                boolean created = false;
                try {
                    created = economy.createBank("railway_fares", probePlayer).transactionSuccess();
                } catch (Throwable t) {
                    row("player-cmi-bank", "createBank failed: " + t, "INFO");
                }
                row("player-cmi-bank", "support=" + bankSupport + " created=" + created
                    + " balance=" + bankBalance("railway_fares"), "INFO");
                check("player-cmi-bank-support", bankSupport, "hasBankSupport=" + bankSupport);
            } else {
                row("player-cmi-owner-mode", "owner-routing mode: fares are paid to the line owner",
                    "INFO");
            }
            boolean reloaded = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rw reload");
            row("player-economy-reload", "rw reload accepted=" + reloaded
                + " (re-resolve CMI Vault economy)", "INFO");
            scheduleGlobal(this::playerCreateFixture, 240L);
            return;
        }
        if (bankMode) {
            Economy economy = economyProvider();
            if (economy == null) {
                fail("player-bank-economy", new IllegalStateException("Vault economy provider missing"));
            } else {
                boolean created = false;
                try {
                    created = economy.createBank("railway_fares", probePlayer).transactionSuccess();
                } catch (Throwable t) {
                    row("player-bank-setup", "createBank failed: " + t, "INFO");
                }
                row("player-bank-setup", "support=" + economy.hasBankSupport() + " created="
                    + created + " balance=" + bankBalance("railway_fares"), "INFO");
                boolean reloaded = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rw reload");
                row("player-bank-reload", "rw reload accepted=" + reloaded
                    + " (re-resolve Vault bank account)", "INFO");
                scheduleGlobal(this::playerCreateFixture, 240L);
                return;
            }
        }
        row("player-waiting-for-train", "player present; starting service fixture", "PASS");
        playerCreateFixture();
    }

    private Economy economyProvider() {
        try {
            var registration = Bukkit.getServicesManager().getRegistration(Economy.class);
            return registration == null ? null : registration.getProvider();
        } catch (Throwable t) {
            return null;
        }
    }

    private double bankBalance(String bank) {
        try {
            Economy economy = economyProvider();
            if (economy == null) return Double.NaN;
            return economy.bankBalance(bank).balance;
        } catch (Throwable t) {
            return Double.NaN;
        }
    }

    private void playerPrepDone() {
        if (playerPrepRemaining.decrementAndGet() == 0) {
            scheduleGlobal(this::playerWaitForPlayer, 20L);
        }
    }

    /** F9 destination: a separate rail band ~1200 blocks away (other region band). */
    private void buildPortalDestination(World world, int startX) {
        for (int x = startX; x <= PORTAL_DEST_X_END; x++) {
            Block block = world.getBlockAt(x, TRACK_Y, PORTAL_DEST_Z);
            block.setType(Material.RAIL, false);
            BlockData data = block.getBlockData();
            if (data instanceof Rail) {
                ((Rail) data).setShape(Rail.Shape.EAST_WEST);
                block.setBlockData(data, false);
            }
            world.getBlockAt(x, TRACK_Y + 1, PORTAL_DEST_Z).setType(Material.AIR, false);
            world.getBlockAt(x, TRACK_Y + 2, PORTAL_DEST_Z).setType(Material.AIR, false);
        }
        int zChunk = PORTAL_DEST_Z >> 4;
        for (int chunkX = startX >> 4; chunkX <= PORTAL_DEST_X_END >> 4; chunkX++) {
            world.getChunkAt(chunkX, zChunk).load();
            world.addPluginChunkTicket(chunkX, zChunk, this);
        }
        check("player-portal-destination", true,
            startX + ".." + PORTAL_DEST_X_END + " z=" + PORTAL_DEST_Z + " chunks preloaded");
    }

    /** Cross-world portal destination: rail 60..160 in the nether at the same y band. */
    private void buildCrossWorldDestination(World nether) {
        for (int x = CW_DEST_START; x <= CW_DEST_END; x++) {
            Block block = nether.getBlockAt(x, TRACK_Y, CW_DEST_Z);
            block.setType(Material.RAIL, false);
            BlockData data = block.getBlockData();
            if (data instanceof Rail) {
                ((Rail) data).setShape(Rail.Shape.EAST_WEST);
                block.setBlockData(data, false);
            }
            nether.getBlockAt(x, TRACK_Y + 1, CW_DEST_Z).setType(Material.AIR, false);
            nether.getBlockAt(x, TRACK_Y + 2, CW_DEST_Z).setType(Material.AIR, false);
        }
        int zChunk = CW_DEST_Z >> 4;
        for (int chunkX = CW_DEST_START >> 4; chunkX <= CW_DEST_END >> 4; chunkX++) {
            nether.getChunkAt(chunkX, zChunk).load();
            nether.addPluginChunkTicket(chunkX, zChunk, this);
        }
        // Return trigger block under the destination rail: the train crosses it and takes the
        // second (return) portal back to the overworld source rail.
        nether.getBlockAt(RETURN_TRIGGER_X, TRACK_Y - 1, CW_DEST_Z)
            .setType(Material.CRYING_OBSIDIAN, false);
        check("player-portal-destination", true,
            "nether " + CW_DEST_START + ".." + CW_DEST_END + " z=" + CW_DEST_Z
                + " chunks preloaded, return trigger at x=" + RETURN_TRIGGER_X);
    }

    /** 32-car portal source: one-region rail 0..120, stop A at 100, B at 120, trigger at 110. */
    private void buildLargePortalSource(World world) {
        for (int x = 0; x <= 120; x++) {
            Block block = world.getBlockAt(x, TRACK_Y, TRACK_Z);
            block.setType(Material.RAIL, false);
            BlockData data = block.getBlockData();
            if (data instanceof Rail) {
                ((Rail) data).setShape(Rail.Shape.EAST_WEST);
                block.setBlockData(data, false);
            }
            world.getBlockAt(x, TRACK_Y + 1, TRACK_Z).setType(Material.AIR, false);
            world.getBlockAt(x, TRACK_Y + 2, TRACK_Z).setType(Material.AIR, false);
        }
        int zChunk = TRACK_Z >> 4;
        for (int chunkX = 0; chunkX <= 120 >> 4; chunkX++) {
            world.getChunkAt(chunkX, zChunk).load();
            world.addPluginChunkTicket(chunkX, zChunk, this);
        }
        world.getBlockAt(PORTAL_LARGE_TRIGGER_X, TRACK_Y - 1, TRACK_Z)
            .setType(Material.CRYING_OBSIDIAN, false);
    }

    private void playerCreateFixture() {
        try {
            World world = Bukkit.getWorlds().get(0);
            // Stop points must lie on the rail centre line (the kinematic controller positions
            // the cart at block centres); block-corner points leave a 0.5-block lateral offset
            // that is larger than ArrivalHeuristics' 0.25-block radius.
            Location a = new Location(world,
                (portalLarge ? LARGE_STOP_A_X : STOP_A_X) + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location b = new Location(world,
                (portalLarge ? LARGE_STOP_B_X : PLAYER_STOP_B_X) + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location c = new Location(world, PLAYER_STOP_C_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            railway.getStopManager().createStop(STOP_A, "Folia A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Folia B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_C, "Folia C",
                c.clone().add(-1.0, 0.0, -2.0), c.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getStopManager().setStopPoint(STOP_C, c, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Folia Player", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            if (!portalLarge) {
                railway.getLineManager().addStopToLine(LINE_ID, STOP_C, 2);
            }
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, localMode ? 30 : 3600);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 400);
            railway.getLineManager().setLineTrainCars(LINE_ID, probeCars);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            railway.getLineManager().setLineControlMode(LINE_ID, TrainControlMode.KINEMATIC);
            Line line = railway.getLineManager().getLine(LINE_ID);
            org.cubexmc.metro.model.PriceRule rule =
                new org.cubexmc.metro.model.PriceRule(
                    org.cubexmc.metro.model.PriceRule.PricingMode.INTERVAL, 5.0);
            rule.setPerIntervalRate(2.0);
            line.setPriceRule(rule);
            java.util.List<org.cubexmc.metro.model.RoutePoint> route = new ArrayList<>();
            for (int x = (portalLarge ? LARGE_STOP_A_X : STOP_A_X);
                 x <= (portalLarge ? LARGE_STOP_B_X : PLAYER_STOP_C_X); x++) {
                route.add(org.cubexmc.metro.model.RoutePoint.fromLocation(
                    new Location(world, x + 0.5, TRACK_Y + 0.0625, TRACK_Z + 0.5)));
            }
            line.setRoutePoints(route);
            if (realEconomy && ownerRouting) {
                fareOwnerUuid = java.util.UUID.randomUUID();
                line.setOwner(fareOwnerUuid);
                row("player-cmi-fare-owner", "line owner uuid=" + fareOwnerUuid, "INFO");
            }
            if (portalMode) {
                int triggerX = portalLarge ? PORTAL_LARGE_TRIGGER_X : PORTAL_TRIGGER_X;
                railway.getPortalManager().createPortal(PORTAL_ID,
                    new Location(world, triggerX, TRACK_Y, TRACK_Z), null);
                Location portalDestination;
                if (crossWorldMode) {
                    World nether = Bukkit.getWorlds().get(1);
                    portalDestination = new Location(nether, CW_DEST_X + 0.5, TRACK_Y,
                        CW_DEST_Z + 0.5, -90.0f, 0.0f);
                } else {
                    portalDestination = new Location(world, PORTAL_DEST_ARRIVAL_X + 0.5, TRACK_Y,
                        PORTAL_DEST_Z + 0.5, -90.0f, 0.0f);
                }
                railway.getPortalManager().setDestination(PORTAL_ID, portalDestination);
                railway.getLineManager().addPortalToLine(LINE_ID, PORTAL_ID);
                row("player-portal-created", "portal=" + PORTAL_ID + " entrance=" + triggerX
                    + "," + TRACK_Y + "," + TRACK_Z + " dest=" + portalDestination.getX() + ","
                    + portalDestination.getY() + "," + portalDestination.getZ()
                    + " world=" + portalDestination.getWorld().getName(), "PASS");
                if (crossWorldMode) {
                    World nether = Bukkit.getWorlds().get(1);
                    railway.getPortalManager().createPortal(RETURN_PORTAL_ID,
                        new Location(nether, RETURN_TRIGGER_X, TRACK_Y, CW_DEST_Z), null);
                    Location returnDestination = new Location(world, RETURN_DEST_X + 0.5, TRACK_Y,
                        TRACK_Z + 0.5, -90.0f, 0.0f);
                    railway.getPortalManager().setDestination(RETURN_PORTAL_ID, returnDestination);
                    railway.getLineManager().addPortalToLine(LINE_ID, RETURN_PORTAL_ID);
                    row("player-return-portal-created", "portal=" + RETURN_PORTAL_ID
                        + " entrance=" + RETURN_TRIGGER_X + "," + TRACK_Y + "," + CW_DEST_Z
                        + " dest=" + returnDestination.getX() + "," + returnDestination.getY()
                        + "," + returnDestination.getZ() + " world="
                        + returnDestination.getWorld().getName(), "PASS");
                }
            }
            if (realEconomy) {
                boolean granted = Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    "cmi money give " + probePlayer.getName() + " 100");
                row("player-cmi-grant", "cmi money give accepted=" + granted, "INFO");
            }
            row("player-line-stops", "stops=" + line.getOrderedStopIds().size()
                + " routePoints=" + line.getRoutePoints().size(), "INFO");
            railway.getLineServiceManager().startService(line);
            probeService = railway.getLineServiceManager().getService(LINE_ID);
            check("player-fixture", probeService != null,
                "3 stops + recording route, interval rule base=5.0 perStop=2.0, dwell=600");
            if (f7Mode) {
                row("player-f7-mode", "fallback /rw board; normal click intentionally skipped", "INFO");
                scheduleGlobal(this::playerF7Setup, 40L);
            } else if (localMode) {
                row("player-local-mode", "service.mode=local; waiting for demand-driven materialization", "INFO");
                scheduleGlobal(this::playerLocalDemand, 20L);
            } else {
                scheduleGlobal(this::playerAttemptBoard, 40L);
            }
        } catch (Throwable t) {
            fail("player-fixture", t);
            finishPlayerMode();
        }
    }

    /**
     * F7: the cross-region click is intentionally not performed (Folia may drop it). The
     * deterministic fallback /rw board is executed instead and must board + charge exactly once.
     */
    private void playerF7Setup() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            Location target = new Location(world, STOP_A_X + 2.5, TRACK_Y + 1.0, TRACK_Z + 0.5);
            probePlayer.teleportAsync(target).thenAccept(ok ->
                scheduleGlobal(this::playerF7Command, 40L));
        });
    }

    private void playerF7Command() {
        scheduleRegion(probePlayer.getLocation(), () -> {
            boolean accepted = probePlayer.performCommand("rw board");
            row("player-f7-command", "dispatched /rw board accepted=" + accepted, "PASS");
            check("player-f7-command", accepted, "fallback command dispatch");
            scheduleGlobal(this::playerF7Verify, 80L);
        });
    }

    private void playerF7Verify() {
        scheduleRegion(probePlayer.getLocation(), () -> {
            boolean riding = probePlayer.getVehicle() instanceof Minecart;
            double balance = vaultBalance(probePlayer);
            row("player-f7-fallback-boarded", "riding=" + riding + " balance=" + balance, "INFO");
            check("player-f7-fallback-boarded", riding,
                "fallback /rw board must deterministically board the waiting train");
            check("player-f7-fallback-fare", Math.abs(balance - 95.0) < 1.0e-6,
                "balance=" + balance + " expected=95.0 (base fare 5.0, once)");
            try {
                railway.getLineServiceManager().stopService(LINE_ID);
            } catch (Throwable t) {
                fail("player-f7-stop", t);
            }
            scheduleGlobal(this::playerF7NoTrain, 80L);
        });
    }

    /** Second fallback call with no train: it must fail explicitly (client gets a message). */
    private void playerF7NoTrain() {
        scheduleRegion(probePlayer.getLocation(), () -> {
            boolean accepted = probePlayer.performCommand("rw board");
            boolean riding = probePlayer.getVehicle() instanceof Minecart;
            row("player-f7-no-train-command", "accepted=" + accepted + " riding=" + riding, "INFO");
            check("player-f7-no-train-explicit", accepted && !riding,
                "fallback with no train must fail explicitly instead of doing nothing");
            scheduleGlobal(this::finishPlayerMode, 20L);
        });
    }

    /** F4: place the real player near stop A and let local dispatch materialize a virtual train. */
    private void playerLocalDemand() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            row("player-local-before-demand", "tagged carts=" + tagged, "INFO");
            check("player-local-no-initial-carts", tagged == 0,
                "tagged carts before demand=" + tagged);
            try {
                java.lang.reflect.Field strategyField =
                    probeService.getClass().getDeclaredField("dispatchStrategy");
                strategyField.setAccessible(true);
                Object strategy = strategyField.get(probeService);
                row("player-local-strategy", "strategy="
                    + (strategy == null ? "null" : strategy.getClass().getName()), "INFO");
                if (strategy != null && strategy.getClass().getSimpleName().contains("Local")) {
                    java.lang.reflect.Field poolField = strategy.getClass().getDeclaredField("pool");
                    poolField.setAccessible(true);
                    Object pool = poolField.get(strategy);
                    row("player-local-virtual-pool", "pool="
                        + (pool == null ? "null" : pool.getClass().getSimpleName()), "INFO");
                }
            } catch (Throwable t) {
                row("player-local-strategy", "reflect failed: " + t, "INFO");
            }
            Location target = new Location(world, STOP_A_X + 2.5, TRACK_Y + 1.0, TRACK_Z + 0.5);
            probePlayer.teleportAsync(target).thenAccept(ok -> {
                row("player-local-demand-placed",
                    "teleported near stop A; waiting for demand-driven materialization", "PASS");
                scheduleRegion(target, () -> {
                    refreshPlayerPositionCache();
                    scheduleGlobal(this::playerLocalDiagnostics, 20L);
                });
            });
        });
    }

    /**
     * The headless protocol client does not emit movement packets, so the production
     * PlayerPositionListener snapshot can still hold the pre-teleport position. Refresh it
     * exactly as the listener does, from the player's own region thread.
     */
    private void refreshPlayerPositionCache() {
        try {
            java.lang.reflect.Field cacheField = null;
            Class<?> type = railway.getClass();
            while (type != null && cacheField == null) {
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    if (field.getType().getSimpleName().contains("PlayerPositionCache")) {
                        cacheField = field;
                        break;
                    }
                }
                type = type.getSuperclass();
            }
            if (cacheField != null) cacheField.setAccessible(true);
            Object cache = cacheField.get(railway);
            java.lang.reflect.Method update = cache.getClass().getMethod(
                "update", org.bukkit.entity.Player.class);
            update.setAccessible(true);
            update.invoke(cache, probePlayer);
            row("player-local-cache-refresh", "position snapshot refreshed on player region", "PASS");
        } catch (Throwable t) {
            row("player-local-cache-refresh", "refresh failed: " + t, "INFO");
        }
    }

    /** Samples the player-position cache and virtual pool while local demand is active. */
    private void playerLocalDiagnostics() {
        try {
            int tracked = -1;
            Throwable cacheError = null;
            try {
                java.lang.reflect.Field cacheField = null;
                Class<?> type = railway.getClass();
                while (type != null && cacheField == null) {
                    for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                        if (field.getType().getSimpleName().contains("PlayerPositionCache")) {
                            cacheField = field;
                        }
                    }
                    type = type.getSuperclass();
                }
                if (cacheField != null) {
                    cacheField.setAccessible(true);
                    Object cache = cacheField.get(railway);
                    tracked = (int) cache.getClass().getMethod("trackedPlayers").invoke(cache);
                }
            } catch (Throwable failed) {
                cacheError = failed;
            }
            row("player-local-position-cache", "tracked players=" + tracked
                + (cacheError == null ? "" : " error=" + cacheError), "INFO");
            try {
                Object stop = railway.getStopManager().getStop(STOP_A);
                java.lang.reflect.Method near = railway.getClass().getMethod(
                    "isPlayerWithinStopRadius", org.cubexmc.metro.model.Stop.class, double.class);
                boolean nearA = (boolean) near.invoke(railway, stop, 16.0 * 16.0);
                row("player-local-near-stop", "nearStopA=" + nearA, "INFO");
            } catch (Throwable failed) {
                row("player-local-near-stop", "check failed: " + failed, "INFO");
            }
            java.lang.reflect.Field strategyField =
                probeService.getClass().getDeclaredField("dispatchStrategy");
            strategyField.setAccessible(true);
            Object strategy = strategyField.get(probeService);
            if (strategy != null) {
                java.lang.reflect.Field poolField = strategy.getClass().getDeclaredField("pool");
                poolField.setAccessible(true);
                Object pool = poolField.get(strategy);
                if (pool != null) {
                    Object trains = pool.getClass().getMethod("getVirtualTrains").invoke(pool);
                    if (trains instanceof java.util.Collection<?> collection) {
                        java.util.List<String> states = new java.util.ArrayList<>();
                        for (Object train : collection) {
                            Object state = train.getClass().getMethod("getState").invoke(train);
                            Object index = train.getClass().getMethod("getCurrentStopIndex").invoke(train);
                            states.add(index + ":" + state);
                        }
                        row("player-local-virtual-trains", "count=" + collection.size()
                            + " states=" + states, "INFO");
                    }
                }
            }
        } catch (Throwable t) {
            row("player-local-diagnostics", "failed: " + t, "INFO");
        }
        scheduleGlobal(this::playerAttemptBoard, 40L);
    }

    private void playerAttemptBoard() {
        if (probePlayer == null || !probePlayer.isOnline()) {
            if (++playerAttempts > 1200) {
                fail("player-join-timeout", new IllegalStateException("no protocol player connected"));
                finishPlayerMode();
            } else {
                scheduleGlobal(this::playerAttemptBoard, 20L);
            }
            return;
        }
        if (playerBoarded || playerPromptSent) return;
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            Entity lead = null;
            for (Entity entity : nearbyEntities(world)) {
                if (entity instanceof Minecart && hasTrainTag(entity)) {
                    lead = entity;
                    break;
                }
            }
            if (lead == null) {
                if (++playerAttempts > (localMode ? 300 : 1200)) {
                    fail("player-train-timeout", new IllegalStateException("no tagged cart appeared"));
                    finishPlayerMode();
                } else {
                    scheduleGlobal(this::playerAttemptBoard, 20L);
                }
                return;
            }
            playerEntityId = lead.getEntityId();
            playerCartUuid = lead.getUniqueId();
            playerCartLocation = lead.getLocation().clone();
            playerBalanceBefore = vaultBalance(probePlayer);
            if (localMode) {
                int taggedNow = countTaggedCarts(world);
                int activeNow = probeService == null ? -1 : probeService.getActiveTrains().size();
                row("player-local-materialized", "tagged carts=" + taggedNow + " active=" + activeNow, "INFO");
                if (!expectBoardFailure) {
                    check("player-local-materialized", taggedNow >= 2 && activeNow >= 1,
                        "tagged carts=" + taggedNow + " active=" + activeNow);
                }
            }
            Location destination = playerCartLocation.clone().add(2.0, 0.0, 0.0);
            probePlayer.teleportAsync(destination).thenAccept(success ->
                scheduleGlobal(this::playerSendPrompt, 15L));
        });
    }

    private void playerSendPrompt() {
        if (probePlayer == null || !probePlayer.isOnline() || playerCartLocation == null) {
            fail("player-send-prompt", new IllegalStateException("player/cart missing"));
            finishPlayerMode();
            return;
        }
        Location cart = playerCartLocation.clone();
        playerPromptSent = true;
        scheduleRegion(probePlayer.getLocation(), () -> {
            probePlayer.sendMessage(
                "RWCART " + playerEntityId + " " + cart.getX() + " " + cart.getY() + " " + cart.getZ());
            row("player-interact-prompt", "sent RWCART " + playerEntityId + " at " + cart.getBlockX()
                + "," + cart.getBlockY() + "," + cart.getBlockZ(), "PASS");
            // The protocol client's raw use_entity packet did not produce a server-side
            // PlayerInteractEntityEvent on this Folia build, so fall back to a real
            // cart.addPassenger call on the owning region; Railway's authoritative
            // VehicleEnterEvent/fare pipeline is still exercised end to end.
            scheduleGlobal(this::playerHarnessMount, 100L);
        });
    }

    private void playerHarnessMount() {
        if (probePlayer == null || !probePlayer.isOnline() || playerCartUuid == null) {
            fail("player-harness-mount", new IllegalStateException("player/cart missing"));
            finishPlayerMode();
            return;
        }
        Location location = playerCartLocation == null
            ? trackBase(Bukkit.getWorlds().get(0))
            : playerCartLocation.clone();
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(location, () -> {
            try {
                if (probePlayer.getVehicle() != null) {
                    row("player-harness-mount", "already riding before harness mount", "INFO");
                } else {
                    Entity entity = world.getEntity(playerCartUuid);
                    if (entity instanceof Minecart cart) {
                        boolean added = cart.addPassenger(probePlayer);
                        row("player-harness-mount",
                            "cart.addPassenger -> " + added + " on the cart's owning region", "INFO");
                    } else {
                        row("player-harness-mount", "cart not found", "INFO");
                    }
                }
            } catch (Throwable t) {
                fail("player-harness-mount", t);
            }
            scheduleGlobal(this::playerCheckBoarded, 200L);
        });
    }

    private void playerCheckBoarded() {
        if (probePlayer == null || !probePlayer.isOnline()) {
            fail("player-check-boarded", new IllegalStateException("player offline"));
            finishPlayerMode();
            return;
        }
        playerBalanceAfter = vaultBalance(probePlayer);
        scheduleRegion(probePlayer.getLocation(), () -> {
            try {
                Entity vehicle = probePlayer.getVehicle();
                playerBoarded = vehicle instanceof Minecart;
                try {
                    double[] tpsNow = Bukkit.getTPS();
                    playerTpsSample = tpsNow.length > 0 ? tpsNow[0] : -1.0;
                } catch (Throwable ignored) {
                    // Folia only exposes TPS on a region thread; this task is region-owned.
                }
                if (expectBoardFailure) {
                    check("player-decline-blocked", !playerBoarded, "vehicle=" + String.valueOf(vehicle));
                    check("player-decline-no-charge", Math.abs(playerBalanceAfter - 100.0) < 1.0e-6,
                        "balance=" + playerBalanceAfter + " expected=100.0 (declined withdrawal)");
                } else {
                    double delta = playerBalanceBefore - playerBalanceAfter;
                    check("player-boarded", playerBoarded, "vehicle=" + String.valueOf(vehicle));
                    check("player-fare-charged", playerBoarded && delta > 0.0,
                        "before=" + playerBalanceBefore + " after=" + playerBalanceAfter
                            + " delta=" + delta + " (expected ticket 5.0)");
                }
            } catch (Throwable t) {
                fail("player-check-boarded", t);
            }
            if (playerBoarded && !expectBoardFailure) {
                if (realEconomy && !bankMode) {
                    scheduleGlobal(this::playerStopService, 20L);
                } else if (portalMode) {
                    scheduleGlobal(this::playerPortalWait, 40L);
                } else {
                    scheduleGlobal(this::playerStartIntervalPhase, 20L);
                }
            } else {
                scheduleGlobal(this::playerStopService, 20L);
            }
        });
    }

    /** F9: the train triggers the portal naturally over the source trigger block; poll the player. */
    private void playerPortalWait() {
        if (probePlayer == null || !probePlayer.isOnline()) {
            fail("player-portal-wait", new IllegalStateException("player offline"));
            finishPlayerMode();
            return;
        }
        if (++playerAttempts > 200) {
            fail("player-portal-wait", new IllegalStateException(
                "player did not reach the portal destination"));
            finishPlayerMode();
            return;
        }
        scheduleRegion(probePlayer.getLocation(), () -> {
            boolean arrived = false;
            try {
                Entity vehicle = probePlayer.getVehicle();
                World destWorld = crossWorldMode ? Bukkit.getWorlds().get(1) : Bukkit.getWorlds().get(0);
                Location destination = crossWorldMode
                    ? new Location(destWorld, CW_DEST_X + 0.5, TRACK_Y, CW_DEST_Z + 0.5)
                    : new Location(destWorld, PORTAL_DEST_ARRIVAL_X + 0.5, TRACK_Y,
                        PORTAL_DEST_Z + 0.5);
                arrived = vehicle instanceof Minecart
                    && vehicle.getWorld() == destWorld
                    && (crossWorldMode
                        ? Math.abs(vehicle.getLocation().getZ() - (CW_DEST_Z + 0.5)) < 8.0
                            && vehicle.getLocation().getX() > CW_DEST_START - 8.0
                            && vehicle.getLocation().getX() < CW_DEST_END + 8.0
                        : vehicle.getLocation().distanceSquared(destination) < 100.0);
                if (arrived) {
                    double distance = vehicle.getLocation().distanceSquared(destination);
                    double balance = vaultBalance(probePlayer);
                    row("player-portal-state", "riding=true world=" + destWorld.getName()
                        + " distSq=" + distance + " balance=" + balance, "INFO");
                    check("player-portal-riding", true, "vehicle=" + vehicle);
                    check("player-portal-arrived", true, "world=" + destWorld.getName()
                        + " distSq=" + distance);
                    check("player-portal-cross-world", !crossWorldMode
                            || vehicle.getWorld() == Bukkit.getWorlds().get(1)
                            || vehicle.getWorld().getName().toLowerCase().contains("nether"),
                        "world=" + vehicle.getWorld().getName());
                    check("player-portal-no-extra-charge", Math.abs(balance - 95.0) < 1.0e-6,
                        "balance=" + balance);
                    row("player-portal-move-thread", "moves=" + portalMoveEvents.get()
                        + " thread=" + portalMoveThread, "INFO");
                    check("player-portal-move-events", portalMoveEvents.get() > 0,
                        "third-party VehicleMove events during portal run=" + portalMoveEvents.get());
                    check("player-portal-move-thread-ok", portalMoveThread != null
                            && !portalMoveThread.equals("Server thread"),
                        "third-party VehicleMove listener thread=" + portalMoveThread);
                }
            } catch (Throwable t) {
                fail("player-portal-wait", t);
            }
            if (arrived) {
                if (crossWorldMode && !oneWayMode) {
                    playerAttempts = 0;
                    scheduleGlobal(this::playerReturnWait, 40L);
                } else {
                    scheduleGlobal(this::playerStopService, 20L);
                }
            } else {
                scheduleGlobal(this::playerPortalWait, 20L);
            }
        });
    }

    /** Cross-world round trip: the train crosses the return portal and comes back to the overworld. */
    private void playerReturnWait() {
        if (probePlayer == null || !probePlayer.isOnline()) {
            fail("player-return-wait", new IllegalStateException("player offline"));
            finishPlayerMode();
            return;
        }
        if (++playerAttempts > 300) {
            fail("player-return-wait", new IllegalStateException("player did not return to the overworld"));
            finishPlayerMode();
            return;
        }
        scheduleEntity(probePlayer, () -> {
            boolean arrived = false;
            try {
                Entity vehicle = probePlayer.getVehicle();
                World overworld = Bukkit.getWorlds().get(0);
                Location destination = new Location(overworld, RETURN_DEST_X + 0.5, TRACK_Y,
                    TRACK_Z + 0.5);
                if (!returnObserved && probePlayer.getWorld() == overworld) {
                    returnObserved = true;
                    row("player-portal-return-observe", "world=" + overworld.getName()
                        + " vehicle=" + String.valueOf(vehicle) + " location="
                        + probePlayer.getLocation(), "INFO");
                }
                arrived = vehicle instanceof Minecart
                    && vehicle.getWorld() == overworld
                    && vehicle.getLocation().distanceSquared(destination) < 100.0;
                if (arrived) {
                    double distance = vehicle.getLocation().distanceSquared(destination);
                    double balance = vaultBalance(probePlayer);
                    row("player-portal-return-state", "riding=true world=" + overworld.getName()
                        + " distSq=" + distance + " balance=" + balance, "INFO");
                    check("player-portal-returned", true,
                        "world=" + overworld.getName() + " distSq=" + distance);
                    check("player-portal-return-no-extra-charge",
                        balance >= 91.0 - 1.0e-6 && balance <= 95.0 + 1.0e-6,
                        "balance=" + balance + " (expected 91..95; intervals may accrue, base charged once)");
                }
            } catch (Throwable t) {
                fail("player-return-wait", t);
            }
            if (arrived) {
                scheduleGlobal(this::playerStopService, 20L);
            } else {
                scheduleGlobal(this::playerReturnWait, 20L);
            }
        });
    }

    private void playerStartIntervalPhase() {
        row("player-interval-start", "natural departure (dwell 400); expected base 5 + 2 per interval", "INFO");
        scheduleGlobal(this::playerIntervalCheck, 420L);
    }

    private void playerIntervalCheck() {
        double balance = vaultBalance(probePlayer);
        row("player-after-first-interval", "balance=" + balance + " expected=93.0 (5 base + 2 interval)", "INFO");
        check("player-first-interval-charged", Math.abs(balance - 93.0) < 1.0e-6,
            "balance=" + balance + " expected=93.0");
        row("player-departure-event-thread", "departures=" + eventDepartures.get()
            + " thread=" + largeDepartureThread, "INFO");
        check("player-departure-event-received", eventDepartures.get() > 0,
            "departure events=" + eventDepartures.get());
        check("player-event-on-folia-thread", largeDepartureThread != null
            && !largeDepartureThread.equals("Server thread"), "thread=" + largeDepartureThread);
        // Frozen-fare check: inflate the live line rule mid-ride. JourneyFare copied the rule
        // at boarding, so the remaining arrival must still charge 2, not 100.
        try {
            Line liveLine = railway.getLineManager().getLine(LINE_ID);
            org.cubexmc.metro.model.PriceRule inflated =
                new org.cubexmc.metro.model.PriceRule(
                    org.cubexmc.metro.model.PriceRule.PricingMode.FLAT, 100.0);
            liveLine.setPriceRule(inflated);
            row("player-frozen-price-set", "live line rule changed to flat 100 mid-ride", "INFO");
        } catch (Throwable t) {
            fail("player-frozen-price-set", t);
        }
        scheduleGlobal(this::playerTerminalCheck, 500L);
    }

    private void playerTerminalCheck() {
        double effectiveTps = playerTpsSample;
        try {
            double[] tpsSample = Bukkit.getTPS();
            double tps = tpsSample.length > 0 ? tpsSample[0] : -1.0;
            if (effectiveTps <= 0.0) effectiveTps = tps;
            row("player-tps-during", "tps=" + tps + " (boarding-sample=" + playerTpsSample + ")"
                + " tick=" + Bukkit.getCurrentTick(), "INFO");
        } catch (Throwable t) {
            row("player-tps-during", "TPS unavailable on global thread: " + t
                + " boarding-sample=" + playerTpsSample, "INFO");
        }
        if (lowTpsMode) {
            check("player-low-tps-observed", effectiveTps >= 0.0 && effectiveTps < 15.0,
                "tps=" + effectiveTps);
        }
        double balance = vaultBalance(probePlayer);
        row("player-after-terminal", "balance=" + balance + " expected=91.0 (5 base + 2 intervals)", "INFO");
        check("player-frozen-fare", Math.abs(balance - 91.0) < 1.0e-6,
            "mid-ride rule change ignored; balance=" + balance + " expected=91.0");
        check("player-total-fare", Math.abs((playerBalanceBefore - balance) - 9.0) < 1.0e-6,
            "paid=" + (playerBalanceBefore - balance) + " expected=9.0");
        if (bankMode) {
            double bank = bankBalance("railway_fares");
            row("player-bank-balance", "bank=railway_fares balance=" + bank + " expected=9.0", "INFO");
            check("player-bank-credited", Math.abs(bank - 9.0) < 1.0e-6,
                "bank=railway_fares balance=" + bank + " expected=9.0 (base+intervals)");
        }
        playerBalanceAfter = balance;
        row("player-arrival-event-thread", "arrivals=" + eventArrivals.get()
            + " thread=" + largeArrivalThread, "INFO");
        check("player-arrival-event-received", eventArrivals.get() > 0,
            "arrival events=" + eventArrivals.get());
        check("player-arrival-event-on-folia-thread", largeArrivalThread != null
            && !"Server thread".equals(largeArrivalThread), "thread=" + largeArrivalThread);
        row("player-enterstop-event-thread", "events=" + eventEnterStop.get() + " thread=" + enterStopThread
            + " (enter/exit-stop events are fired by the non-service cart path, not by this fixture)",
            "INFO");
        row("player-exitstop-event-thread", "events=" + eventExitStop.get() + " thread=" + exitStopThread,
            "INFO");
        row("player-event-listener-api", "departureListenerApiOk=" + eventApiProbeOk
            + " error=" + eventApiProbeError, "INFO");
        check("player-event-listener-api-ok", eventApiProbeOk && eventApiProbeError == null,
            "error=" + eventApiProbeError);
        row("player-boarding-event-thread", "thread=" + boardingEventThread, "INFO");
        check("player-boarding-event-on-folia-thread", boardingEventThread != null
            && !"Server thread".equals(boardingEventThread), "thread=" + boardingEventThread);
        scheduleGlobal(this::playerStopService, 20L);
    }

    /** Forces the current train out of its (long) dwell on the lead cart's owning region. */
    private void playerForceDeparture(String stopLabel) {
        if (probeService == null) {
            fail("player-force-departure", new IllegalStateException("no service"));
            return;
        }
        var trains = probeService.getActiveTrains();
        if (trains.isEmpty()) {
            row("player-force-departure-" + stopLabel, "no active train", "INFO");
            return;
        }
        Location target = trains.get(0).lastKnownLeadLocation();
        Location location = target != null ? target.clone() : trackBase(Bukkit.getWorlds().get(0));
        scheduleRegion(location, () -> {
            var running = probeService.getActiveTrains();
            for (var train : running) {
                train.setReadyToDepart(true);
            }
            if (!running.isEmpty()) {
                var train = running.get(0);
                forcePendingBoardings = train.hasPendingBoardings();
                forceWaiting = train.isWaiting();
                forceFinished = train.isFinished();
                forceDwellRemaining = train.getRemainingDwellTicks(
                    org.cubexmc.metro.util.SchedulerUtil.getCurrentTick());
            }
            scheduleGlobal(() -> row("player-force-departure-" + stopLabel,
                "active trains=" + running.size() + " pending=" + forcePendingBoardings
                    + " waiting=" + forceWaiting + " finished=" + forceFinished
                    + " dwellRemaining=" + forceDwellRemaining, "INFO"), 1L);
        });
    }

    private void playerStopService() {
        try {
            railway.getLineServiceManager().stopService(LINE_ID);
        } catch (Throwable t) {
            fail("player-stop-service", t);
        }
        scheduleGlobal(this::playerFinalCheck, 80L);
    }

    private void playerFinalCheck() {
        if (probePlayer == null || !probePlayer.isOnline()) {
            fail("player-final-check", new IllegalStateException("player offline"));
            finishPlayerMode();
            return;
        }
        scheduleRegion(probePlayer.getLocation(), () -> {
            try {
                boolean stillRiding = probePlayer.getVehicle() instanceof Minecart;
                double finalBalance = vaultBalance(probePlayer);
                check("player-ejected", !stillRiding, "vehicle after cleanup=" + String.valueOf(probePlayer.getVehicle()));
                if (crossWorldMode) {
                    double paid = 100.0 - finalBalance;
                    row("player-roundtrip-total-fare", "paid=" + paid
                        + " final=" + finalBalance + " (base once + intervals 0..2)", "INFO");
                    check("player-roundtrip-no-duplicate-charge", paid >= 5.0 - 1.0e-6
                            && paid <= 9.0 + 1.0e-6,
                        "paid=" + paid + " expected 5..9 (no duplicate base fare)");
                } else {
                    check("player-no-second-charge",
                        !Double.isNaN(playerBalanceAfter) && Math.abs(finalBalance - playerBalanceAfter) < 1.0e-6,
                        "after-boarding=" + playerBalanceAfter + " final=" + finalBalance);
                }
            } catch (Throwable t) {
                fail("player-final-check", t);
            }
            if (realEconomy) {
                scheduleGlobal(this::finishPlayerMode, 5L);
            } else if (!failurePhaseStarted && !crossWorldMode) {
                failurePhaseStarted = true;
                scheduleGlobal(this::playerFailurePhase, 20L);
            } else {
                scheduleGlobal(this::finishPlayerMode, 5L);
            }
        });
    }

    /**
     * Second scenario: inject a declined withdrawal, restart the service and board again.
     * The production boarding path must eject the player and leave the balance untouched.
     */
    private void playerFailurePhase() {
        try {
            railway.getLineServiceManager().stopService(LINE_ID);
            setEconomyBalance(probePlayer.getUniqueId(), 100.0);
            declineNextEconomyWithdraw();
            expectBoardFailure = true;
            playerBoarded = false;
            playerPromptSent = false;
            playerAttempts = 0;
            playerBalanceBefore = 100.0;
            playerBalanceAfter = 100.0;
            Line line = railway.getLineManager().getLine(LINE_ID);
            railway.getLineServiceManager().startService(line);
            row("player-decline-phase", "injected declined withdraw; service restarted for a second boarding", "INFO");
        } catch (Throwable t) {
            fail("player-decline-phase", t);
        }
        if (localMode) {
            scheduleGlobal(this::playerFailureDemand, 40L);
        } else {
            scheduleGlobal(this::playerAttemptBoard, 80L);
        }
    }

    /** Decline phase in local mode: recreate demand near stop A before the second boarding. */
    private void playerFailureDemand() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            Location target = new Location(world, STOP_A_X + 2.5, TRACK_Y + 1.0, TRACK_Z + 0.5);
            probePlayer.teleportAsync(target).thenAccept(ok -> {
                scheduleRegion(target, () -> {
                    refreshPlayerPositionCache();
                    scheduleGlobal(this::playerAttemptBoard, 40L);
                });
            });
        });
    }

    private Object economyPlugin() {
        return Bukkit.getPluginManager().getPlugin("RailwayFoliaEconomyProbe");
    }

    private void setEconomyBalance(java.util.UUID playerId, double balance) {
        try {
            Object plugin = economyPlugin();
            if (plugin == null) {
                fail("economy-set-balance", new IllegalStateException("economy probe missing"));
                return;
            }
            plugin.getClass().getMethod("setBalance", java.util.UUID.class, double.class)
                .invoke(plugin, playerId, balance);
        } catch (Throwable t) {
            fail("economy-set-balance", t);
        }
    }

    private void declineNextEconomyWithdraw() {
        try {
            Object plugin = economyPlugin();
            if (plugin == null) {
                fail("economy-decline", new IllegalStateException("economy probe missing"));
                return;
            }
            plugin.getClass().getMethod("setDeclineNextWithdraw", boolean.class).invoke(plugin, true);
        } catch (Throwable t) {
            fail("economy-decline", t);
        }
    }

    private double vaultBalance(Player player) {
        try {
            var registration = Bukkit.getServicesManager().getRegistration(Economy.class);
            if (registration == null) return Double.NaN;
            return registration.getProvider().getBalance(player);
        } catch (Throwable t) {
            getLogger().warning(PREFIX + "vault balance failed: " + t);
            return Double.NaN;
        }
    }

    private void finishPlayerMode() {
        try {
            if (realEconomy && ownerRouting) {
                try {
                    Economy eco = economyProvider();
                    double ownerBalance = eco == null ? Double.NaN
                        : eco.getBalance(Bukkit.getOfflinePlayer(fareOwnerUuid));
                    row("player-cmi-owner-balance", "owner balance=" + ownerBalance, "INFO");
                    check("player-cmi-owner-routed", Math.abs(ownerBalance - 5.0) < 1.0e-6,
                        "owner balance=" + ownerBalance + " expected=5.0");
                } catch (Throwable t) {
                    fail("player-cmi-owner-routed", t);
                }
            }
            if (realEconomy && !ownerRouting) {
                double banked = bankBalance("railway_fares");
                row("player-cmi-bank-after", "bank railway_fares balance=" + banked, "INFO");
                check("player-cmi-bank-routed", banked >= 5.0, "bank balance=" + banked);
            }
            check("player-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            if (railway != null) {
                try { railway.getLineServiceManager().stopService(LINE_ID); } catch (Throwable ignored) { }
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
                railway.getStopManager().deleteStop(STOP_C);
            }
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-player-mode", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "player mode complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    // ------------------------------------------------------------------
    // Mode-switch mode: local -> global -> local with real reloads (F11 slice).
    // ------------------------------------------------------------------

    private void modeSwitchSetup() {
        try {
            railway.getConfig().set("service.mode", "local");
            railway.getConfig().set("service.local.virtualization-enabled", true);
            railway.getConfig().set("settings.debug.enabled", true);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            scheduleRegion(trackBase(world), () -> {
                buildTrack(world);
                int zChunk = TRACK_Z >> 4;
                for (int chunkX = TRACK_X_START >> 4; chunkX <= TRACK_X_END >> 4; chunkX++) {
                    world.getChunkAt(chunkX, zChunk).load();
                    world.addPluginChunkTicket(chunkX, zChunk, this);
                }
                scheduleGlobal(this::modeSwitchCreate, 20L);
            });
        } catch (Throwable t) {
            fail("modeswitch-setup", t);
            finishModeSwitch();
        }
    }

    private void modeSwitchCreate() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, STOP_A_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location b = new Location(world, STOP_B_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            railway.getStopManager().createStop(STOP_A, "Switch A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Switch B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Mode Switch", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, 3600);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 200);
            railway.getLineManager().setLineTrainCars(LINE_ID, 2);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            startModeSwitchService("local", "local-start");
            scheduleGlobal(this::modeSwitchLocalSample, 80L);
        } catch (Throwable t) {
            fail("modeswitch-create", t);
            finishModeSwitch();
        }
    }

    private void startModeSwitchService(String mode, String label) {
        var line = railway.getLineManager().getLine(LINE_ID);
        railway.getLineServiceManager().startService(line);
        row("modeswitch-" + label, "service started with mode=" + mode, "INFO");
    }

    private void modeSwitchLocalSample() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            int active = activeTrainCount();
            String snapshot = ticketSnapshot();
            row("modeswitch-local-sample", "tagged=" + tagged + " active=" + active
                + " tickets=" + snapshot, "INFO");
            check("modeswitch-local-virtual", tagged == 0 && active == 0,
                "local mode must not spawn physical trains without demand; tagged=" + tagged
                    + " active=" + active);
            scheduleGlobal(() -> modeSwitchChangeMode("global",
                this::modeSwitchGlobalSample), 20L);
        });
    }

    private void modeSwitchChangeMode(String mode, Runnable next) {
        try {
            railway.getConfig().set("service.mode", mode);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            boolean reloaded = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rw reload");
            row("modeswitch-reload-" + mode, "rw reload accepted=" + reloaded, "PASS");
        } catch (Throwable t) {
            fail("modeswitch-reload", t);
        }
        scheduleGlobal(next, 160L);
    }

    private void modeSwitchGlobalSample() {
        try {
            startModeSwitchService("global", "global-start");
        } catch (Throwable t) {
            fail("modeswitch-global-start", t);
        }
        scheduleGlobal(this::modeSwitchGlobalAfterSpawn, 80L);
    }

    private void modeSwitchGlobalAfterSpawn() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            int active = activeTrainCount();
            row("modeswitch-global-sample", "tagged=" + tagged + " active=" + active, "INFO");
            check("modeswitch-global-physical", tagged > 0 && active > 0,
                "global mode must spawn a physical train; tagged=" + tagged + " active=" + active);
            try {
                railway.getLineServiceManager().stopService(LINE_ID);
            } catch (Throwable t) {
                fail("modeswitch-stop", t);
            }
            scheduleGlobal(this::modeSwitchGlobalCleanup, 100L);
        });
    }

    private void modeSwitchGlobalCleanup() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            String snapshot = ticketSnapshot();
            row("modeswitch-global-cleanup", "tagged=" + tagged + " tickets=" + snapshot, "INFO");
            check("modeswitch-global-cleanup", tagged == 0
                    && snapshotInt(snapshot, "references") == 0,
                "physical train retired after stop; tagged=" + tagged + " tickets=" + snapshot);
            scheduleGlobal(() -> modeSwitchChangeMode("local",
                this::modeSwitchLocalSecondPhase), 20L);
        });
    }

    private void modeSwitchLocalSecondPhase() {
        try {
            startModeSwitchService("local", "local-second-start");
        } catch (Throwable t) {
            fail("modeswitch-local-second", t);
        }
        scheduleGlobal(this::modeSwitchLocalSecondSample, 100L);
    }

    private void modeSwitchLocalSecondSample() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            int active = activeTrainCount();
            String snapshot = ticketSnapshot();
            row("modeswitch-local-second-sample", "tagged=" + tagged + " active=" + active
                + " tickets=" + snapshot, "INFO");
            check("modeswitch-local-second-virtual", tagged == 0 && active == 0,
                "switching back to local must not leave orphan physical trains; tagged=" + tagged
                    + " active=" + active);
            check("modeswitch-local-second-tickets",
                snapshotInt(snapshot, "references") == 0, snapshot);
            check("modeswitch-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            finishModeSwitch();
        });
    }

    private int activeTrainCount() {
        try {
            var service = railway.getLineServiceManager().getService(LINE_ID);
            return service == null ? 0 : service.getActiveTrains().size();
        } catch (Throwable t) {
            return -1;
        }
    }

    private void finishModeSwitch() {
        try {
            row("modeswitch-completed", "local -> global -> local", "INFO");
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-modeswitch", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "mode-switch mode complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    // ------------------------------------------------------------------
    // Reload-only mode: 10x real /rw reload against a live service (F10 slice).
    // ------------------------------------------------------------------

    private void reloadOnlySetup() {
        try {
            check("railway-enabled", railway != null && railway.isEnabled(), railway == null ? "null" : "enabled");
            railway.getConfig().set("service.mode", "global");
            railway.getConfig().set("settings.debug.enabled", true);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            scheduleRegion(trackBase(world), () -> {
                try {
                    buildTrack(world);
                    check("reload10-track-built", true, TRACK_X_START + ".." + TRACK_X_END);
                } catch (Throwable t) {
                    fail("reload10-track-build", t);
                }
                scheduleGlobal(this::reloadOnlyCreateService, 20L);
            });
        } catch (Throwable t) {
            fail("reload10-setup", t);
            finishReloadOnly();
        }
    }

    private void reloadOnlyCreateService() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, STOP_A_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location b = new Location(world, STOP_B_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            railway.getStopManager().createStop(STOP_A, "Reload A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Reload B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Reload Probe", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, 3600);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 200);
            railway.getLineManager().setLineTrainCars(LINE_ID, 2);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            railway.getLineServiceManager().startService(railway.getLineManager().getLine(LINE_ID));
            row("reload10-target", "reloads=" + reloadTarget, "INFO");
            scheduleGlobal(this::reloadOnlyRound, 80L);
        } catch (Throwable t) {
            fail("reload10-service", t);
            finishReloadOnly();
        }
    }

    private void reloadOnlyRound() {
        reloadRound++;
        if (reloadRound > reloadTarget) {
            finishReloadOnly();
            return;
        }
        try {
            String mode = reloadRound % 2 == 1 ? "global" : "local";
            railway.getConfig().set("service.mode", mode);
            railway.saveConfig();
            boolean dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rw reload");
            check("reload10-" + reloadRound + "-dispatched", dispatched, "mode=" + mode);
        } catch (Throwable t) {
            fail("reload10-" + reloadRound, t);
        }
        scheduleGlobal(this::reloadOnlyAfterRound, 160L);
    }

    private void reloadOnlyAfterRound() {
        try {
            var service = railway.getLineServiceManager().getService(LINE_ID);
            check("reload10-" + reloadRound + "-service-rebuilt", service != null,
                "service rebuilt after reload " + reloadRound);
            check("reload10-" + reloadRound + "-no-thread-errors", countForbidden() == 0,
                "forbidden scan after reload " + reloadRound);
        } catch (Throwable t) {
            fail("reload10-after-" + reloadRound, t);
        }
        scheduleGlobal(this::reloadOnlyRound, 40L);
    }

    private void finishReloadOnly() {
        try {
            row("reload10-completed", "completed=" + reloadRound + "/" + reloadTarget, "INFO");
            check("reload10-all-completed", reloadRound >= reloadTarget,
                "completed=" + reloadRound + "/" + reloadTarget);
            check("reload10-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            if (railway != null) {
                try { railway.getLineServiceManager().stopService(LINE_ID); } catch (Throwable ignored) { }
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
            }
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-reload10", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "reload-only mode complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    // ------------------------------------------------------------------
    // Cycle mode: repeated start -> run -> stop -> cleanup cycles (F13 slice).
    // ------------------------------------------------------------------

    private void cycleSetup() {
        try {
            check("railway-enabled", railway != null && railway.isEnabled(), railway == null ? "null" : "enabled");
            railway.getConfig().set("service.mode", "global");
            railway.getConfig().set("settings.debug.enabled", true);
            railway.getConfig().set("chunk-loading.enabled", true);
            railway.getConfig().set("entity-model.enabled", cycleModelsMode);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            scheduleRegion(trackBase(world), () -> {
                try {
                    buildTrack(world);
                    check("cycle-track-built", true, TRACK_X_START + ".." + TRACK_X_END);
                } catch (Throwable t) {
                    fail("cycle-track-build", t);
                }
                scheduleGlobal(this::cycleCreateLine, 20L);
            });
        } catch (Throwable t) {
            fail("cycle-setup", t);
            finishCycleMode();
        }
    }

    private void cycleCreateLine() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, STOP_A_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location b = new Location(world, STOP_B_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            railway.getStopManager().createStop(STOP_A, "Cycle A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Cycle B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Cycle Probe", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, 3600);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 40);
            railway.getLineManager().setLineTrainCars(LINE_ID, 2);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            row("cycle-target", "cycles=" + cycleTarget, "INFO");
            scheduleGlobal(this::cycleStart, 20L);
        } catch (Throwable t) {
            fail("cycle-line", t);
            finishCycleMode();
        }
    }

    private void cycleStart() {
        if (cycleIndex >= cycleTarget) {
            scheduleGlobal(this::finishCycleMode, 20L);
            return;
        }
        cycleSpawnAttempts = 0;
        try {
            railway.getLineServiceManager().startService(
                railway.getLineManager().getLine(LINE_ID));
        } catch (Throwable t) {
            fail("cycle-start", t);
        }
        scheduleGlobal(this::cycleRunningSample, 40L);
    }

    private int cycleModelCount(World world) {
        int count = 0;
        for (Entity entity : nearbyEntities(world)) {
            if (entity.getType().name().equals("ALLAY")
                || entity.getPersistentDataContainer().getKeys().contains(modelKey)) {
                count++;
            }
        }
        return count;
    }

    private void cycleRunningSample() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            int models = cycleModelCount(world);
            if (tagged <= 0 && ++cycleSpawnAttempts < 20) {
                scheduleGlobal(this::cycleRunningSample, 10L);
                return;
            }
            row("cycle-" + cycleIndex + "-running", "tagged carts=" + tagged
                + " model entities=" + models, "INFO");
            if (tagged <= 0) fail("cycle-" + cycleIndex + "-spawn", new IllegalStateException("no carts"));
            if (cycleModelsMode && models <= 0) fail("cycle-" + cycleIndex + "-models",
                new IllegalStateException("no visual model entities while running"));
            try {
                railway.getLineServiceManager().stopService(LINE_ID);
            } catch (Throwable t) {
                fail("cycle-stop", t);
            }
            scheduleGlobal(this::cycleCleanupSample, 80L);
        });
    }

    private void cycleCleanupSample() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countTaggedCarts(world);
            int models = cycleModelCount(world);
            String snapshot = ticketSnapshot();
            scheduleGlobal(() -> {
                row("cycle-" + cycleIndex + "-cleanup", "tagged carts=" + tagged
                    + " model entities=" + models + " tickets=" + snapshot, "INFO");
                if (tagged != 0) fail("cycle-" + cycleIndex + "-cleanup", new IllegalStateException(
                    "tagged carts after cleanup=" + tagged));
                if (cycleModelsMode && models != 0) fail("cycle-" + cycleIndex + "-models-cleanup",
                    new IllegalStateException("model entities after cleanup=" + models));
                if (snapshotInt(snapshot, "references") != 0) fail("cycle-" + cycleIndex + "-tickets",
                    new IllegalStateException("ticket references after cleanup: " + snapshot));
                cycleIndex++;
                scheduleGlobal(this::cycleStart, 20L);
            }, 1L);
        });
    }

    private void finishCycleMode() {
        try {
            row("cycle-total", "completed cycles=" + cycleIndex + "/" + cycleTarget, "INFO");
            check("cycle-all-completed", cycleIndex >= cycleTarget,
                "completed=" + cycleIndex + "/" + cycleTarget);
            check("cycle-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            if (railway != null) {
                try { railway.getLineServiceManager().stopService(LINE_ID); } catch (Throwable ignored) { }
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
            }
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-cycle-mode", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "cycle mode complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    // ------------------------------------------------------------------
    // Large mode: 32-car global service at a reduced tick rate, event threads.
    // ------------------------------------------------------------------

    private void largeSetup() {
        try {
            check("railway-enabled", railway != null && railway.isEnabled(), railway == null ? "null" : "enabled");
            railway.getConfig().set("service.mode", "global");
            if (realEconomy && !ownerRouting) railway.getConfig().set("economy.account", "bank:railway_fares");
            railway.getConfig().set("settings.debug.enabled", true);
            railway.getConfig().set("chunk-loading.enabled", true);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            scheduleRegion(new Location(world, 60, TRACK_Y, TRACK_Z), () -> {
                try {
                    for (int x = LARGE_RAIL_START; x <= LARGE_RAIL_END; x++) {
                        Block block = world.getBlockAt(x, TRACK_Y, TRACK_Z);
                        block.setType(Material.RAIL, false);
                        BlockData data = block.getBlockData();
                        if (data instanceof Rail) {
                            ((Rail) data).setShape(Rail.Shape.EAST_WEST);
                            block.setBlockData(data, false);
                        }
                        world.getBlockAt(x, TRACK_Y + 1, TRACK_Z).setType(Material.AIR, false);
                        world.getBlockAt(x, TRACK_Y + 2, TRACK_Z).setType(Material.AIR, false);
                    }
                    check("large-track-built", true, LARGE_RAIL_START + ".." + LARGE_RAIL_END
                        + " y=" + TRACK_Y);
                } catch (Throwable t) {
                    fail("large-track-build", t);
                }
                int zChunk = TRACK_Z >> 4;
                int firstChunk = LARGE_RAIL_START >> 4;
                int lastChunk = LARGE_RAIL_END >> 4;
                largeChunkRemaining.set(lastChunk - firstChunk + 1);
                for (int chunkX = firstChunk; chunkX <= lastChunk; chunkX++) {
                    final int cx = chunkX;
                    scheduleRegion(chunkCenter(world, cx, zChunk), () -> {
                        try {
                            world.getChunkAt(cx, zChunk).load();
                            world.addPluginChunkTicket(cx, zChunk, this);
                        } catch (Throwable t) {
                            row("large-chunk-load", "chunk " + cx + ": " + t, "INFO");
                        } finally {
                            if (largeChunkRemaining.decrementAndGet() == 0) {
                                scheduleGlobal(this::largeStartService, 20L);
                            }
                        }
                    });
                }
            });
        } catch (Throwable t) {
            fail("large-setup", t);
            finishLargeMode();
        }
    }
    private void largeStartService() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, LARGE_STOP_A_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location b = new Location(world, LARGE_STOP_B_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            railway.getStopManager().createStop(STOP_A, "Large A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Large B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Large Probe", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, 3600);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 400);
            railway.getLineManager().setLineTrainCars(LINE_ID, 32);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            railway.getLineServiceManager().startService(railway.getLineManager().getLine(LINE_ID));
            probeService = railway.getLineServiceManager().getService(LINE_ID);
            largeSpawnAttempts = 0;
            row("large-service-started", "32-car global service, dwell 400", "PASS");
            scheduleGlobal(this::largeSpawnSample, 80L);
        } catch (Throwable t) {
            fail("large-service-start", t);
            finishLargeMode();
        }
    }

    private void largeSpawnSample() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                largeSpawnedCarts = countLargeCarts(world);
                int active = probeService == null ? -1 : probeService.getActiveTrains().size();
                if (largeSpawnedCarts < 32 && ++largeSpawnAttempts < 100) {
                    scheduleGlobal(this::largeSpawnSample, 20L);
                    return;
                }
                row("large-service", "tagged carts=" + largeSpawnedCarts + " expected=32 active=" + active, "INFO");
                check("large-32-car-spawn", largeSpawnedCarts == 32, "tagged carts=" + largeSpawnedCarts);
                check("large-active-train", active == 1, "active trains=" + active);
            } catch (Throwable t) {
                fail("large-spawn-sample", t);
            }
            scheduleGlobal(this::largeLowTps, 20L);
        });
    }

    private void largeLowTps() {
        try {
            org.bukkit.command.Command tickCommand = Bukkit.getCommandMap().getCommand("tick");
            row("large-tick-command", "command=" + (tickCommand == null ? "absent"
                : tickCommand.getClass().getName()), "INFO");
        } catch (Throwable t) {
            row("large-tick-command", "lookup failed: " + t, "INFO");
        }
        boolean help = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "tick");
        row("large-tick-help", "dispatch 'tick' accepted=" + help, "INFO");
        try {
            double[] tps = Bukkit.getTPS();
            row("large-tps-before", "tps=" + (tps.length > 0 ? tps[0] : -1.0), "INFO");
        } catch (Throwable t) {
            row("large-tps-before", "TPS unavailable: " + t, "INFO");
        }
        boolean dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "tick rate 8");
        row("large-low-tps", "tick rate 8 command accepted=" + dispatched, "INFO");
        scheduleGlobal(this::largeMotionSample, 600L);
    }

    private void largeMotionSample() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                int tagged = countLargeCarts(world);
                int departures = eventDepartures.get();
                int arrivals = eventArrivals.get();
                double[] tpsSample = Bukkit.getTPS();
                row("large-tps-during", "tps=" + (tpsSample.length > 0 ? tpsSample[0] : -1.0)
                    + " tick=" + Bukkit.getCurrentTick(), "INFO");
                if (lowTpsMode) {
                    check("large-low-tps-observed", tpsSample.length > 0 && tpsSample[0] < 15.0,
                        "tps=" + (tpsSample.length > 0 ? tpsSample[0] : -1.0));
                }
                row("large-motion", "tagged carts=" + tagged + " departures=" + departures
                    + " arrivals=" + arrivals, "INFO");
                check("large-carts-alive", tagged == 32, "tagged carts during run=" + tagged);
                // MetroTrain*Event is published per passenger; an empty 12-car service train
                // has no passengers, so event-thread coverage is taken in player mode (F14).
                row("large-event-threads", "departure=" + largeDepartureThread
                    + " arrival=" + largeArrivalThread + " (empty train: no passenger events)", "INFO");
            } catch (Throwable t) {
                fail("large-motion-sample", t);
            }
            scheduleGlobal(() -> {
                try {
                    railway.getLineServiceManager().stopService(LINE_ID);
                } catch (Throwable t) {
                    fail("large-stop-service", t);
                }
                scheduleGlobal(this::largeCleanup, 160L);
            }, 1L);
        });
    }

    private void largeCleanup() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            int tagged = countLargeCarts(world);
            check("large-cleanup-carts", tagged == 0, "tagged carts after stop=" + tagged);
            scheduleGlobal(this::finishLargeMode, 1L);
        });
    }

    private void finishLargeMode() {
        try {
            check("large-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            if (railway != null) {
                try { railway.getLineServiceManager().stopService(LINE_ID); } catch (Throwable ignored) { }
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
            }
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-large-mode", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "large mode complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    // ------------------------------------------------------------------
    // Ticket mode: Railway chunk-ticket accounting vs third-party force-load/ticket.
    // ------------------------------------------------------------------

    private void ticketSetup() {
        try {
            check("railway-enabled", railway != null && railway.isEnabled(), railway == null ? "null" : "enabled");
            railway.getConfig().set("service.mode", "global");
            if (realEconomy && !ownerRouting) railway.getConfig().set("economy.account", "bank:railway_fares");
            railway.getConfig().set("settings.debug.enabled", true);
            railway.getConfig().set("chunk-loading.enabled", true);
            railway.saveConfig();
            railway.reloadConfig();
            railway.getConfigFacade().reload();
            railway.getLineServiceManager().rebuildFromLines();
            World world = Bukkit.getWorlds().get(0);
            ticketSetupRemaining.set(2);
            scheduleRegion(chunkCenter(world, OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z), () -> {
                try {
                    world.addPluginChunkTicket(OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z, this);
                    row("ticket-third-party-ticket", "probe plugin ticket added", "PASS");
                } catch (Throwable t) {
                    fail("ticket-third-party-ticket", t);
                } finally {
                    ticketSetupPartDone();
                }
            });
            scheduleGlobal(() -> {
                try {
                    world.setChunkForceLoaded(FORCE_CHUNK_X, FORCE_CHUNK_Z, true);
                    row("ticket-admin-forceload", "setChunkForceLoaded(true)", "PASS");
                } catch (Throwable t) {
                    fail("ticket-admin-forceload", t);
                } finally {
                    ticketSetupPartDone();
                }
            }, 1L);
        } catch (Throwable t) {
            fail("ticket-setup", t);
            finishTicketMode();
        }
    }

    private Location chunkCenter(World world, int chunkX, int chunkZ) {
        return new Location(world, chunkX * 16.0 + 8.0, 64.0, chunkZ * 16.0 + 8.0);
    }

    private void ticketSetupPartDone() {
        if (ticketSetupRemaining.decrementAndGet() != 0) return;
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                buildTrack(world);
                check("ticket-track-built", true, TRACK_X_START + ".." + TRACK_X_END + " y=" + TRACK_Y);
            } catch (Throwable t) {
                fail("ticket-track-build", t);
            }
            scheduleGlobal(this::ticketStartService, 20L);
        });
    }

    private void ticketStartService() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, STOP_A_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            Location b = new Location(world, STOP_B_X + 0.5, TRACK_Y, TRACK_Z + 0.5);
            railway.getStopManager().createStop(STOP_A, "Ticket A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Ticket B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Ticket Probe", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, 3600);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 600);
            railway.getLineManager().setLineTrainCars(LINE_ID, 2);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            railway.getLineServiceManager().startService(railway.getLineManager().getLine(LINE_ID));
            row("ticket-service-started", "global service with chunk loading enabled", "PASS");
            scheduleGlobal(this::ticketSample, 120L);
        } catch (Throwable t) {
            fail("ticket-service-start", t);
            finishTicketMode();
        }
    }

    private String ticketSnapshot() {
        try {
            return railway.getLineServiceManager().debugChunkTicketSnapshot();
        } catch (Throwable t) {
            return "error:" + t;
        }
    }

    private int snapshotInt(String snapshot, String name) {
        java.util.regex.Matcher matcher =
            java.util.regex.Pattern.compile(name + "=(\\d+)").matcher(snapshot);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    private void ticketSample() {
        String snapshot = ticketSnapshot();
        row("ticket-during-service", snapshot, "INFO");
        check("ticket-railway-references", snapshotInt(snapshot, "references") > 0
            && snapshotInt(snapshot, "active") > 0, snapshot);
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(chunkCenter(world, OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z), () -> {
            boolean loaded = world.isChunkLoaded(OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z);
            row("ticket-third-party-loaded", "third-party ticket chunk loaded=" + loaded, loaded ? "PASS" : "FAIL");
            if (!loaded) fail("ticket-third-party-loaded", new IllegalStateException("third-party chunk unloaded"));
            scheduleGlobal(this::ticketForceCheck, 1L);
        });
    }

    private void ticketForceCheck() {
        World world = Bukkit.getWorlds().get(0);
        boolean forced = false;
        try {
            forced = world.getForceLoadedChunks().stream()
                .anyMatch(chunk -> chunk.getX() == FORCE_CHUNK_X && chunk.getZ() == FORCE_CHUNK_Z);
        } catch (Throwable t) {
            fail("ticket-admin-forceload-read", t);
        }
        row("ticket-admin-forceload-preserved", "force-loaded=" + forced, forced ? "PASS" : "FAIL");
        if (!forced) fail("ticket-admin-forceload-preserved", new IllegalStateException("force-load lost"));
        try {
            railway.getLineServiceManager().stopService(LINE_ID);
        } catch (Throwable t) {
            fail("ticket-stop-service", t);
        }
        scheduleGlobal(this::ticketCleanup, 140L);
    }

    private void ticketCleanup() {
        String snapshot = ticketSnapshot();
        row("ticket-after-service", snapshot, "INFO");
        check("ticket-railway-released", snapshotInt(snapshot, "references") == 0
            && snapshotInt(snapshot, "active") == 0, snapshot);
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(chunkCenter(world, OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z), () -> {
            boolean loaded = world.isChunkLoaded(OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z);
            row("ticket-third-party-after-stop", "third-party chunk loaded=" + loaded,
                loaded ? "PASS" : "FAIL");
            if (!loaded) fail("ticket-third-party-after-stop", new IllegalStateException("third-party chunk unloaded"));
            try {
                world.removePluginChunkTicket(OTHER_TICKET_CHUNK_X, OTHER_TICKET_CHUNK_Z, this);
            } catch (Throwable ignored) {
            }
            scheduleGlobal(this::ticketRemoveForce, 1L);
        });
    }

    private void ticketRemoveForce() {
        World world = Bukkit.getWorlds().get(0);
        try {
            world.setChunkForceLoaded(FORCE_CHUNK_X, FORCE_CHUNK_Z, false);
        } catch (Throwable ignored) {
        }
        scheduleGlobal(this::finishTicketMode, 1L);
    }

    private void finishTicketMode() {
        try {
            check("ticket-final-forbidden-patterns", countForbidden() == 0, "server log scan");
            if (railway != null) {
                try { railway.getLineServiceManager().stopService(LINE_ID); } catch (Throwable ignored) { }
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
            }
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-ticket-mode", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "ticket mode complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    private void buildTrack(World world) {
        for (int x = TRACK_X_START; x <= TRACK_X_END; x++) {
            Block block = world.getBlockAt(x, TRACK_Y, TRACK_Z);
            block.setType(Material.RAIL, false);
            BlockData data = block.getBlockData();
            if (data instanceof Rail) {
                ((Rail) data).setShape(Rail.Shape.EAST_WEST);
                block.setBlockData(data, false);
            }
            world.getBlockAt(x, TRACK_Y + 1, TRACK_Z).setType(Material.AIR, false);
            world.getBlockAt(x, TRACK_Y + 2, TRACK_Z).setType(Material.AIR, false);
        }
    }

    private void startService() {
        try {
            World world = Bukkit.getWorlds().get(0);
            Location a = new Location(world, STOP_A_X, TRACK_Y, TRACK_Z);
            Location b = new Location(world, STOP_B_X, TRACK_Y, TRACK_Z);
            railway.getStopManager().createStop(STOP_A, "Folia A",
                a.clone().add(-1.0, 0.0, -2.0), a.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().createStop(STOP_B, "Folia B",
                b.clone().add(-1.0, 0.0, -2.0), b.clone().add(2.0, 3.0, 2.0), null);
            railway.getStopManager().setStopPoint(STOP_A, a, -90.0f);
            railway.getStopManager().setStopPoint(STOP_B, b, -90.0f);
            railway.getLineManager().createLine(LINE_ID, "Folia Probe", null);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_A, 0);
            railway.getLineManager().addStopToLine(LINE_ID, STOP_B, 1);
            railway.getLineManager().setLineServiceEnabled(LINE_ID, true);
            railway.getLineManager().setLineHeadwaySeconds(LINE_ID, 5);
            railway.getLineManager().setLineDwellTicks(LINE_ID, 20);
            railway.getLineManager().setLineTrainCars(LINE_ID, 2);
            railway.getLineManager().setLineMaxSpeed(LINE_ID, 0.4);
            Line line = railway.getLineManager().getLine(LINE_ID);
            railway.getLineServiceManager().startService(line);
            probeService = railway.getLineServiceManager().getService(LINE_ID);
            check("fixture-service", probeService != null, "global-mode line created");
            scheduleGlobal(this::serviceStats, 40L);
        } catch (Throwable t) {
            fail("service-start", t);
            finish();
        }
    }

    private void serviceStats() {
        try {
            if (probeService == null) probeService = railway.getLineServiceManager().getService(LINE_ID);
            long ticks = probeService == null ? -1 : probeService.getTotalTicks();
            int active = probeService == null ? -1 : probeService.getActiveTrains().size();
            check("service-heartbeat", ticks > 0, "ticks=" + ticks);
            check("service-active-trains", active > 0, "active=" + active);
        } catch (Throwable t) {
            fail("service-stats", t);
        }
        // Sample while the first physical train is still travelling between the two stops.
        scheduleGlobal(this::serviceSample1, 20L);
    }

    private void serviceSample1() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                sampleCarts(world);
                check("train-spawned", sampledTrains > 0, "tagged carts=" + sampledTrains);
            } catch (Throwable t) {
                fail("sample-1", t);
            }
            scheduleGlobal(this::serviceSample2, 30L);
        });
    }

    private void serviceSample2() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                double moved = measureMovement(world);
                check("train-moved", moved > 1.0, "max cart displacement=" + round(moved));
                check("train-no-thread-errors", countForbidden() == 0, "physical two-car run");
                int tagged = countLargeCarts(world);
                check("phase1-active-train", tagged > 0, "tagged carts before shutdown=" + tagged);
                spawnControlMarker(world);
                writePhase1Marker(world);
            } catch (Throwable t) {
                fail("sample-2", t);
            }
            scheduleGlobal(this::phase1DirtyShutdown, 20L);
        });
    }

    /**
     * A plain persistent minecart that Railway never touches: it distinguishes "Folia does
     * not save this scenario's entities" from "Railway removed its own carts before save".
     */
    private void spawnControlMarker(World world) {
        try {
            Location location = trackBase(world).clone().add(0.0, 2.0, 4.0);
            Minecart control = world.spawn(location, Minecart.class);
            control.setPersistent(true);
            control.getPersistentDataContainer().set(controlKey, PersistentDataType.STRING, "1");
            row("phase1-control-marker", "plain persistent control minecart", "PASS");
        } catch (Throwable t) {
            fail("phase1-control-marker", t);
        }
    }

    private void writePhase1Marker(World world) {
        Location base = trackBase(world);
        File marker = markerFile();
        try {
            marker.getParentFile().mkdirs();
            try (PrintWriter markerWriter = new PrintWriter(new FileWriter(marker))) {
                markerWriter.println(world.getName() + "|" + base.getX() + "|" + base.getY() + "|" + base.getZ());
            }
            row("phase1-marker", "active train left running", "PASS");
        } catch (Exception ex) {
            fail("phase1-marker", ex);
        }
    }

    /**
     * Phase 1 of the B4 restart test: persist the marker, disable the line service in the
     * saved data (so the next boot does not immediately spawn a replacement at the same
     * spot) and stop the server without the normal cleanup.
     */
    private void phase1DirtyShutdown() {
        try {
            railway.getLineManager().setLineServiceEnabled(LINE_ID, false);
            row("phase1-dirty-shutdown", "active train left running; dirty shutdown", "PASS");
        } catch (Throwable t) {
            fail("phase1-dirty-shutdown", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "phase1 complete failures=" + failures + "; dirty shutdown");
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    /** Phase 2 of the B4 restart test: no tagged remnants may survive the dirty restart. */
    private void restartRecovery() {
        check("restart-marker", markerFile().isFile(), "dirty phase 1 marker");
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                int tagged = countLargeCarts(world);
                int orphaned = 0;
                for (Entity entity : nearbyEntities(world)) {
                    if (!(entity instanceof Minecart) || !hasTrainTag(entity)) continue;
                    if (railway.getLineServiceManager().getTrainByMinecart(entity.getUniqueId()) == null) orphaned++;
                }
                check("restart-tagged-carts", tagged == 0, "tagged carts after restart=" + tagged);
                check("restart-orphans", orphaned == 0, "unregistered tagged carts=" + orphaned);
                int control = 0;
                int minecarts = 0;
                for (Entity entity : nearbyEntities(world)) {
                    if (entity instanceof Minecart) minecarts++;
                    if (entity.getPersistentDataContainer().getKeys().contains(controlKey)) control++;
                }
                check("restart-control-entity", control == 1, "plain control minecarts=" + control);
                check("restart-no-untagged-railway-carts", minecarts == 1,
                    "all minecarts=" + minecarts + " (expected only the unmanaged control cart)");
                File snapshot = new File(railway.getDataFolder(), "data/live-carts.csv");
                boolean snapshotCleared = !snapshot.isFile() || snapshot.length() == 0L;
                check("restart-snapshot-cleared", snapshotCleared, "live-carts snapshot cleared");
                boolean reclaimLogged = logContains("Reclaimed ");
                check("restart-reclaim-logged-or-clean", reclaimLogged || tagged == 0,
                    "reclaim log=" + reclaimLogged);
            } catch (Throwable t) {
                fail("restart-recovery", t);
            }
            scheduleGlobal(this::finishRestartPhase, 5L);
        });
    }

    private void finishRestartPhase() {
        try {
            railway.getLineManager().deleteLine(LINE_ID);
            railway.getStopManager().deleteStop(STOP_A);
            railway.getStopManager().deleteStop(STOP_B);
            markerFile().delete();
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish-restart-phase", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "phase2 complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    private boolean logContains(String needle) {
        File log = new File(getDataFolder().getParentFile().getParentFile(), "logs/latest.log");
        if (!log.isFile()) return false;
        try {
            return java.nio.file.Files.readAllLines(log.toPath()).stream().anyMatch(line -> line.contains(needle));
        } catch (Exception ex) {
            return false;
        }
    }

    private void cleanupCheck() {
        World world = Bukkit.getWorlds().get(0);
        scheduleRegion(trackBase(world), () -> {
            try {
                int remaining = countTaggedCarts(world);
                check("train-cleanup", remaining == 0, "tagged carts after stop=" + remaining);
            } catch (Throwable t) {
                fail("cleanup-check", t);
            }
            reloadRound = 0;
            scheduleGlobal(this::reloadRound, 40L);
        });
    }

    private void sampleCarts(World world) {
        firstSample.clear();
        int count = 0;
        for (Entity entity : nearbyEntities(world)) {
            if (!(entity instanceof Minecart) || !hasTrainTag(entity)) continue;
            count++;
            firstSample.put(entity.getUniqueId(), entity.getLocation().clone());
        }
        sampledTrains = count;
    }

    private double measureMovement(World world) {
        double max = 0.0;
        for (Entity entity : nearbyEntities(world)) {
            if (!(entity instanceof Minecart) || !hasTrainTag(entity)) continue;
            Location previous = firstSample.get(entity.getUniqueId());
            if (previous == null) continue;
            max = Math.max(max, previous.distance(entity.getLocation()));
        }
        sampledMovement = max;
        return max;
    }

    /** Large-mode track lives on x=0..120; sample around its middle instead of the default track base. */
    private int countLargeCarts(World world) {
        int count = 0;
        Location base = new Location(world, 60.0, TRACK_Y + 1, TRACK_Z);
        for (Entity entity : world.getNearbyEntities(base, 90.0, 16.0, 24.0)) {
            if (entity instanceof Minecart && hasTrainTag(entity)) count++;
        }
        return count;
    }

    private int countTaggedCarts(World world) {
        int count = 0;
        for (Entity entity : nearbyEntities(world)) {
            if (entity instanceof Minecart && hasTrainTag(entity)) count++;
        }
        return count;
    }

    private Collection<Entity> nearbyEntities(World world) {
        Location base = trackBase(world);
        try {
            if (!world.isChunkLoaded(base.getBlockX() >> 4, base.getBlockZ() >> 4)) {
                world.getChunkAt(base.getBlockX() >> 4, base.getBlockZ() >> 4);
            }
        } catch (Throwable ignored) {
            // A failing load only means fewer visible entities; the region task still owns the area.
        }
        return world.getNearbyEntities(base, 60.0, 16.0, 24.0);
    }

    private boolean hasTrainTag(Entity entity) {
        if (trainKey == null) return false;
        // The core setUuid helper may store a string/uuid tag; the key presence is what matters.
        return entity.getPersistentDataContainer().getKeys().contains(trainKey);
    }

    private Location trackBase(World world) {
        return new Location(world, (TRACK_X_START + TRACK_X_END) / 2.0, TRACK_Y + 1, TRACK_Z);
    }

    private void reloadRound() {
        reloadRound++;
        if (reloadRound > reloadTarget) {
            finish();
            return;
        }
        try {
            String mode = reloadRound % 2 == 1 ? "global" : "local";
            railway.getConfig().set("service.mode", mode);
            railway.saveConfig();
            railway.getLineServiceManager().startService(railway.getLineManager().getLine(LINE_ID));
            boolean dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rw reload");
            check("reload-" + reloadRound + "-dispatched", dispatched, "service.mode=" + mode);
            scheduleGlobal(() -> afterReloadRound(mode), 140L);
        } catch (Throwable t) {
            fail("reload-" + reloadRound, t);
            finish();
        }
    }

    private void afterReloadRound(String mode) {
        try {
            check("reload-" + reloadRound + "-service-rebuilt",
                railway.getLineServiceManager().getService(LINE_ID) != null, "mode=" + mode);
            check("reload-" + reloadRound + "-no-thread-errors", countForbidden() == 0, "mode=" + mode);
        } catch (Throwable t) {
            fail("after-reload-" + reloadRound, t);
        }
        scheduleGlobal(this::reloadRound, 40L);
    }

    private void finish() {
        try {
            if (railway != null && railway.isEnabled()) {
                railway.getLineServiceManager().stopService(LINE_ID);
                railway.getLineManager().deleteLine(LINE_ID);
                railway.getStopManager().deleteStop(STOP_A);
                railway.getStopManager().deleteStop(STOP_B);
            }
            int forbidden = countForbidden();
            check("final-forbidden-log-patterns", forbidden == 0, forbidden + " matches");
            row("acceptance-failures", String.valueOf(failures), failures == 0 ? "PASS" : "FAIL");
        } catch (Throwable t) {
            fail("finish", t);
        } finally {
            if (csv != null) csv.close();
            getLogger().info(PREFIX + "complete failures=" + failures);
            try {
                Bukkit.getServer().shutdown();
            } catch (Throwable t) {
                getLogger().severe(PREFIX + "shutdown failed: " + t);
            }
        }
    }

    private int countForbidden() {
        File log = new File(getDataFolder().getParentFile().getParentFile(), "logs/latest.log");
        if (!log.isFile()) return 0;
        int matches = 0;
        try {
            for (String line : java.nio.file.Files.readAllLines(log.toPath())) {
                for (String pattern : FORBIDDEN) {
                    if (line.contains(pattern)) {
                        matches++;
                        getLogger().warning(PREFIX + "forbidden log line: " + line);
                        break;
                    }
                }
            }
        } catch (Exception ex) {
            getLogger().warning(PREFIX + "cannot scan log: " + ex);
            return -1;
        }
        return matches;
    }

    private void check(String name, boolean success, String detail) {
        if (!success) failures++;
        row(name, detail, success ? "PASS" : "FAIL");
        getLogger().info(PREFIX + (success ? "PASS " : "FAIL ") + name + " (" + detail + ")");
    }

    private void fail(String name, Throwable error) {
        failures++;
        row(name, String.valueOf(error), "FAIL");
        getLogger().severe(PREFIX + "FAIL " + name + ": " + error);
    }

    private void row(String name, String detail, String result) {
        if (csv == null) return;
        csv.println(escape(name) + "," + escape(detail) + "," + escape(result));
    }

    private static String round(double value) {
        return String.valueOf(Math.round(value * 1000.0) / 1000.0);
    }

    private static String escape(String value) {
        return '"' + String.valueOf(value).replace("\"", "'") + '"';
    }

    private void scheduleGlobal(Runnable task, long delayTicks) {
        try {
            Object scheduler = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
            Class<?> schedulerType = Class.forName("io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler");
            Method runDelayed = schedulerType.getMethod("runDelayed", Plugin.class, Consumer.class, long.class);
            Consumer<Object> consumer = ignored -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    fail("scheduled-global-task", t);
                    finish();
                }
            };
            scheduledTasks.add(runDelayed.invoke(scheduler, this, consumer, delayTicks));
        } catch (Throwable t) {
            fail("schedule-global", t);
            finish();
        }
    }

    private void scheduleRegion(Location location, Runnable task) {
        try {
            Object scheduler = Bukkit.class.getMethod("getRegionScheduler").invoke(null);
            Class<?> schedulerType = Class.forName("io.papermc.paper.threadedregions.scheduler.RegionScheduler");
            Method run = schedulerType.getMethod("run", Plugin.class, Location.class, Consumer.class);
            Consumer<Object> consumer = ignored -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    fail("scheduled-region-task", t);
                    finish();
                }
            };
            scheduledTasks.add(run.invoke(scheduler, this, location, consumer));
        } catch (Throwable t) {
            fail("schedule-region", t);
            finish();
        }
    }

    /** Runs on the entity's current owning region thread (survives cross-world transfers). */
    private void scheduleEntity(Entity entity, Runnable task) {
        try {
            Object scheduler = Class.forName("org.bukkit.entity.Entity")
                .getMethod("getScheduler").invoke(entity);
            Class<?> schedulerType =
                Class.forName("io.papermc.paper.threadedregions.scheduler.EntityScheduler");
            Method runDelayed = schedulerType.getMethod("runDelayed", Plugin.class,
                Consumer.class, Runnable.class, long.class);
            Consumer<Object> consumer = ignored -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    fail("scheduled-entity-task", t);
                    finish();
                }
            };
            scheduledTasks.add(runDelayed.invoke(scheduler, this, consumer, null, 1L));
        } catch (Throwable t) {
            fail("schedule-entity", t);
            finish();
        }
    }
}

