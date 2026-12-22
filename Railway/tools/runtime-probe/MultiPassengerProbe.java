package org.cubexmc.railwayprobe;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.block.data.Rail;
import org.bukkit.entity.*;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.model.*;
import org.cubexmc.metro.service.*;
import org.cubexmc.metro.service.strategy.GlobalDispatchStrategy;
import org.cubexmc.metro.train.*;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Actual ServerPlayers share one Happy Ghast; each journey has a different boarding/exit stop. */
final class MultiPassengerProbe {
    private final JavaPlugin probe;
    private final Metro railway;
    private final List<Passenger> passengers = new ArrayList<>();
    private final List<String> ids = new ArrayList<>();
    private Economy economy;
    private World world, destination;
    private TrainInstance train;
    private Entity mount;
    private PrintWriter report;
    private BukkitRunnable timer;
    private Boolean originalMulti;
    private boolean running;
    private int failures;
    private record Passenger(Player player, Location location, GameMode mode, double balance, PermissionAttachment permission) {}
    MultiPassengerProbe(JavaPlugin probe, Metro railway) { this.probe = probe; this.railway = railway; }
    boolean isRunning() { return running; }

    void start(String[] names) throws Exception {
        economy = railway.getVaultIntegration().getEconomy();
        running = true;
        probe.getDataFolder().mkdirs();
        report = new PrintWriter(new File(probe.getDataFolder(), "multi-player-paper-26.1.2.csv"), StandardCharsets.UTF_8);
        report.println("case,player-index,total-fare,registered,remaining-owned-entities,result");
        for (String name : names) {
            Player player = Bukkit.getPlayerExact(name);
            check(player != null && !player.isDead(), "new connected player required: " + name);
            PermissionAttachment permission = player.addAttachment(probe);
            passengers.add(new Passenger(player, player.getLocation().clone(), player.getGameMode(), economy.getBalance(player), permission));
            permission.setPermission("railway.use", true); player.setGameMode(GameMode.CREATIVE);
            check(economy.depositPlayer(player, 100).transactionSuccess(), "test funding");
        }
        Field multi = EntityModelController.class.getDeclaredField("multiPassenger"); multi.setAccessible(true);
        originalMulti = multi.getBoolean(railway.getEntityModelController()); multi.setBoolean(railway.getEntityModelController(), true);
        world = Bukkit.createWorld(new WorldCreator("railway_probe_20261007")); destination = Bukkit.createWorld(new WorldCreator("railway_probe_dest_20261007"));
        check(world != null && destination != null, "run the base world fixture first");
        track(world); track(destination);
        String id = "__rw_multi_" + UUID.randomUUID().toString().replace("-", ""); ids.add(id);
        Line line = new Line(id, id); line.setWorldName(world.getName()); line.setMaxSpeed(.4);
        line.setControlMode(TrainControlMode.REACTIVE); line.setEntityType("HAPPY_GHAST"); line.setServiceEnabled(true);
        PriceRule price = new PriceRule(PriceRule.PricingMode.INTERVAL, 2); price.setPerIntervalRate(3); line.setPriceRule(price);
        for (int i = 0; i < 3; i++) {
            String stopId = id + "_" + i; ids.add(stopId);
            Stop stop = new Stop(stopId, stopId); stop.setStopPointLocation(new Location(world, .5 + i * 30, 64.0625, .5)); stop.setLaunchYaw(-90);
            map(railway.getStopManager(), "stops").put(stopId, stop); line.addStop(stopId, -1);
        }
        map(railway.getLineManager(), "lines").put(id, line);
        LineService service = new LineService(railway, railway.getLineServiceManager(), id, 120, 20, 4, new GlobalDispatchStrategy());
        TrainConsist consist = new TrainConsist();
        for (int i = 0; i < 4; i++) {
            Minecart cart = world.spawn(new Location(world, .5 - i * service.getTrainSpacing(), 64.0625, .5), Minecart.class);
            cart.setGravity(false); consist.addCar(cart);
        }
        train = new TrainInstance(service, line, consist, line.getOrderedStopIds(), Bukkit.getCurrentTick(), 20);
        railway.getLineServiceManager().registerTrain(train);
        mount = railway.getEntityModelController().getModelEntity(consist.getLeadCar());
        board(0); board(1);
        fare(0, 2, "origin"); fare(1, 2, "origin");
        check(mount.getPassengers().size() == 2, "two simultaneous visual passengers");
        timer = new BukkitRunnable() {
            int ticks;
            boolean middle;
            @Override public void run() {
                if (!running) { cancel(); return; }
                try {
                    ticks++; train.update(Bukkit.getCurrentTick()); railway.getJourneyStore().flush();
                    if (!middle && train.isWaiting() && train.getNavigator().getCurrentIndex() == 1) {
                        middle = true; fare(0, 5, "middle"); fare(1, 5, "middle");
                        Player first = passengers.get(0).player(); first.leaveVehicle();
                        check(!train.isPassenger(first), "exit event must immediately end first journey");
                        fare(0, 5, "middle-exit");
                        board(2); fare(2, 2, "middle-board");
                        // Live price changes cannot rewrite either rider's frozen journey price.
                        price.setBasePrice(100); price.setPerIntervalRate(100);
                        check(new ServiceBoarding(railway).commit(train, passengers.get(2).player(), consist.getLeadCar(), mount), "duplicate confirmation");
                        fare(2, 2, "duplicate-after-price-change");
                    }
                    if (train.getNavigator().getCurrentIndex() == 2 && !train.isMoving()) {
                        cancel(); check(middle, "actual intermediate arrival");
                        fare(0, 5, "terminal-exited"); fare(1, 8, "terminal"); fare(2, 5, "terminal-late-boarder");
                        check(mount.getPassengers().size() == 2, "two passengers retained while moving");
                        Portal portal = new Portal("__rw_multi_portal"); portal.setEntrance(consist.getLeadCar().getLocation());
                        portal.setDestination(new Location(destination, .5, 64.0625, .5, -90, 0)); line.addPortal(portal.getId());
                        check(ServicePortalTransfer.INSTANCE.transfer(train, portal, Bukkit.getCurrentTick()), "multi-player portal transfer");
                        for (int i : new int[]{1, 2}) check(passengers.get(i).player().getWorld() == destination && passengers.get(i).player().getVehicle() == mount && train.isPassenger(passengers.get(i).player()), "cross-world rider " + i);
                        fare(1, 8, "portal"); fare(2, 5, "portal");
                        finish();
                    } else check(ticks < 500 && !train.isFinished(), "journey timeout or unexpected retirement");
                } catch (Exception ex) { failures++; probe.getLogger().log(java.util.logging.Level.SEVERE, "Multi-player journey", ex); finish(); }
            }
        };
        timer.runTaskTimer(probe, 1, 1);
    }
    private void board(int index) {
        Player player = passengers.get(index).player();
        check(player.teleport(mount.getLocation().clone().add(0, 1, 0)), "boarding placement");
        Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEntityEvent(player, mount, org.bukkit.inventory.EquipmentSlot.HAND));
        check(player.getVehicle() == mount && train.isPassenger(player), "confirmed shared visual mount " + index);
    }
    private void fare(int index, double expected, String stage) {
        Passenger passenger = passengers.get(index);
        double actual = passenger.balance() + 100 - economy.getBalance(passenger.player());
        check(Math.abs(actual - expected) < .001, stage + " fare for " + index + ": " + actual);
        report.println(stage + "," + index + "," + actual + "," + train.isPassenger(passenger.player()) + ",0,PASS"); report.flush();
    }
    private void track(World target) {
        target.setAutoSave(false);
        for (int chunk = -2; chunk <= 4; chunk++) target.addPluginChunkTicket(chunk, 0, probe);
        for (int x = -32; x <= 70; x++) {
            target.getBlockAt(x, 63, 0).setType(Material.STONE, false); target.getBlockAt(x, 64, 0).setType(Material.RAIL, false);
            Rail rail = (Rail) target.getBlockAt(x, 64, 0).getBlockData(); rail.setShape(Rail.Shape.EAST_WEST); target.getBlockAt(x, 64, 0).setBlockData(rail, false);
        }
    }
    @SuppressWarnings("unchecked") private Map<String, Object> map(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<String, Object>) field.get(owner);
    }
    private void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    void fail(Exception ex) {
        failures++;
        probe.getLogger().log(java.util.logging.Level.SEVERE, "Multi-player journey", ex);
        finish();
    }
    @FunctionalInterface private interface CleanupStep { void run() throws Exception; }
    private void cleanupStep(CleanupStep step) {
        try { step.run(); }
        catch (Exception ex) { failures++; probe.getLogger().log(java.util.logging.Level.SEVERE, "Multi-player cleanup", ex); }
    }
    void finish() {
        if (!running) return; running = false;
        if (timer != null) timer.cancel();
        cleanupStep(() -> {
            if (train != null) { railway.getLineServiceManager().unregisterTrain(train); train.cleanup(); }
        });
        for (String id : ids) cleanupStep(() -> { map(railway.getLineManager(), "lines").remove(id); map(railway.getStopManager(), "stops").remove(id); });
        for (Passenger passenger : passengers) {
            cleanupStep(() -> {
                Player player = passenger.player(); player.leaveVehicle();
                double delta = economy.getBalance(player) - passenger.balance();
                check((delta >= 0 ? economy.withdrawPlayer(player, delta) : economy.depositPlayer(player, -delta)).transactionSuccess(), "balance restoration");
            });
            cleanupStep(() -> {
                Player player = passenger.player();
                player.removeAttachment(passenger.permission()); player.teleport(passenger.location()); player.setGameMode(passenger.mode());
            });
        }
        cleanupStep(() -> {
            if (originalMulti != null) {
                Field field = EntityModelController.class.getDeclaredField("multiPassenger"); field.setAccessible(true); field.setBoolean(railway.getEntityModelController(), originalMulti);
            }
        });
        for (World target : new World[]{world, destination}) if (target != null) cleanupStep(() -> target.removePluginChunkTickets(probe));
        cleanupStep(() -> {
            long remaining = 0;
            for (World target : new World[]{world, destination}) if (target != null) remaining += target.getEntities().stream().filter(e -> e instanceof Minecart || e.getType().name().equals("HAPPY_GHAST") || e.getPersistentDataContainer().getKeys().stream().anyMatch(k -> k.getNamespace().equals("railway"))).count();
            check(remaining == 0, "owned entity cleanup"); railway.getJourneyStore().flush();
            if (report != null) report.println("cleanup,-1,0,false," + remaining + ",PASS");
        });
        if (report != null) { report.println("acceptance-failures," + failures + ",0,false,0," + (failures == 0 ? "PASS" : "FAIL")); report.close(); }
        probe.getLogger().info("[MultiPassengerProbe] complete failures=" + failures + "; player funds/settings restored");
    }
}
