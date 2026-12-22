package org.cubexmc.railwayprobe;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Build-only in-memory Vault Economy provider for the isolated Folia passenger/fare probe.
 *
 * The release server uses Vault + CMI; isolated Folia has no CMI, so this provider registers a
 * dynamic proxy for {@code net.milkbowl.vault.economy.Economy} (initial balance 100.0) and is
 * kept out of every release artifact. Never install it on a production server.
 */
public final class FoliaEconomyProbe extends JavaPlugin {
    private static final double INITIAL_BALANCE = 100.0;
    private static final String CURRENCY = "coin";

    private final Map<String, Double> balances = new ConcurrentHashMap<>();
    private final Map<String, Double> banks = new ConcurrentHashMap<>();
    private volatile boolean declineNextWithdraw;
    private Economy economy;

    /** Test hook: reject the next withdraw so the boarding rollback path can be exercised. */
    public void setDeclineNextWithdraw(boolean decline) {
        declineNextWithdraw = decline;
    }

    /** Test hook: overwrite one account balance without going through the Vault API. */
    public void setBalance(java.util.UUID playerId, double balance) {
        balances.put(playerId.toString(), balance);
    }

    public double balanceOf(java.util.UUID playerId) {
        return balances.getOrDefault(playerId.toString(), INITIAL_BALANCE);
    }

    @Override
    public void onEnable() {
        economy = (Economy) Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[]{Economy.class},
            new Handler()
        );
        Bukkit.getServicesManager().register(Economy.class, economy, this, ServicePriority.Highest);
        getLogger().info("registered in-memory Vault economy provider (initial balance " + INITIAL_BALANCE + ")");
    }

    @Override
    public void onDisable() {
        if (economy != null) {
            Bukkit.getServicesManager().unregister(Economy.class, economy);
            economy = null;
        }
    }

    private String key(Object account) {
        if (account instanceof OfflinePlayer player) return player.getUniqueId().toString();
        return "name:" + account;
    }

    private double balance(Object account) {
        return balances.getOrDefault(key(account), INITIAL_BALANCE);
    }

    private EconomyResponse withdraw(Object account, double amount) {
        String key = key(account);
        double current = balances.getOrDefault(key, INITIAL_BALANCE);
        if (declineNextWithdraw) {
            declineNextWithdraw = false;
            return new EconomyResponse(amount, current, EconomyResponse.ResponseType.FAILURE, "injected decline");
        }
        if (current + 1.0e-9 < amount) {
            return new EconomyResponse(amount, current, EconomyResponse.ResponseType.FAILURE, "insufficient funds");
        }
        double next = current - amount;
        balances.put(key, next);
        return new EconomyResponse(amount, next, EconomyResponse.ResponseType.SUCCESS, null);
    }

    private EconomyResponse deposit(Object account, double amount) {
        String key = key(account);
        double next = balances.getOrDefault(key, INITIAL_BALANCE) + amount;
        balances.put(key, next);
        return new EconomyResponse(amount, next, EconomyResponse.ResponseType.SUCCESS, null);
    }

    private final class Handler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            switch (name) {
                case "isEnabled":
                    return true;
                case "getName":
                    return "RailwayFoliaProbeEconomy";
                case "hasBankSupport":
                    return true;
                case "fractionalDigits":
                    return 2;
                case "format":
                    return String.format("%.2f %s", ((Number) args[0]).doubleValue(), CURRENCY);
                case "currencyNameSingular":
                case "currencyNamePlural":
                    return CURRENCY;
                case "hasAccount":
                case "createPlayerAccount":
                    return true;
                case "getBalance":
                    return balance(args[0]);
                case "has":
                    return balance(args[0]) + 1.0e-9 >= ((Number) args[1]).doubleValue();
                case "withdrawPlayer":
                    return withdraw(args[0], ((Number) args[1]).doubleValue());
                case "depositPlayer":
                    return deposit(args[0], ((Number) args[1]).doubleValue());
                case "getBanks":
                    return Collections.emptyList();
                case "createBank":
                    banks.putIfAbsent((String) args[0], 0.0);
                    return new EconomyResponse(0.0, banks.get((String) args[0]),
                        EconomyResponse.ResponseType.SUCCESS, null);
                case "deleteBank":
                    banks.remove((String) args[0]);
                    return new EconomyResponse(0.0, 0.0, EconomyResponse.ResponseType.SUCCESS, null);
                case "bankBalance":
                    return new EconomyResponse(0.0,
                        banks.getOrDefault((String) args[0], 0.0),
                        EconomyResponse.ResponseType.SUCCESS, null);
                case "bankDeposit":
                    banks.merge((String) args[0], ((Number) args[1]).doubleValue(), Double::sum);
                    return new EconomyResponse(((Number) args[1]).doubleValue(),
                        banks.get((String) args[0]), EconomyResponse.ResponseType.SUCCESS, null);
                case "bankWithdraw":
                    return new EconomyResponse(0.0, banks.getOrDefault((String) args[0], 0.0),
                        EconomyResponse.ResponseType.NOT_IMPLEMENTED, "probe banks are deposit-only");
                case "isBankOwner":
                case "isBankMember":
                    return true;
                default:
                    Class<?> type = method.getReturnType();
                    if (type == boolean.class) return false;
                    if (type == double.class) return 0.0;
                    if (type == int.class) return 0;
                    if (type == long.class) return 0L;
                    if (type == String.class) return "";
                    return null;
            }
        }
    }
}
