package org.cubexmc.railwayprobe;

import org.cubexmc.metro.service.FareJournal;
import org.cubexmc.metro.service.JourneyStore;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Runs in disposable child JVMs. halt(73) deliberately skips hooks; no Minecraft server is terminated. */
public final class ProcessRecoveryProbe {
    private static final UUID JOURNEY = UUID.fromString("2633f649-382b-4e70-92c8-eb5f58e34282");
    private static final UUID PLAYER = UUID.fromString("9a370552-d465-4258-98e8-662c350d8c18");
    private static final UUID OWNER = UUID.fromString("4817ac0a-ed5e-4750-a7e2-377d4e984912");
    private static final UUID OPERATION = UUID.fromString("45285ee0-8413-47d8-8bd8-57bfc2eb7cdb");
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("mode directory stage");
        File directory = new File(args[1]);
        String stage = args[2];
        double pendingAmount = stage.equals("PAID") || stage.equals("DESTROYED") ? 15 : 10;
        File checkpointFile = new File(directory, "journeys.yml"), journalFile = new File(directory, "fares.tsv");
        JourneyStore store = new JourneyStore(checkpointFile); store.load();
        FareJournal journal = new FareJournal(journalFile);
        if (args[0].equals("crash")) {
            if (checkpointFile.exists() || journalFile.exists()) throw new IllegalStateException("fresh fixture directory required");
            store.checkpoint(new JourneyStore.Checkpoint(JOURNEY, PLAYER, "red.branch", OWNER, 17, 2, 30, 3, OPERATION, pendingAmount, false));
            store.flush();
            if (!stage.equals("BEFORE_INTENT")) journal.record(OPERATION, PLAYER, OWNER, pendingAmount, stage);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { Files.writeString(new File(directory, "shutdown-hook-ran.txt").toPath(), "unexpected", StandardCharsets.UTF_8); }
                catch (IOException ex) { throw new UncheckedIOException(ex); }
            }));
            System.out.println("crash-boundary=" + stage + " checkpoint-and-journal-written=true"); System.out.flush();
            Runtime.getRuntime().halt(73);
        } else if (args[0].equals("recover")) {
            check(!new File(directory, "shutdown-hook-ran.txt").exists(), "crashed JVM ran a shutdown hook");
            check(store.recoverInterrupted(journal) == 1, "one interrupted journey required");
            Set<String> protectedStages = Set.of("PAID", "DESTROYED", "SYSTEM_ROUTING_FAILED", "WITHDRAW_PENDING", "WITHDRAWN", "DEPOSIT_PENDING", "REFUND_PENDING", "REVIEW_REQUIRED");
            double due = 15 - (protectedStages.contains(stage) ? pendingAmount : 0);
            FareJournal.Entry debt = journal.get(JOURNEY);
            check(due == 0 ? debt == null : debt != null && debt.getStage().equals("DEBT_DUE") && debt.getAmount() == due, "debt duplicated a protected payment or forgot unpaid fare");
            check(stage.equals("BEFORE_INTENT") ? journal.get(OPERATION) == null : journal.get(OPERATION).getStage().equals(stage), "original payment stage changed");
            byte[] savedJournal = journalFile.exists() ? Files.readAllBytes(journalFile.toPath()) : new byte[0];
            JourneyStore second = new JourneyStore(checkpointFile); second.load(); FareJournal loaded = new FareJournal(journalFile);
            check(second.get(JOURNEY).getRecovered() && second.recoverInterrupted(loaded) == 0, "second restart duplicated recovery");
            check(Arrays.equals(savedJournal, Files.readAllBytes(journalFile.toPath())), "second restart appended duplicate debt");
            check(loaded.hasUnresolved(PLAYER) == (due > 0 || !Set.of("PAID", "DESTROYED", "DECLINED", "REFUNDED").contains(stage)), "unresolved payer lock");
            System.out.println(stage + ",73," + due + "," + loaded.hasUnresolved(PLAYER) + ",0,PASS");
        } else throw new IllegalArgumentException("unknown mode");
    }
    private static void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
}
