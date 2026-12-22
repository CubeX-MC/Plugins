package org.cubexmc.railwayprobe;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.service.FareJournal;
import org.cubexmc.metro.service.JourneyStore;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Test-only plugin. Requires an explicitly armed, disposable server with exactly two plugins. */
public final class ServerRecoveryProbe extends JavaPlugin {
    private static final List<String> STAGES = List.of("BEFORE_INTENT", "WITHDRAW_PENDING", "WITHDRAWN", "DEPOSIT_PENDING", "PAID", "DESTROYED", "SYSTEM_ROUTING_FAILED", "REFUND_PENDING", "REVIEW_REQUIRED", "DECLINED", "REFUNDED");
    private static final Set<String> PROTECTED = Set.of("PAID", "DESTROYED", "SYSTEM_ROUTING_FAILED", "WITHDRAW_PENDING", "WITHDRAWN", "DEPOSIT_PENDING", "REFUND_PENDING", "REVIEW_REQUIRED");
    private boolean armed;
    @Override public void onEnable() {
        try {
            check(Boolean.getBoolean("railway.recovery.fixture") && new File("isolated-recovery-fixture.marker").isFile(), "disposable server must be explicitly armed");
            check(Bukkit.getPluginManager().getPlugins().length == 2, "only Railway and this fixture may be installed");
            Metro railway = (Metro) Bukkit.getPluginManager().getPlugin("Railway");
            check(railway != null && railway.isEnabled(), "production Railway must enable first");
            check(getDataFolder().getCanonicalFile().getParentFile().getParentFile().equals(new File(".").getCanonicalFile()), "fixture must run in its isolated server root");
            JourneyStore store = Objects.requireNonNull(railway.getJourneyStore());
            File journalFile = new File(railway.getDataFolder(), "data/fare-journal.tsv");
            FareJournal journal = new FareJournal(journalFile);
            getDataFolder().mkdirs();
            File phaseFile = new File(getDataFolder(), "phase.txt");
            String phase = phaseFile.exists() ? Files.readString(phaseFile.toPath()).trim() : "new";
            if (phase.equals("new")) {
                check(!journalFile.exists(), "fresh journal required");
                for (String stage : STAGES) {
                    double pending = stage.equals("PAID") || stage.equals("DESTROYED") ? 15 : 10;
                    store.checkpoint(new JourneyStore.Checkpoint(id(stage, "journey"), id(stage, "player"), "crash.fixture", id(stage, "owner"), 17, 2, 30, 3, id(stage, "payment"), pending, false));
                }
                store.flush();
                for (String stage : STAGES) if (!stage.equals("BEFORE_INTENT")) {
                    double pending = stage.equals("PAID") || stage.equals("DESTROYED") ? 15 : 10;
                    journal.record(id(stage, "payment"), id(stage, "player"), id(stage, "owner"), pending, stage);
                }
                Files.writeString(phaseFile.toPath(), "crashed", StandardCharsets.UTF_8);
                armed = true;
                getLogger().info("[ServerRecoveryProbe] all 11 checkpoints/intents durable; halting isolated Minecraft JVM with exit 73, without onDisable");
                System.out.flush();
                Runtime.getRuntime().halt(73);
            } else {
                check(!new File(getDataFolder(), "unexpected-disable.txt").exists(), "crash invoked onDisable");
                List<String> rows = new ArrayList<>();
                if (phase.equals("crashed")) rows.add("stage,expected-debt,unresolved,recovered,result");
                for (String stage : STAGES) {
                    JourneyStore.Checkpoint checkpoint = store.get(id(stage, "journey"));
                    check(checkpoint != null && checkpoint.getRecovered(), "production onEnable did not recover " + stage);
                    double pending = stage.equals("PAID") || stage.equals("DESTROYED") ? 15 : 10;
                    double due = 15 - (PROTECTED.contains(stage) ? pending : 0);
                    FareJournal.Entry debt = journal.get(id(stage, "journey"));
                    check(due == 0 ? debt == null : debt != null && debt.getStage().equals("DEBT_DUE") && debt.getAmount() == due, "incorrect debt for " + stage);
                    FareJournal.Entry payment = journal.get(id(stage, "payment"));
                    check(stage.equals("BEFORE_INTENT") ? payment == null : payment != null && payment.getStage().equals(stage), "changed payment phase " + stage);
                    boolean unresolved = due > 0 || !Set.of("PAID", "DESTROYED", "DECLINED", "REFUNDED").contains(stage);
                    check(journal.hasUnresolved(id(stage, "player")) == unresolved, "incorrect payer lock " + stage);
                    if (phase.equals("crashed")) rows.add(stage + "," + due + "," + unresolved + ",true,PASS");
                }
                File snapshot = new File(getDataFolder(), "recovered-journal.snapshot");
                if (phase.equals("crashed")) {
                    Files.write(snapshot.toPath(), Files.readAllBytes(journalFile.toPath()));
                    Files.write(new File(getDataFolder(), "server-recovery.csv").toPath(), rows, StandardCharsets.UTF_8);
                    Files.writeString(phaseFile.toPath(), "recovered", StandardCharsets.UTF_8);
                } else {
                    check(phase.equals("recovered"), "unexpected phase");
                    check(Arrays.equals(Files.readAllBytes(snapshot.toPath()), Files.readAllBytes(journalFile.toPath())), "second production startup appended duplicate debt");
                    Files.writeString(new File(getDataFolder(), "second-startup.txt").toPath(), "11 recovered checkpoints; unchanged journal; PASS", StandardCharsets.UTF_8);
                }
                getLogger().info("[ServerRecoveryProbe] production startup " + phase + ": 11 phases PASS, no automatic provider charge; stopping normally");
                Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 20);
            }
        } catch (Exception ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "[ServerRecoveryProbe] FAILED", ex);
            Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 20);
        }
    }
    @Override public void onDisable() {
        if (armed) try { Files.writeString(new File(getDataFolder(), "unexpected-disable.txt").toPath(), "unexpected"); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
    }
    private static UUID id(String stage, String kind) { return UUID.nameUUIDFromBytes((stage + ":" + kind).getBytes(StandardCharsets.UTF_8)); }
    private static void check(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
