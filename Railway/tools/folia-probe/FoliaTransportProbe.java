package org.cubexmc.railwayprobe;

import org.bukkit.*;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.cubexmc.metro.physics.*;
import org.cubexmc.railway.libs.cubex.scheduler.CubexScheduler;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Exercises the shipped transport classes, independently of Railway's disabled Folia service lifecycle. */
public final class FoliaTransportProbe extends JavaPlugin {
    private CubexScheduler scheduler;
    private World world;
    private World destinationWorld;
    private PrintWriter report;
    private final List<EntityMotionDriver> drivers = new CopyOnWriteArrayList<>();
    private final List<Pig> passengers = new CopyOnWriteArrayList<>();
    private final Set<String> threads = ConcurrentHashMap.newKeySet();
    private final Set<Integer> ticketChunks = ConcurrentHashMap.newKeySet();
    private final AtomicInteger failures = new AtomicInteger();

    @Override public void onEnable() {
        scheduler = CubexScheduler.create(this);
        world = Bukkit.getWorlds().getFirst();
        destinationWorld = Bukkit.getWorlds().stream().filter(w -> w != world).findFirst().orElseThrow();
        try {
            getDataFolder().mkdirs();
            report = new PrintWriter(new File(getDataFolder(), "transport-folia-26.1.2.csv"), StandardCharsets.UTF_8);
            report.println("case,count,step,max-position-error,result");
        } catch (IOException ex) { throw new IllegalStateException(ex); }
        scheduler.runGlobalLater(() -> runCase(1, 4095.75)
            .thenCompose(v -> runCase(4, 8191.75))
            .thenCompose(v -> runCase(32, 12287.75))
            .thenCompose(v -> independentRegions())
            .thenCompose(v -> asynchronousHandoff())
            .thenCompose(v -> retirement())
            .whenComplete((v, error) -> {
                if (error != null) fail("exception", error);
                cleanup().whenComplete((removed, cleanupError) -> {
                    if (cleanupError != null) fail("cleanup", cleanupError);
                    row("owner-thread-count", threads.size(), 0, 0, "OBSERVED");
                    row("acceptance-failures", failures.get(), 0, 0, failures.get() == 0 ? "PASS" : "FAIL");
                    getLogger().info("[FoliaTransportProbe] complete failures=" + failures.get() + " ownerThreads=" + threads);
                    report.close();
                });
            }), 10L);
    }

    private CompletableFuture<Void> runCase(int count, double base) {
        List<CompletableFuture<Fixture>> spawns = new ArrayList<>();
        for (int i = 0; i < count; i++) spawns.add(spawn(base - i * 1.6, i == 0));
        return CompletableFuture.allOf(spawns.toArray(CompletableFuture[]::new)).thenCompose(v -> {
            List<Fixture> carts = spawns.stream().map(CompletableFuture::join).toList();
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (int step = 1; step <= 40; step++) {
                final int tick = step;
                chain = chain.thenCompose(done -> move(carts, count, base, tick));
            }
            return chain.thenCompose(done -> clear(carts));
        });
    }

    private CompletableFuture<Fixture> spawn(double x, boolean rider) {
        CompletableFuture<Fixture> result = new CompletableFuture<>();
        Location point = new Location(world, x, 96.0625, 0.5);
        scheduler.runAtLocation(point, () -> {
            try {
                check(scheduler.ownsLocation(point), "spawn-owner");
                threads.add(Thread.currentThread().getName());
                // All block writes stay inside this task's chunk.
                int start = point.getBlockX() & ~15;
                world.getChunkAt(point.getBlockX() >> 4, 0).addPluginChunkTicket(this);
                ticketChunks.add(point.getBlockX() >> 4);
                for (int bx = start; bx < start + 16; bx++) {
                    world.getBlockAt(bx, 95, 0).setType(Material.STONE, false);
                    world.getBlockAt(bx, 96, 0).setType(Material.RAIL, false);
                    Rail rail = (Rail) world.getBlockAt(bx, 96, 0).getBlockData();
                    rail.setShape(Rail.Shape.EAST_WEST);
                    world.getBlockAt(bx, 96, 0).setBlockData(rail, false);
                }
                Minecart cart = world.spawn(point, Minecart.class, e -> {
                    e.setGravity(false); e.setMaxSpeed(0); e.setPersistent(false);
                    e.setCustomName("RailwayFoliaTransportProbe");
                });
                Pig passenger = null;
                if (rider) {
                    passenger = world.spawn(point, Pig.class, e -> {
                        e.setAI(false); e.setGravity(false); e.setInvulnerable(true); e.setPersistent(false);
                    });
                    passengers.add(passenger);
                    check(cart.addPassenger(passenger), "initial-mount");
                }
                EntityMotionDriver driver = new EntityMotionDriver(scheduler, cart);
                drivers.add(driver);
                result.complete(new Fixture(cart, driver, passenger));
            } catch (Throwable error) { result.completeExceptionally(error); }
        });
        return result.orTimeout(15, TimeUnit.SECONDS);
    }

    private CompletableFuture<Void> move(List<Fixture> carts, int count, double base, int step) {
        List<CompletableFuture<CartObservation>> commands = new ArrayList<>();
        for (int i = 0; i < carts.size(); i++) {
            Fixture fixture = carts.get(i);
            double target = base - i * 1.6 + step * 0.4;
            CartMotionCommand command = new CartMotionCommand(new CartPosition(world,
                new RailPoint(target, 96.0625, 0.5), -90f, 0f), RailPoint.Companion.getZERO(), 0.0,
                false, false, RailPoint.Companion.getZERO(), true);
            commands.add(fixture.driver.apply(fixture.driver.generation(), step, command));
        }
        return CompletableFuture.allOf(commands.toArray(CompletableFuture[]::new)).thenCompose(v -> {
            double error = 0;
            for (int i = 0; i < commands.size(); i++) error = Math.max(error,
                Math.abs(commands.get(i).join().getPosition().getX() - (base - i * 1.6 + step * 0.4)));
            check(error < 1e-7, "position-acknowledgement");
            row("integrated-transport", count, step, error, "PASS");
            List<CompletableFuture<Void>> riders = new ArrayList<>();
            for (Fixture fixture : carts) if (fixture.passenger != null) {
                CompletableFuture<Void> verified = new CompletableFuture<>();
                scheduler.runAtEntityLater(fixture.cart, () -> {
                    try {
                        check(scheduler.ownsEntity(fixture.cart), "rider-owner");
                        check(fixture.cart.getPassengers().contains(fixture.passenger), "retained-passenger");
                        check(scheduler.ownsEntity(fixture.passenger), "rider-region");
                        check(fixture.passenger.getVehicle() == fixture.cart, "retained-vehicle");
                        verified.complete(null);
                    } catch (Throwable ex) { verified.completeExceptionally(ex); }
                }, () -> verified.completeExceptionally(new IllegalStateException("rider-cart-retired")), 1L);
                riders.add(verified.orTimeout(10, TimeUnit.SECONDS));
            }
            return CompletableFuture.allOf(riders.toArray(CompletableFuture[]::new));
        });
    }

    private CompletableFuture<Void> independentRegions() {
        List<CompletableFuture<Fixture>> spawns = List.of(spawn(16383.75, false), spawn(24575.75, false), spawn(32767.75, false));
        return CompletableFuture.allOf(spawns.toArray(CompletableFuture[]::new)).thenCompose(v -> {
            List<Fixture> carts = spawns.stream().map(CompletableFuture::join).toList();
            // Coordinates are specified by the fixture; global callbacks never read carts.
            List<RailCell> cells = List.of(new RailCell(16383, 96, 0), new RailCell(24575, 96, 0), new RailCell(32767, 96, 0));
            return new RegionalRailCapture(scheduler).capture(world, cells, () -> true).thenCompose(topology -> {
                check(topology.piece(new RailCell(16383, 96, 0)) != null, "regional-rail-1");
                check(topology.piece(new RailCell(24575, 96, 0)) != null, "regional-rail-2");
                check(topology.piece(new RailCell(32767, 96, 0)) != null, "regional-rail-3");
                row("independent-regional-capture", 3, 0, 0, "PASS");
                return clear(carts);
            });
        });
    }

    private CompletableFuture<Void> retirement() {
        return spawn(40959.75, false).thenCompose(fixture -> {
            CompletableFuture<Void> retired = new CompletableFuture<>();
            AtomicInteger actions = new AtomicInteger();
            AtomicInteger callbacks = new AtomicInteger();
            scheduler.runAtEntityLater(fixture.cart, actions::incrementAndGet, () -> {
                try { check(callbacks.incrementAndGet() == 1 && actions.get() == 0, "retired-once"); retired.complete(null); }
                catch (Throwable ex) { retired.completeExceptionally(ex); }
            }, 20L);
            scheduler.runAtEntityLater(fixture.cart, fixture.cart::remove, () -> {}, 2L);
            return retired.orTimeout(10, TimeUnit.SECONDS).thenRun(() -> row("native-retirement", 1, 0, 0, "PASS"));
        });
    }

    private CompletableFuture<Void> asynchronousHandoff() {
        return spawn(49151.75, true).thenCompose(fixture -> {
            CartMotionCommand distant = new CartMotionCommand(new CartPosition(world,
                new RailPoint(57343.75, 96.0625, 0.5), -90f, 0f), RailPoint.Companion.getZERO(), 0.0,
                false, false, RailPoint.Companion.getZERO(), true);
            return fixture.driver.apply(fixture.driver.generation(), 1L, distant).thenCompose(observed -> {
                check(observed.getWorld() == world && Math.abs(observed.getPosition().getX() - 57343.75) < 1e-7, "region-handoff");
                CartMotionCommand crossing = new CartMotionCommand(new CartPosition(destinationWorld,
                    new RailPoint(4095.75, 128.0625, 0.5), -90f, 0f), RailPoint.Companion.getZERO(), 0.0,
                    false, false, RailPoint.Companion.getZERO(), true);
                return fixture.driver.apply(fixture.driver.generation(), 2L, crossing);
            }).thenCompose(observed -> {
                check(observed.getWorld() == destinationWorld, "world-handoff");
                CompletableFuture<Void> passenger = new CompletableFuture<>();
                scheduler.runAtEntityLater(fixture.cart, () -> {
                    try {
                        check(scheduler.ownsEntity(fixture.cart) && scheduler.ownsEntity(fixture.passenger), "handoff-owner");
                        check(fixture.passenger.getWorld() == destinationWorld && fixture.passenger.getVehicle() == fixture.cart,
                            "cross-world-retained-passenger");
                        row("asynchronous-region-and-world-handoff", 1, 2, 0, "PASS");
                        passenger.complete(null);
                    } catch (Throwable ex) { passenger.completeExceptionally(ex); }
                }, () -> passenger.completeExceptionally(new IllegalStateException("handoff-cart-retired")), 1L);
                return passenger.orTimeout(10, TimeUnit.SECONDS).thenCompose(v -> clear(List.of(fixture)));
            });
        });
    }

    private CompletableFuture<Void> clear(List<Fixture> carts) {
        List<CompletableFuture<?>> work = new ArrayList<>();
        for (Fixture fixture : carts) {
            work.add(fixture.driver.retire());
            if (fixture.passenger != null) work.add(remove(fixture.passenger));
        }
        return CompletableFuture.allOf(work.toArray(CompletableFuture[]::new));
    }
    private CompletableFuture<Boolean> remove(Entity entity) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        scheduler.runAtEntityLater(entity, () -> { entity.remove(); result.complete(true); }, () -> result.complete(true), 1L);
        return result.orTimeout(10, TimeUnit.SECONDS);
    }
    private CompletableFuture<Void> cleanup() {
        List<CompletableFuture<?>> work = new ArrayList<>();
        for (EntityMotionDriver driver : drivers) work.add(driver.retire());
        for (Pig passenger : passengers) work.add(remove(passenger));
        // Explicitly requested chunk tickets belong only to this temporary plugin.
        for (int chunk : ticketChunks) {
            CompletableFuture<Void> removed = new CompletableFuture<>();
            scheduler.runAtLocation(new Location(world, chunk * 16.0, 0, 0), () -> {
                world.removePluginChunkTicket(chunk, 0, this); removed.complete(null);
            });
            work.add(removed.orTimeout(10, TimeUnit.SECONDS));
        }
        return CompletableFuture.allOf(work.toArray(CompletableFuture[]::new));
    }
    private void check(boolean condition, String name) { if (!condition) throw new IllegalStateException(name); }
    private synchronized void row(String name, int count, int step, double error, String result) {
        report.println(name + "," + count + "," + step + "," + error + "," + result); report.flush();
    }
    private void fail(String name, Throwable error) { failures.incrementAndGet(); getLogger().log(java.util.logging.Level.SEVERE, name, error); }
    private record Fixture(Minecart cart, EntityMotionDriver driver, Pig passenger) {}
}
