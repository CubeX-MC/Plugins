package org.cubexmc.railwayprobe;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.integration.VaultIntegration;
import org.cubexmc.metro.model.Line;
import org.cubexmc.metro.service.FareJournal;
import org.cubexmc.metro.service.TicketService;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Injected failures around actual CMI mutations. Never changes Railway's normal fare journal. */
final class FareFaultProbe {
    private enum Fault {
        WITHDRAW_DECLINED, WITHDRAW_THROW_BEFORE, WITHDRAW_THROW_AFTER,
        OWNER_DECLINED, OWNER_THROW_AFTER, REFUND_DECLINED, REFUND_THROW_AFTER
    }

    static void run(JavaPlugin probe, Metro railway) throws Exception {
        Economy provider = railway.getVaultIntegration().getEconomy();
        if (provider == null) throw new IllegalStateException("CMI provider required");
        Object cmi = Bukkit.getPluginManager().getPlugin("CMI");
        Object manager = cmi.getClass().getMethod("getPlayerManager").invoke(cmi);
        Class<?> userType = Class.forName("com.Zrips.CMI.Containers.CMIUser", true, cmi.getClass().getClassLoader());
        List<Object> users = new ArrayList<>();
        List<OfflinePlayer> accounts = new ArrayList<>();
        probe.getDataFolder().mkdirs();
        int failures = 0;
        try (PrintWriter report = new PrintWriter(new File(probe.getDataFolder(), "fare-faults-paper-26.1.2.csv"), StandardCharsets.UTF_8)) {
            report.println("case,payer-delta,owner-delta,journal-stage,withdraw-calls,deposit-calls,result");
            try {
                for (int i = 0; i < 2; i++) {
                    UUID id = UUID.randomUUID();
                    Object user = userType.getConstructor(UUID.class).newInstance(id);
                    userType.getMethod("setName", String.class).invoke(user, "rwfault" + i + id.toString().substring(0, 6));
                    manager.getClass().getMethod("addUser", userType).invoke(manager, user);
                    users.add(user); accounts.add(Bukkit.getOfflinePlayer(id));
                }
                Player payer = payer(accounts.get(0));
                Line line = new Line("__rw_probe_fault", "__rw_probe_fault");
                line.setOwner(accounts.get(1).getUniqueId());
                for (Fault fault : Fault.values()) {
                    try {
                        reset(provider, accounts.get(0), 100); reset(provider, accounts.get(1), 0);
                        AtomicInteger withdrawals = new AtomicInteger(), deposits = new AtomicInteger();
                        Economy injected = wrapper(provider, accounts, fault, withdrawals, deposits);
                        VaultIntegration vault = new VaultIntegration(railway);
                        Field field = VaultIntegration.class.getDeclaredField("economy"); field.setAccessible(true); field.set(vault, injected);
                        File journalFile = new File(probe.getDataFolder(), "fault-" + fault + "-" + UUID.randomUUID() + ".tsv");
                        FareJournal journal = new FareJournal(journalFile);
                        TicketService service = new TicketService(() -> vault, () -> true, journal);
                        TicketService.TicketTransaction transaction = TicketService.TicketTransaction.Companion.create(payer, line, 7);
                        require(service.charge(transaction) == TicketService.TicketChargeStatus.TRANSACTION_FAILED, "failure status");
                        int w = withdrawals.get(), d = deposits.get();
                        require(service.charge(transaction) == TicketService.TicketChargeStatus.TRANSACTION_FAILED, "cached failure");
                        FareJournal recovered = new FareJournal(journalFile);
                        TicketService afterLoad = new TicketService(() -> vault, () -> true, recovered);
                        require(afterLoad.chargeDueFare(payer, line, 7, transaction.getOperationId()) == TicketService.TicketChargeStatus.TRANSACTION_FAILED, "reloaded operation");
                        String stage = recovered.get(transaction.getOperationId()).getStage();
                        boolean unknown = switch (fault) {
                            case WITHDRAW_DECLINED, OWNER_DECLINED -> false;
                            default -> true;
                        };
                        require(stage.equals(unknown ? "REVIEW_REQUIRED" : fault == Fault.WITHDRAW_DECLINED ? "DECLINED" : "REFUNDED"), "durable stage: " + stage);
                        if (unknown) require(afterLoad.charge(TicketService.TicketTransaction.Companion.create(payer, line, 7)) == TicketService.TicketChargeStatus.TRANSACTION_FAILED, "unknown new operation lock");
                        require(w == withdrawals.get() && d == deposits.get(), "duplicate provider mutation");
                        double payerDelta = provider.getBalance(accounts.get(0)) - 100;
                        double ownerDelta = provider.getBalance(accounts.get(1));
                        double expectedPayer = switch (fault) {
                            case WITHDRAW_THROW_AFTER, OWNER_THROW_AFTER, REFUND_DECLINED -> -7;
                            default -> 0;
                        };
                        require(Math.abs(payerDelta - expectedPayer) < .001, "payer balance " + payerDelta);
                        require(Math.abs(ownerDelta - (fault == Fault.OWNER_THROW_AFTER ? 7 : 0)) < .001, "owner balance " + ownerDelta);
                        report.println(fault + "," + payerDelta + "," + ownerDelta + "," + stage + "," + w + "," + d + ",PASS");
                    } catch (Exception ex) {
                        failures++; report.println(fault + ",0,0,ERROR,0,0,FAIL");
                        probe.getLogger().log(java.util.logging.Level.SEVERE, "Fare fault " + fault, ex);
                    }
                }
                // An additional highest-priority provider exercises actual service registration events.
                // Every call delegates to CMI; no existing balance is altered by registration itself.
                Economy replacement = wrapper(provider, accounts, null, new AtomicInteger(), new AtomicInteger());
                try {
                    Bukkit.getServicesManager().register(Economy.class, replacement, probe, ServicePriority.Highest);
                    require(railway.getVaultIntegration().getEconomy() == replacement, "late provider registration refresh");
                    Bukkit.getServicesManager().unregister(Economy.class, replacement);
                    require(railway.getVaultIntegration().getEconomy() == provider, "provider removal refresh");
                    report.println("provider-register-remove,0,0,RESTORED,0,0,PASS");
                } catch (Exception ex) {
                    failures++; report.println("provider-register-remove,0,0,ERROR,0,0,FAIL");
                    probe.getLogger().log(java.util.logging.Level.SEVERE, "Provider refresh", ex);
                } finally { Bukkit.getServicesManager().unregister(Economy.class, replacement); }
            } finally {
                for (OfflinePlayer account : accounts) {
                    reset(provider, account, 0);
                    require(Math.abs(provider.getBalance(account)) < .001, "account cleanup");
                }
                for (Object user : users) manager.getClass().getMethod("removeUser", userType).invoke(manager, user);
            }
            report.println("acceptance-failures," + failures + ",0,CLEANED,0,0," + (failures == 0 ? "PASS" : "FAIL"));
            probe.getLogger().info("[FareFaultProbe] complete failures=" + failures + "; CMI accounts removed");
        }
    }

    private static Economy wrapper(Economy provider, List<OfflinePlayer> accounts, Fault fault, AtomicInteger withdrawals, AtomicInteger deposits) {
        return (Economy) Proxy.newProxyInstance(Economy.class.getClassLoader(), new Class<?>[]{Economy.class}, (proxy, method, args) -> {
            boolean withdrawal = method.getName().equals("withdrawPlayer");
            boolean deposit = method.getName().equals("depositPlayer");
            UUID id = args != null && args.length > 0 && args[0] instanceof OfflinePlayer p ? p.getUniqueId() : null;
            boolean payer = accounts.get(0).getUniqueId().equals(id), owner = accounts.get(1).getUniqueId().equals(id);
            boolean target = (withdrawal && payer) || (deposit && (payer || owner));
            if (target && fault != null) {
                if (withdrawal) withdrawals.incrementAndGet(); else deposits.incrementAndGet();
                boolean decline = withdrawal && fault == Fault.WITHDRAW_DECLINED || deposit && owner &&
                    (fault == Fault.OWNER_DECLINED || fault == Fault.REFUND_DECLINED || fault == Fault.REFUND_THROW_AFTER) ||
                    deposit && payer && fault == Fault.REFUND_DECLINED;
                if (decline) return new EconomyResponse(7, provider.getBalance((OfflinePlayer) args[0]), EconomyResponse.ResponseType.FAILURE, "Injected explicit decline");
                if (withdrawal && fault == Fault.WITHDRAW_THROW_BEFORE) throw new IllegalStateException("Injected before withdrawal");
            }
            Object result;
            try { result = method.invoke(provider, args); }
            catch (InvocationTargetException ex) { throw ex.getCause(); }
            if (target && fault != null && (withdrawal && fault == Fault.WITHDRAW_THROW_AFTER ||
                deposit && owner && fault == Fault.OWNER_THROW_AFTER || deposit && payer && fault == Fault.REFUND_THROW_AFTER))
                throw new IllegalStateException("Injected after successful CMI mutation");
            return result;
        });
    }

    private static Player payer(OfflinePlayer account) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> account.getUniqueId();
            case "getName" -> "rwprobe_fault_payer";
            case "getWorld" -> Bukkit.getWorlds().getFirst();
            case "getServer" -> Bukkit.getServer();
            case "getPlayer" -> proxy;
            case "hashCode" -> account.getUniqueId().hashCode();
            case "equals" -> proxy == args[0];
            case "toString" -> "Railway fault payer";
            default -> method.getReturnType() == boolean.class ? false : null;
        });
    }
    private static void reset(Economy provider, OfflinePlayer account, double target) {
        double difference = provider.getBalance(account) - target;
        if (Math.abs(difference) < .00001) return;
        require((difference > 0 ? provider.withdrawPlayer(account, difference) : provider.depositPlayer(account, -difference)).transactionSuccess(), "balance reset");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
