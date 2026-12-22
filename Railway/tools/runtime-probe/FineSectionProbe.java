package org.cubexmc.railwayprobe;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Minecart;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.Line;
import org.cubexmc.metro.model.PriceRule;
import org.cubexmc.metro.model.RoutePoint;
import org.cubexmc.metro.model.Stop;
import org.cubexmc.metro.service.BlockSectionManager;
import org.cubexmc.metro.service.LineService;
import org.cubexmc.metro.service.PluginChunkTickets;
import org.cubexmc.metro.service.strategy.GlobalDispatchStrategy;
import org.cubexmc.metro.train.TrainInstance;

import java.io.File;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * RW-R07 Paper evidence: fine-grained recorded-route section keys and real heartbeat
 * parallel/conflict behaviour of two four-car services.
 *
 * <p>Test-only fixture. It touches only its own disposable void world and in-memory
 * {@code __rw_probe_ror7_*} lines/stops; nothing is written to lines.yml/stops.yml and no
 * config key is changed. Run with {@code rwprobesections} or via autorun.</p>
 */
final class FineSectionProbe {
    private static final String WORLD_NAME = "railway_probe_ror7_20261017";
    private static final int TRACK_FROM = -64;
    private static final int TRACK_TO = 64;
    private static final int RAIL_Y = 64;
    private static final double CART_Y = 64.0625;
    private static final int CARS = 4;
    private static final int HEADWAY_SECONDS = 120;
    private static final int DWELL_TICKS = 40;
    private static final double SPEED = 0.4;

    private static final int STAGE_PARALLEL = 1;
    private static final int STAGE_SHARED = 2;
    private static final int STAGE_FALLBACK = 3;
    private static final int STAGE_FINAL = 4;

    private final JavaPlugin probe;
    private final Metro railway;
    private World world;
    private PrintWriter report;
    private BukkitRunnable timer;
    private boolean running;
    private int failures;
    private int ticks;
    private int stage;
    private int stageTicks;
    private int phase;
    private String currentCase = "setup";
    private final Map<String, Line> lines = new LinkedHashMap<>();
    private final Map<String, LineService> services = new LinkedHashMap<>();
    private final List<String> tempIds = new ArrayList<>();

    private Set<String> keysA;
    private Set<String> keysB;
    private Set<String> keysC;
    private Set<String> keysD;
    private int sectionKeysObserved;

    private int parallelMovingBoth;
    private int parallelOccMax;
    private double parallelDispA;
    private double parallelDispB;

    private int sharedConflictTicks;
    private int sharedBothMovingTicks;
    private String sharedWinner = "";
    private double sharedDispC;
    private double sharedDispD;

    private int fallbackBlockedTicks;
    private int fallbackMaxConcurrent;
    private boolean fallbackLoserManual;
    private double fallbackDispWinner;
    private double fallbackDispLoser;

    FineSectionProbe(JavaPlugin probe, Metro railway) {
        this.probe = probe;
        this.railway = railway;
    }

    boolean isRunning() {
        return running;
    }

    void start() {
        if (running) return;
        running = true;
        failures = 0;
        ticks = 0;
        stage = 0;
        stageTicks = 0;
        phase = 0;
        probe.getDataFolder().mkdirs();
        try {
            report = new PrintWriter(new File(probe.getDataFolder(), "section-parallel-paper-26.1.2.csv"), StandardCharsets.UTF_8);
            report.println("case,ticks,section-keys,wildcard-keys,moving-both-ticks,a-displacement,b-displacement,conflict-ticks,spawns,occupancy-after,entities-after,result,detail");
            report.flush();
            setupWorld();
            setupLines();
            directCases();
            startParallelStage();
            timer = new BukkitRunnable() {
                @Override
                public void run() {
                    tick();
                }
            };
            timer.runTaskTimer(probe, 1L, 1L);
        } catch (Exception ex) {
            fail(ex);
        }
    }

    // --------------------------------------------------------------- set-up

    private void setupWorld() {
        world = ProbeSupport.createVoidWorld(WORLD_NAME);
        ProbeSupport.clearEntities(world);
        ProbeSupport.makeTrack(probe, world, RAIL_Y, 0, TRACK_FROM, TRACK_TO);
        ProbeSupport.makeTrack(probe, world, RAIL_Y, 40, TRACK_FROM, TRACK_TO);
        ProbeSupport.makeTrack(probe, world, RAIL_Y, 80, TRACK_FROM, TRACK_TO);
        for (int chunkX = TRACK_FROM >> 4; chunkX <= TRACK_TO >> 4; chunkX++) {
            world.addPluginChunkTicket(chunkX, 0, probe);
            world.addPluginChunkTicket(chunkX, 40 >> 4, probe);
            world.addPluginChunkTicket(chunkX, 80 >> 4, probe);
        }
        probe.getLogger().info("[FineSectionProbe] world=" + world.getName()
            + " tickets=" + ProbeSupport.railwayTicketChunksInRegion(world, probe, -5, 5, 0, 6));
    }

    private void setupLines() throws Exception {
        // A/B: same world, two physically separate straight tracks. Full recorded routes.
        defineLine("a", "__rw_probe_ror7_a", -40.5, 0, -90f, 40.5, 0, 0f,
            ProbeSupport.straightRoute(world, -40.5, 40.5, CART_Y, 0), TrainControlMode.KINEMATIC);
        defineLine("b", "__rw_probe_ror7_b", -40.5, 40, -90f, 40.5, 40, 0f,
            ProbeSupport.straightRoute(world, -40.5, 40.5, CART_Y, 40), TrainControlMode.KINEMATIC);
        // C/D: same physical track, overlapping middle section, opposite directions.
        defineLine("c", "__rw_probe_ror7_c", -50.5, 80, -90f, 20.5, 80, 0f,
            ProbeSupport.straightRoute(world, -50.5, 20.5, CART_Y, 80), TrainControlMode.REACTIVE);
        defineLine("d", "__rw_probe_ror7_d", 50.5, 80, 90f, -20.5, 80, 0f,
            ProbeSupport.straightRoute(world, 50.5, -20.5, CART_Y, 80), TrainControlMode.REACTIVE);
        // N1/N2: no recorded route at all -> conservative per-world wildcard fallback.
        defineLine("n1", "__rw_probe_ror7_n1", -40.5, 0, -90f, 40.5, 0, 0f, null, TrainControlMode.KINEMATIC);
        defineLine("n2", "__rw_probe_ror7_n2", -40.5, 40, -90f, 40.5, 40, 0f, null, TrainControlMode.KINEMATIC);
        // Tolerance fixtures: stops are deliberately not on the route points.
        defineLine("tol15", "__rw_probe_ror7_tol15", 0.5, 240, -90f, 40.5, 240, 0f,
            ProbeSupport.straightRoute(world, 0.5, 40.5, CART_Y, 241.5), null);
        defineLine("tol20", "__rw_probe_ror7_tol20", 0.5, 260, -90f, 40.5, 260, 0f,
            ProbeSupport.straightRoute(world, 0.5, 40.5, CART_Y, 262.0), null);
        defineLine("tol30", "__rw_probe_ror7_tol30", 0.5, 280, -90f, 40.5, 280, 0f,
            ProbeSupport.straightRoute(world, 0.5, 40.5, CART_Y, 283.0), null);
        defineLine("single", "__rw_probe_ror7_single", 0.5, 300, -90f, 40.5, 300, 0f, null, null);
        lines.get("single").setRoutePoints(List.of(ProbeSupport.route(world, 0.5, CART_Y, 300)));
    }

    private void defineLine(String suffix, String lineId, double x0, double z0, float yaw0,
                            double x1, double z1, float yaw1, List<RoutePoint> route,
                            TrainControlMode mode) throws Exception {
        String stop0 = lineId + "_0";
        String stop1 = lineId + "_1";
        Stop first = new Stop(stop0, stop0);
        first.setStopPointLocation(new Location(world, x0, CART_Y, z0));
        first.setLaunchYaw(yaw0);
        first.setCorner1(new Location(world, x0 - 2, 63, z0 - 2));
        first.setCorner2(new Location(world, x0 + 2, 68, z0 + 2));
        Stop second = new Stop(stop1, stop1);
        second.setStopPointLocation(new Location(world, x1, CART_Y, z1));
        second.setLaunchYaw(yaw1);
        second.setCorner1(new Location(world, x1 - 2, 63, z1 - 2));
        second.setCorner2(new Location(world, x1 + 2, 68, z1 + 2));
        stops().put(stop0, first);
        stops().put(stop1, second);
        Line line = new Line(lineId, lineId);
        line.setWorldName(world.getName());
        line.setMaxSpeed(SPEED);
        line.setEntityType("MINECART");
        line.setTrainCars(CARS);
        line.setDwellTicks(DWELL_TICKS);
        line.setHeadwaySeconds(HEADWAY_SECONDS);
        line.setServiceEnabled(mode != null);
        if (mode != null) line.setControlMode(mode);
        line.setPriceRule(new PriceRule(PriceRule.PricingMode.INTERVAL, 0.0));
        line.addStop(stop0, -1);
        line.addStop(stop1, -1);
        if (route != null) line.setRoutePoints(route);
        lineMap().put(lineId, line);
        tempIds.add(lineId);
        tempIds.add(stop0);
        tempIds.add(stop1);
        lines.put(suffix, line);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Line> lineMap() throws Exception {
        Field field = railway.getLineManager().getClass().getDeclaredField("lines");
        field.setAccessible(true);
        return (Map<String, Line>) field.get(railway.getLineManager());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Stop> stops() throws Exception {
        Field field = railway.getStopManager().getClass().getDeclaredField("stops");
        field.setAccessible(true);
        return (Map<String, Stop>) field.get(railway.getStopManager());
    }

    private LineService scratch(String suffix) {
        Line line = lines.get(suffix);
        return new LineService(railway, railway.getLineServiceManager(), line.getId(),
            HEADWAY_SECONDS, DWELL_TICKS, CARS, new GlobalDispatchStrategy());
    }

    private Set<String> sectionKeys(String suffix) {
        Line line = lines.get(suffix);
        String from = line.getOrderedStopIds().get(0);
        String to = line.getOrderedStopIds().get(1);
        return scratch(suffix).sectionTrackKeys(from, to);
    }

    // ----------------------------------------------------------- direct cases

    private interface DirectBody {
        DirectResult run() throws Exception;
    }

    private static final class DirectResult {
        final int keys;
        final int wildcards;
        final String detail;

        DirectResult(int keys, int wildcards, String detail) {
            this.keys = keys;
            this.wildcards = wildcards;
            this.detail = detail;
        }
    }

    private void directCases() {
        keysA = sectionKeys("a");
        keysB = sectionKeys("b");
        keysC = sectionKeys("c");
        keysD = sectionKeys("d");

        runDirect("direct-recorded-route-A", () -> {
            ProbeSupport.check(!keysA.isEmpty(), "A section produced no keys");
            ProbeSupport.check(!ProbeSupport.hasWildcard(keysA), "A recorded route fell back to wildcard: " + ProbeSupport.describeKeys(keysA, 5));
            ProbeSupport.check(keysA.size() == 82, "A per-block key count " + keysA.size() + " != 82");
            String prefix = "track:" + world.getName() + ":";
            for (String key : keysA) {
                ProbeSupport.check(key.startsWith(prefix) && key.endsWith(",64,0"), "A key not per-block on z=0: " + key);
            }
            ProbeSupport.check(keysA.contains("track:" + world.getName() + ":-41,64,0"), "A missing start block");
            ProbeSupport.check(keysA.contains("track:" + world.getName() + ":40,64,0"), "A missing end block");
            return new DirectResult(keysA.size(), 0, "blocks x=-41..40 z=0 y=64; stops exactly on route endpoints");
        });

        runDirect("direct-recorded-route-B", () -> {
            ProbeSupport.check(!ProbeSupport.hasWildcard(keysB), "B recorded route fell back to wildcard");
            ProbeSupport.check(keysB.size() == 82, "B per-block key count " + keysB.size() + " != 82");
            for (String key : keysB) {
                ProbeSupport.check(key.endsWith(",64,40"), "B key not on z=40: " + key);
            }
            return new DirectResult(keysB.size(), 0, "blocks x=-41..40 z=40 y=64");
        });

        runDirect("direct-disjoint-recorded-lines", () -> {
            boolean disjoint = Collections.disjoint(keysA, keysB);
            ProbeSupport.check(disjoint, "two physically separate tracks share section keys");
            return new DirectResult(keysA.size() + keysB.size(), 0, "A/B intersection="
                + intersect(keysA, keysB).size() + "; same world different physical track");
        });

        runDirect("direct-shared-track-overlap-C-D", () -> {
            Set<String> intersection = intersect(keysC, keysD);
            ProbeSupport.check(keysC.size() == 72, "C key count " + keysC.size() + " != 72");
            ProbeSupport.check(keysD.size() == 72, "D key count " + keysD.size() + " != 72");
            ProbeSupport.check(intersection.size() == 42, "C/D overlapping key count " + intersection.size() + " != 42");
            return new DirectResult(Math.max(keysC.size(), keysD.size()), 0, "C/D keys=" + keysC.size() + "/" + keysD.size()
                + " overlap=" + intersection.size() + " (blocks x=-21..20 on shared middle track)");
        });

        runDirect("direct-no-route-wildcard-N1", () -> {
            Set<String> keys = sectionKeys("n1");
            ProbeSupport.check(keys.size() == 1, "no-route fallback key count " + keys.size() + " != 1");
            ProbeSupport.check(keys.contains("track:" + world.getName() + ":*"), "no-route fallback is not the world wildcard: " + keys);
            return new DirectResult(1, 1, "exact fallback " + keys.iterator().next());
        });

        runDirect("direct-tolerance-1.5-blocks", () -> {
            Set<String> keys = sectionKeys("tol15");
            ProbeSupport.check(!ProbeSupport.hasWildcard(keys), "1.5-block stop/route mismatch fell back to wildcard");
            int onRoute = 0;
            int onStop = 0;
            for (String key : keys) {
                if (key.endsWith(",64,241")) onRoute++;
                else if (key.endsWith(",64,240")) onStop++;
                else throw new IllegalStateException("tol15 unexpected key " + key);
            }
            ProbeSupport.check(onRoute == 41, "tol15 recorded-track key count " + onRoute + " != 41");
            ProbeSupport.check(onStop == 2, "tol15 explicit stop-block key count " + onStop + " != 2");
            return new DirectResult(keys.size(), 0,
                "distanceSquared=2.25 <= 4.0 stays fine-grained: " + onRoute + " recorded-track + " + onStop + " stop blocks");
        });

        runDirect("direct-tolerance-2.0-blocks-boundary", () -> {
            Set<String> keys = sectionKeys("tol20");
            ProbeSupport.check(!ProbeSupport.hasWildcard(keys), "2.0-block mismatch fell back to wildcard (threshold is distanceSquared 4.0)");
            int onRoute = 0;
            for (String key : keys) if (key.endsWith(",64,262")) onRoute++;
            ProbeSupport.check(onRoute == 41, "tol20 recorded-track key count " + onRoute + " != 41");
            return new DirectResult(keys.size(), 0, "distanceSquared=4.0 inclusive boundary stays fine-grained");
        });

        runDirect("direct-tolerance-3.0-blocks-fallback", () -> {
            Set<String> keys = sectionKeys("tol30");
            ProbeSupport.check(keys.size() == 1 && keys.contains("track:" + world.getName() + ":*"),
                "3.0-block mismatch did not fall back: " + keys);
            return new DirectResult(1, 1, "distanceSquared=9.0 > 4.0 falls back to world wildcard");
        });

        runDirect("direct-single-route-point-fallback", () -> {
            Set<String> keys = sectionKeys("single");
            ProbeSupport.check(keys.size() == 1 && ProbeSupport.hasWildcard(keys), "single route point did not fall back: " + keys);
            return new DirectResult(1, 1, "route points size < 2 -> world wildcard");
        });

        runDirect("direct-section-ownership", () -> {
            BlockSectionManager manager = new BlockSectionManager();
            UUID ownerA = UUID.randomUUID();
            UUID ownerB = UUID.randomUUID();
            ProbeSupport.check(manager.tryEnter("probe:owner-a", ownerA, keysA), "owner A could not enter free disjoint section");
            ProbeSupport.check(manager.tryEnter("probe:owner-b", ownerB, keysB), "owner B could not enter disjoint section in parallel");
            ProbeSupport.check(ProbeSupport.occupancy(manager) == 2, "two disjoint owners not both occupied");
            ProbeSupport.check(!manager.tryEnter("probe:owner-b-overlap", ownerB, keysA), "overlapping keys were accepted for a second owner");
            ProbeSupport.check(manager.tryEnter("probe:owner-a", ownerA, keysA), "same owner re-enter was rejected");
            manager.leave("probe:owner-a", ownerB);
            ProbeSupport.check(manager.isOccupied("probe:owner-a"), "a different owner released another owner's section");
            manager.leave("probe:owner-b", ownerA);
            ProbeSupport.check(manager.isOccupied("probe:owner-b"), "a different owner released another owner's section");
            manager.leave("probe:owner-a", ownerA);
            ProbeSupport.check(!manager.isOccupied("probe:owner-a"), "owner could not release its own section");
            ProbeSupport.check(manager.tryEnter("probe:freed", ownerB, keysA), "freed section was not reusable by another owner");
            manager.leave("probe:freed", ownerB);
            manager.leave("probe:owner-b", ownerB);
            ProbeSupport.check(ProbeSupport.occupancy(manager) == 0, "isolated manager leaked reservations");
            return new DirectResult(keysA.size() + keysB.size(), 0,
                "two disjoint owners parallel; overlap rejected; wrong-owner leave ignored; own leave frees");
        });

        runDirect("direct-wildcard-serialisation", () -> {
            BlockSectionManager manager = new BlockSectionManager();
            UUID mappedOwner = UUID.randomUUID();
            UUID wildcardOwner = UUID.randomUUID();
            Set<String> wildcard = Set.of("track:" + world.getName() + ":*");
            ProbeSupport.check(manager.tryEnter("probe:mapped", mappedOwner, keysA), "mapped line could not enter free section");
            ProbeSupport.check(!manager.tryEnter("probe:unrecorded", wildcardOwner, wildcard),
                "no-route wildcard did not conflict with a fine-grained mapped line");
            manager.leave("probe:mapped", mappedOwner);
            ProbeSupport.check(manager.tryEnter("probe:unrecorded", wildcardOwner, wildcard), "wildcard could not enter after release");
            ProbeSupport.check(!manager.tryEnter("probe:mapped2", mappedOwner, keysB), "fine-grained line did not conflict with wildcard");
            ProbeSupport.check(manager.tryEnter("probe:other-world", mappedOwner, Set.of("track:some_other_world:1,64,0")),
                "wildcard incorrectly crossed worlds");
            manager.leave("probe:unrecorded", wildcardOwner);
            manager.leave("probe:other-world", mappedOwner);
            ProbeSupport.check(ProbeSupport.occupancy(manager) == 0, "wildcard manager leaked reservations");
            return new DirectResult(1, 1, "track:world:* serialises the whole world in both directions; other worlds stay free");
        });

        runDirect("direct-live-manager-clean-before-heartbeat", () -> {
            int occupancy = ProbeSupport.occupancyForWorld(manager(), world.getName());
            ProbeSupport.check(occupancy == 0, "live BlockSectionManager already holds probe-world keys: " + occupancy);
            return new DirectResult(0, 0, "live manager probe-world occupancy=0 before service heartbeat scenarios");
        });
    }

    private void runDirect(String name, DirectBody body) {
        currentCase = name;
        try {
            DirectResult result = body.run();
            emitRow(name, 0, result.keys, result.wildcards, 0, 0, 0, 0, 0,
                ProbeSupport.occupancyForWorld(manager(), world.getName()), ProbeSupport.nonPlayerEntities(world), true, result.detail);
        } catch (Exception ex) {
            failures++;
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[FineSectionProbe] " + name + " FAILED", ex);
            try {
                emitRow(name, 0, 0, 0, 0, 0, 0, 0, 0,
                    ProbeSupport.occupancyForWorld(manager(), world.getName()), ProbeSupport.nonPlayerEntities(world), false, ex.getMessage());
            } catch (Exception ignored) {
                // reporting failure is already counted
            }
        }
    }

    private static Set<String> intersect(Set<String> first, Set<String> second) {
        Set<String> result = new HashSet<>(first);
        result.retainAll(second);
        return result;
    }

    private BlockSectionManager manager() {
        return railway.getLineServiceManager().getBlockSectionManager();
    }

    // ------------------------------------------------- real heartbeat: parallel

    private void startParallelStage() throws Exception {
        stage = STAGE_PARALLEL;
        currentCase = "heartbeat-parallel-4car";
        stageTicks = 0;
        phase = 0;
        parallelMovingBoth = 0;
        parallelOccMax = 0;
        parallelDispA = 0;
        parallelDispB = 0;
        startService("a");
        startService("b");
        probe.getLogger().info("[FineSectionProbe] parallel stage started A/B recorded-route services");
    }

    private void startService(String suffix) {
        Line line = lines.get(suffix);
        LineService service = new LineService(railway, railway.getLineServiceManager(), line.getId(),
            HEADWAY_SECONDS, DWELL_TICKS, CARS, new GlobalDispatchStrategy());
        railway.getLineServiceManager().registerService(line.getId(), service);
        services.put(suffix, service);
    }

    private void tickParallel() throws Exception {
        stageTicks++;
        LineService a = services.get("a");
        LineService b = services.get("b");
        ProbeSupport.check(a != null && b != null, "parallel services missing");
        if (phase == 0) {
            if (a.getActiveTrains().size() >= 1 && b.getActiveTrains().size() >= 1) {
                TrainInstance trainA = a.getActiveTrains().get(0);
                TrainInstance trainB = b.getActiveTrains().get(0);
                ProbeSupport.check(trainA.getConsist().getCars().size() == CARS, "A consist cars " + trainA.getConsist().getCars().size());
                ProbeSupport.check(trainB.getConsist().getCars().size() == CARS, "B consist cars " + trainB.getConsist().getCars().size());
                phase = 1;
                probe.getLogger().info("[FineSectionProbe] parallel both four-car consists spawned at ticks=" + stageTicks);
            } else if (stageTicks > 200) {
                throw new IllegalStateException("parallel spawn timeout spawns=" + a.getTotalSpawns() + "/" + b.getTotalSpawns());
            }
            return;
        }
        int activeA = a.getActiveTrains().size();
        int activeB = b.getActiveTrains().size();
        if (activeA > 0 && activeB > 0) {
            TrainInstance trainA = a.getActiveTrains().get(0);
            TrainInstance trainB = b.getActiveTrains().get(0);
            boolean movingA = trainA.isMoving();
            boolean movingB = trainB.isMoving();
            if (movingA && movingB) {
                parallelMovingBoth++;
                int occupancy = ProbeSupport.occupancyForWorld(manager(), world.getName());
                parallelOccMax = Math.max(parallelOccMax, occupancy);
                int keysNowA = ProbeSupport.reservedKeysForWorld(manager(), world.getName()).size();
                sectionKeysObserved = Math.max(sectionKeysObserved, keysNowA);
                ProbeSupport.check(occupancy >= 2, "both trains moving but only " + occupancy + " probe-world reservation(s)");
                Set<String> union = ProbeSupport.reservedKeysForWorld(manager(), world.getName());
                ProbeSupport.check(!ProbeSupport.hasWildcard(union), "heartbeat parallel used wildcard keys");
            }
            parallelDispA = Math.max(parallelDispA, displacement(trainA, "a"));
            parallelDispB = Math.max(parallelDispB, displacement(trainB, "b"));
        }
        if (activeA == 0 && activeB == 0) {
            ProbeSupport.check(parallelMovingBoth >= 60, "both trains moved together for only " + parallelMovingBoth + " ticks");
            ProbeSupport.check(parallelDispA >= 40.0, "A actual displacement " + parallelDispA);
            ProbeSupport.check(parallelDispB >= 40.0, "B actual displacement " + parallelDispB);
            ProbeSupport.check(a.getTotalSpawns() == 1 && b.getTotalSpawns() == 1,
                "spawn counts " + a.getTotalSpawns() + "/" + b.getTotalSpawns());
            ProbeSupport.check(ProbeSupport.occupancyForWorld(manager(), world.getName()) == 0, "reservations leaked after parallel journeys");
            ProbeSupport.check(ProbeSupport.nonPlayerEntities(world) == 0, "entities leaked after parallel journeys: " + ProbeSupport.nonPlayerEntities(world));
            emitRow("heartbeat-parallel-4car", stageTicks, sectionKeysObserved, 0, parallelMovingBoth,
                ProbeSupport.round3(parallelDispA), ProbeSupport.round3(parallelDispB), 0,
                a.getTotalSpawns() + b.getTotalSpawns(), 0, 0, true,
                "two disjoint recorded tracks; both four-car consists moved in the same ticks; max probe-world reservations="
                    + parallelOccMax);
            stopService("a");
            stopService("b");
            startSharedStage();
        } else if (stageTicks > 900) {
            throw new IllegalStateException("parallel journeys did not both finish, active=" + activeA + "/" + activeB);
        }
    }

    private double displacement(TrainInstance train, String suffix) {
        Minecart lead = train.getConsist().getLeadCar();
        if (lead == null || lead.isDead()) return 0;
        double start = "a".equals(suffix) ? -40.5 : "b".equals(suffix) ? -40.5 : 0;
        return Math.abs(lead.getLocation().getX() - start);
    }

    // ---------------------------------------------------- real heartbeat: shared

    private void startSharedStage() throws Exception {
        stage = STAGE_SHARED;
        currentCase = "heartbeat-shared-conflict-4car";
        stageTicks = 0;
        phase = 0;
        sharedConflictTicks = 0;
        sharedBothMovingTicks = 0;
        sharedWinner = "";
        sharedDispC = 0;
        sharedDispD = 0;
        sectionKeysObserved = 0;
        startService("c");
        startService("d");
        probe.getLogger().info("[FineSectionProbe] shared stage started C/D overlapping recorded-route services");
    }

    private void tickShared() throws Exception {
        stageTicks++;
        LineService c = services.get("c");
        LineService d = services.get("d");
        ProbeSupport.check(c != null && d != null, "shared services missing");
        if (phase == 0) {
            if (c.getActiveTrains().size() >= 1 && d.getActiveTrains().size() >= 1) {
                ProbeSupport.check(c.getActiveTrains().get(0).getConsist().getCars().size() == CARS, "C consist cars");
                ProbeSupport.check(d.getActiveTrains().get(0).getConsist().getCars().size() == CARS, "D consist cars");
                phase = 1;
                probe.getLogger().info("[FineSectionProbe] shared both four-car consists spawned at ticks=" + stageTicks);
            } else if (stageTicks > 200) {
                throw new IllegalStateException("shared spawn timeout spawns=" + c.getTotalSpawns() + "/" + d.getTotalSpawns());
            }
            return;
        }
        int activeC = c.getActiveTrains().size();
        int activeD = d.getActiveTrains().size();
        if (activeC > 0) sharedDispC = Math.max(sharedDispC, displacementFrom(sharedDispC, c.getActiveTrains().get(0), -50.5));
        if (activeD > 0) sharedDispD = Math.max(sharedDispD, displacementFrom(sharedDispD, d.getActiveTrains().get(0), 50.5));
        boolean movingC = activeC > 0 && c.getActiveTrains().get(0).isMoving();
        boolean movingD = activeD > 0 && d.getActiveTrains().get(0).isMoving();
        if (movingC && movingD) sharedBothMovingTicks++;
        if (phase == 1) {
            if (movingC && !movingD) {
                sharedWinner = "C";
                phase = 2;
                ProbeSupport.check(d.getActiveTrains().get(0).isWaiting(),
                    "D was neither moving nor waiting while the shared section was held");
                probe.getLogger().info("[FineSectionProbe] shared conflict: C entered first, D waits (ticks=" + stageTicks + ")");
            } else if (movingD && !movingC) {
                sharedWinner = "D";
                phase = 2;
                ProbeSupport.check(c.getActiveTrains().get(0).isWaiting(),
                    "C was neither moving nor waiting while the shared section was held");
                probe.getLogger().info("[FineSectionProbe] shared conflict: D entered first, C waits (ticks=" + stageTicks + ")");
            }
            return;
        }
        if (phase == 2) {
            boolean winnerActive = "C".equals(sharedWinner) ? activeC > 0 : activeD > 0;
            TrainInstance loserTrain = null;
            if ("C".equals(sharedWinner)) {
                if (activeD > 0) loserTrain = d.getActiveTrains().get(0);
            } else if (activeC > 0) {
                loserTrain = c.getActiveTrains().get(0);
            }
            if (winnerActive && loserTrain != null && loserTrain.isWaiting()) sharedConflictTicks++;
            if (activeC == 0 && activeD == 0) {
                ProbeSupport.check(sharedConflictTicks >= 100,
                    "blocked departure lasted only " + sharedConflictTicks + " ticks");
                ProbeSupport.check(sharedBothMovingTicks == 0,
                    "both shared-track trains moved at the same time for " + sharedBothMovingTicks + " ticks");
                ProbeSupport.check(sharedDispC >= 40.0 && sharedDispD >= 40.0,
                    "actual displacements C=" + sharedDispC + " D=" + sharedDispD);
                ProbeSupport.check(c.getTotalSpawns() == 1 && d.getTotalSpawns() == 1,
                    "spawn counts " + c.getTotalSpawns() + "/" + d.getTotalSpawns());
                ProbeSupport.check(ProbeSupport.occupancyForWorld(manager(), world.getName()) == 0,
                    "reservations leaked after shared journeys");
                ProbeSupport.check(ProbeSupport.nonPlayerEntities(world) == 0, "entities leaked after shared journeys");
                emitRow("heartbeat-shared-conflict-4car", stageTicks, keysC.size(), 0, 0,
                    ProbeSupport.round3(sharedDispC), ProbeSupport.round3(sharedDispD), sharedConflictTicks,
                    c.getTotalSpawns() + d.getTotalSpawns(), 0, 0, true,
                    "winner=" + sharedWinner + "; overlapping C/D keys=" + intersect(keysC, keysD).size()
                        + "; loser stayed WAITING until winner finished, then completed its own terminal journey");
                stopService("c");
                stopService("d");
                startFallbackStage();
            } else if (stageTicks > 1400) {
                throw new IllegalStateException("shared journeys did not finish, active=" + activeC + "/" + activeD);
            }
        }
    }

    private double displacementFrom(double current, TrainInstance train, double startX) {
        Minecart lead = train.getConsist().getLeadCar();
        if (lead == null || lead.isDead()) return current;
        return Math.max(current, Math.abs(lead.getLocation().getX() - startX));
    }

    // ----------------------------------------------- real heartbeat: fallback

    private void startFallbackStage() throws Exception {
        stage = STAGE_FALLBACK;
        currentCase = "heartbeat-fallback-serialize-4car";
        stageTicks = 0;
        phase = 0;
        fallbackBlockedTicks = 0;
        fallbackMaxConcurrent = 0;
        fallbackLoserManual = false;
        fallbackDispWinner = 0;
        fallbackDispLoser = 0;
        fallbackWinnerService = null;
        fallbackLoserService = null;
        sectionKeysObserved = 1;
        startService("n1");
        startService("n2");
        probe.getLogger().info("[FineSectionProbe] no-route fallback stage started N1/N2 wildcard services");
    }

    private LineService fallbackWinnerService;
    private LineService fallbackLoserService;

    private void tickFallback() throws Exception {
        stageTicks++;
        if (phase == 0) {
            LineService n1 = services.get("n1");
            LineService n2 = services.get("n2");
            ProbeSupport.check(n1 != null && n2 != null, "fallback services missing during spawn phase");
            int active = n1.getActiveTrains().size() + n2.getActiveTrains().size();
            fallbackMaxConcurrent = Math.max(fallbackMaxConcurrent, active);
            if (n1.getTotalSpawns() + n2.getTotalSpawns() >= 1) {
                phase = 1;
                fallbackWinner = n1.getTotalSpawns() > 0 ? "n1" : "n2";
                fallbackLoser = "n1".equals(fallbackWinner) ? "n2" : "n1";
                fallbackWinnerService = services.get(fallbackWinner);
                fallbackLoserService = services.get(fallbackLoser);
                ProbeSupport.check(fallbackWinnerService != null && fallbackLoserService != null, "fallback service lookup failed");
                ProbeSupport.check(fallbackLoserService.getTotalSpawns() == 0,
                    "both no-route lines spawned physical trains while the world wildcard was held");
                probe.getLogger().info("[FineSectionProbe] fallback spawn serialised: winner=" + fallbackWinner + " loser-spawns=0");
            } else if (stageTicks > 100) {
                throw new IllegalStateException("fallback no service spawned");
            }
            return;
        }
        if (phase == 1) {
            LineService winner = fallbackWinnerService;
            LineService loser = fallbackLoserService;
            ProbeSupport.check(winner != null && loser != null, "fallback services missing in monitoring phase");
            int active = winner.getActiveTrains().size() + loser.getActiveTrains().size();
            fallbackMaxConcurrent = Math.max(fallbackMaxConcurrent, active);
            if (!winner.getActiveTrains().isEmpty()) {
                fallbackDispWinner = Math.max(fallbackDispWinner,
                    displacementFrom(fallbackDispWinner, winner.getActiveTrains().get(0), -40.5));
                if (loser.getTotalSpawns() == 0) fallbackBlockedTicks++;
            }
            if (winner.getActiveTrains().isEmpty()) {
                ProbeSupport.check(fallbackMaxConcurrent == 1,
                    "wildcard fallback allowed " + fallbackMaxConcurrent + " concurrent trains");
                ProbeSupport.check(loser.getTotalSpawns() == 0, "loser spawned while wildcard held: " + loser.getTotalSpawns());
                stopService(fallbackWinner);
                phase = 2;
            }
            return;
        }
        if (phase == 2) {
            ProbeSupport.check(fallbackLoserService != null, "fallback loser service missing before manual spawn");
            ProbeSupport.check(ProbeSupport.occupancyForWorld(manager(), world.getName()) == 0,
                "winner wildcard reservation was not released before the loser spawn attempt");
            fallbackLoserService.spawnTrain(Bukkit.getCurrentTick());
            fallbackLoserManual = true;
            phase = 3;
            return;
        }
        if (phase == 3) {
            ProbeSupport.check(fallbackLoserService != null, "fallback loser service missing after manual spawn");
            if (!fallbackLoserService.getActiveTrains().isEmpty()) {
                phase = 4;
                probe.getLogger().info("[FineSectionProbe] fallback manual spawn after release succeeded");
            } else if (stageTicks > 120) {
                throw new IllegalStateException("fallback loser could not spawn after winner released");
            }
            return;
        }
        if (phase == 4) {
            ProbeSupport.check(fallbackLoserService != null, "fallback loser service missing at journey end");
            if (!fallbackLoserService.getActiveTrains().isEmpty()) {
                fallbackDispLoser = Math.max(fallbackDispLoser,
                    displacementFrom(fallbackDispLoser, fallbackLoserService.getActiveTrains().get(0), -40.5));
            }
            if (fallbackLoserService.getActiveTrains().isEmpty()) {
                ProbeSupport.check(fallbackLoserService.getTotalSpawns() == 1, "loser spawn count " + fallbackLoserService.getTotalSpawns());
                ProbeSupport.check(fallbackDispWinner >= 40.0 && fallbackDispLoser >= 40.0,
                    "actual displacements winner=" + fallbackDispWinner + " loser=" + fallbackDispLoser);
                ProbeSupport.check(fallbackLoserService.getTotalSpawns() + (fallbackWinnerService == null ? 0 : fallbackWinnerService.getTotalSpawns()) == 2,
                    "wildcard scenarios did not execute exactly two physical dispatches");
                ProbeSupport.check(ProbeSupport.occupancyForWorld(manager(), world.getName()) == 0,
                    "reservations leaked after fallback journeys");
                ProbeSupport.check(ProbeSupport.nonPlayerEntities(world) == 0, "entities leaked after fallback journeys");
                emitRow("heartbeat-fallback-serialize-4car", stageTicks, 1, 1, 0,
                    ProbeSupport.round3(fallbackDispWinner), ProbeSupport.round3(fallbackDispLoser), fallbackBlockedTicks,
                    2, 0, 0, true,
                    "no-route lines use track:" + world.getName() + ":*; only one physical train existed at a time; winner="
                        + fallbackWinner + "; loser spawned manually after release=" + fallbackLoserManual);
                stopService(fallbackLoser);
                stage = STAGE_FINAL;
                finish();
            } else if (stageTicks > 1400) {
                throw new IllegalStateException("fallback loser journey did not finish");
            }
        }
    }

    private String fallbackWinner = "";
    private String fallbackLoser = "";

    // ------------------------------------------------------------- lifecycle

    private void tick() {
        ticks++;
        try {
            switch (stage) {
                case STAGE_PARALLEL:
                    tickParallel();
                    break;
                case STAGE_SHARED:
                    tickShared();
                    break;
                case STAGE_FALLBACK:
                    tickFallback();
                    break;
                default:
                    break;
            }
        } catch (Exception ex) {
            failStage(ex);
        }
    }

    private void failStage(Exception ex) {
        failures++;
        probe.getLogger().log(java.util.logging.Level.SEVERE, "[FineSectionProbe] " + currentCase + " stage failed", ex);
        try {
            emitRow(currentCase, stageTicks, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, ex.getMessage());
        } catch (Exception ignored) {
            // already counted
        }
        cleanupServices();
        if (stage == STAGE_PARALLEL) {
            try {
                startSharedStage();
            } catch (Exception nested) {
                fail(nested);
            }
        } else if (stage == STAGE_SHARED) {
            try {
                startFallbackStage();
            } catch (Exception nested) {
                fail(nested);
            }
        } else {
            finish();
        }
    }

    private void cleanupServices() {
        for (String suffix : new ArrayList<>(services.keySet())) {
            try {
                stopService(suffix);
            } catch (Exception ex) {
                probe.getLogger().warning("[FineSectionProbe] stop service " + suffix + " failed: " + ex.getMessage());
            }
        }
    }

    private void stopService(String suffix) {
        LineService service = services.remove(suffix);
        if (service != null) {
            railway.getLineServiceManager().stopService(service.getLineId());
        }
    }

    private void emitRow(String name, long elapsed, int keys, int wildcards, int movingBoth,
                         double displacementA, double displacementB, int conflictTicks, long spawns,
                         int occupancyAfter, int entitiesAfter, boolean pass, String extra) {
        if (report == null) return;
        report.println(String.join(",",
            ProbeSupport.sanitize(name),
            Long.toString(elapsed),
            Integer.toString(keys),
            Integer.toString(wildcards),
            Integer.toString(movingBoth),
            Double.toString(displacementA),
            Double.toString(displacementB),
            Integer.toString(conflictTicks),
            Long.toString(spawns),
            Integer.toString(occupancyAfter),
            Integer.toString(entitiesAfter),
            pass ? "PASS" : "FAIL",
            ProbeSupport.detail(extra == null ? "" : extra)));
        report.flush();
    }

    void finish() {
        if (!running) return;
        running = false;
        if (timer != null) timer.cancel();
        cleanupServices();
        try {
            List<String> lineIds = new ArrayList<>();
            for (Line line : lines.values()) lineIds.add(line.getId());
            for (String lineId : lineIds) lineMap().remove(lineId);
            for (String id : tempIds) stops().remove(id);
        } catch (Exception ex) {
            failures++;
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[FineSectionProbe] temporary line cleanup failed", ex);
        }
        tempIds.clear();
        try {
            if (world != null) {
                world.removePluginChunkTickets(probe);
                ProbeSupport.clearEntities(world);
            }
        } catch (Exception ex) {
            probe.getLogger().warning("[FineSectionProbe] world cleanup: " + ex.getMessage());
        }
        try {
            int occupancy = ProbeSupport.occupancyForWorld(manager(), world.getName());
            int entities = ProbeSupport.nonPlayerEntities(world);
            if (occupancy != 0 || entities != 0) failures++;
            emitRow("final-cleanup", ticks, 0, 0, 0, 0, 0, 0, 0, occupancy, entities,
                occupancy == 0 && entities == 0, "temp lines/stops removed from memory; probe chunk tickets released");
            report.println("acceptance-failures," + failures + ",0,0,0,0,0,0,0,0,0,"
                + (failures == 0 ? "PASS" : "FAIL") + ",section-parallel-paper-26.1.2");
            report.close();
            report = null;
            probe.getLogger().info("[FineSectionProbe] complete failures=" + failures
                + " file=" + new File(probe.getDataFolder(), "section-parallel-paper-26.1.2.csv"));
            writeMarker("sections-done.txt", "failures=" + failures);
        } catch (Exception ex) {
            probe.getLogger().log(java.util.logging.Level.SEVERE, "[FineSectionProbe] cannot finalise CSV", ex);
        }
    }

    private void writeMarker(String fileName, String content) {
        try {
            java.nio.file.Files.writeString(new File(probe.getDataFolder(), fileName).toPath(), content + System.lineSeparator());
        } catch (Exception ex) {
            probe.getLogger().warning("[FineSectionProbe] cannot write " + fileName + ": " + ex.getMessage());
        }
    }

    private void fail(Exception ex) {
        failures++;
        probe.getLogger().log(java.util.logging.Level.SEVERE, "[FineSectionProbe] failed", ex);
        finish();
    }
}
