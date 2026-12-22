package org.cubexmc.verification;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

/** Isolated-server model/storage probe. Never installs into the user's source server. */
public final class FrameworkProbe extends JavaPlugin {
    private final List<String> results = new ArrayList<>();
    private ClassLoader contractLoader;
    private Plugin contractPlugin;
    private File database;
    private static final UUID OWNER = UUID.nameUUIDFromBytes("probe-owner".getBytes(StandardCharsets.UTF_8));
    private static final UUID BUYER = UUID.nameUUIDFromBytes("probe-buyer".getBytes(StandardCharsets.UTF_8));

    @Override
    public void onEnable() {
        getServer().getScheduler().runTaskLater(this, () -> {
            try {
                contractPlugin = getServer().getPluginManager().getPlugin("Contract");
                contractLoader = contractPlugin.getClass().getClassLoader();
                getDataFolder().mkdirs();
                database = new File(getDataFolder(), "probe-contracts.yml");
                probeService();
                probeSale("sale-success", "SUCCESS", "PARTY_B");
                probeSale("sale-refund", "FAILURE", "PARTY_A");
                probeConsumedLegacyService();
                probeNativeServerTick();
                probeFileLogger();
                record("ALL CHECKS PASSED (" + results.size() + " assertions)", true);
            } catch (Throwable error) {
                results.add("FAIL " + error);
                getLogger().log(Level.SEVERE, "Probe failed", error);
            } finally {
                try {
                    Files.write(new File(getDataFolder(), "result.txt").toPath(), results, StandardCharsets.UTF_8);
                } catch (Exception error) {
                    getLogger().log(Level.SEVERE, "Cannot write evidence", error);
                }
            }
        }, 2L);
    }

    private ItemStack item(Material material, int amount, String serial) {
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("Escrow " + serial);
        meta.setLore(List.of("Original lore", "Do not lose metadata"));
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "serial"), PersistentDataType.STRING, serial);
        if (meta instanceof Damageable) ((Damageable) meta).setDamage(17);
        item.setItemMeta(meta);
        return item;
    }

    private void probeService() throws Exception {
        ItemStack reward = item(Material.DIAMOND_SWORD, 1, "service-reward");
        ItemStack delivery = item(Material.DIAMOND, 13, "service-delivery");
        Object contract = service("service", reward);
        invoke(contract, "contractorUuid", BUYER);
        invoke(contract, "addDeliveryItems", List.of(delivery));
        Object storage = storage();
        invoke(storage, "put", contract);
        invoke(storage, "save");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(database);
        for (Map<?, ?> participant : yaml.getMapList("contracts.service.participants")) {
            for (Object asset : (List<?>) participant.get("stake")) {
                record("SERVICE participant has no duplicate physical payload", !((Map<?, ?>) asset).containsKey("item"));
            }
        }
        Object loaded = reload("service");
        record("SERVICE reward amount/name/lore/PDC/damage round-trip", reward.equals(items(loaded, "rewardItems").get(0)));
        record("SERVICE delivery metadata round-trip", delivery.equals(items(loaded, "deliveryItems").get(0)));
        record("SERVICE participant and legacy view agree", reward.equals(items(participant(loaded, "OWNER"), "itemStake").get(0)));
        route(loaded, "SUCCESS", "COMPLETED");
        save(loaded);
        loaded = reload("service");
        record("SERVICE reward entitlement retains metadata", reward.equals(claims(loaded, "CONTRACTOR").get(0)));
        record("SERVICE delivery entitlement retains metadata", delivery.equals(claims(loaded, "OWNER").get(0)));
        invoke(loaded, "clearRewardItems");
        invoke(loaded, "clearDeliveryItems");
        invoke(loaded, "clearItemClaims", role("OWNER"));
        invoke(loaded, "clearItemClaims", role("CONTRACTOR"));
        save(loaded);
        loaded = reload("service");
        record("SERVICE drained pools survive storage reload", !(Boolean) invoke(loaded, "hasStoredItems"));
        record("SERVICE drained participant cannot supply another stack", items(participant(loaded, "OWNER"), "itemStake").isEmpty());
    }

    private void probeSale(String id, String condition, String recipient) throws Exception {
        ItemStack offered = item(Material.DIAMOND_SWORD, 1, id);
        Class<?> assets = model("Asset");
        Object sale = invoke(model("Contract"), "createSale", id, OWNER, "Owner", BUYER, "Buyer",
            List.of(invoke(assets, "item", offered)), List.of(invoke(assets, "money", new BigDecimal("25.00"))),
            "Sale", "description", 1_000L, Long.MAX_VALUE);
        route(sale, condition, condition.equals("SUCCESS") ? "COMPLETED" : "CANCELLED");
        save(sale);
        Object loaded = reload(id);
        record(id + " source metadata round-trip", offered.equals(items(participant(loaded, "PARTY_A"), "itemStake").get(0)));
        record(id + " recipient entitlement metadata round-trip", offered.equals(claims(loaded, recipient).get(0)));
        // Model the persisted post-claim shape; real player inventory movement is covered separately.
        invoke(participant(loaded, "PARTY_A"), "stake", List.of(invoke(assets, "item", "DIAMOND_SWORD x 1")));
        invoke(loaded, "clearItemClaims", role(recipient));
        save(loaded);
        loaded = reload(id);
        record(id + " consumed payload stays empty after storage reload", items(participant(loaded, "PARTY_A"), "itemStake").isEmpty()
            && claims(loaded, recipient).isEmpty());
    }

    private void probeConsumedLegacyService() throws Exception {
        Object contract = service("legacy-consumed", item(Material.EMERALD, 7, "legacy"));
        save(contract);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(database);
        List<Map<?, ?>> legacyParticipants = new ArrayList<>();
        for (Object participant : (List<?>) invoke(contract, "participants")) {
            legacyParticipants.add((Map<?, ?>) invoke(participant, "toMap"));
        }
        yaml.set("contracts.legacy-consumed.participants", legacyParticipants);
        yaml.set("contracts.legacy-consumed.status", "COMPLETED");
        yaml.set("contracts.legacy-consumed.reward-items", null);
        yaml.save(database);
        Object loaded = reload("legacy-consumed");
        record("legacy consumed SERVICE does not resurrect stale participant payload", items(participant(loaded, "OWNER"), "itemStake").isEmpty());
        save(loaded);
        record("legacy consumed SERVICE stays empty after another storage reload", !(Boolean) invoke(reload("legacy-consumed"), "hasStoredItems"));
    }

    private void probeNativeServerTick() throws Exception {
        Plugin railway = getServer().getPluginManager().getPlugin("Railway");
        if (railway == null) return;
        for (Method method : railway.getClass().getMethods()) {
            if (!method.getName().startsWith("getTaskScheduler")) continue;
            Object scheduler = method.invoke(railway);
            invoke(scheduler, "ensureTickCounter");
            long nativeTick = ((Number) invoke(scheduler, "getCurrentTick")).longValue();
            long serverTick = ((Number) org.bukkit.Bukkit.class.getMethod("getCurrentTick").invoke(null)).longValue();
            record("Railway native API reads the real server tick (including Integer return)", nativeTick == serverTick && nativeTick > 0L);
            return;
        }
        throw new IllegalStateException("Railway scheduler getter missing");
    }

    private void probeFileLogger() throws Exception {
        Plugin eco = getServer().getPluginManager().getPlugin("EcoBalancer");
        if (eco == null) return;
        java.lang.reflect.Field field = eco.getClass().getDeclaredField("fileLogger");
        field.setAccessible(true);
        java.util.logging.Logger logger = (java.util.logging.Logger) field.get(eco);
        record("EcoBalancer owns exactly one file log handler", logger.getHandlers().length == 1);
        logger.info("CubeXFrameworkProbe lifecycle marker");
        for (java.util.logging.Handler handler : logger.getHandlers()) handler.flush();
    }

    private Object service(String id, ItemStack reward) throws Exception {
        return invoke(model("Contract"), "createService", id, OWNER, "Owner", "Items", "description",
            BigDecimal.ZERO, List.of(reward), BigDecimal.ZERO, BigDecimal.ZERO, 1_000L, Long.MAX_VALUE, null);
    }

    private void route(Object contract, String condition, String status) throws Exception {
        Object rules = invoke(contract, "payoutsFor", enumeration("PayoutCondition", condition));
        Object plan = invoke(model("ItemClaimPlan"), "route", contract, rules);
        invoke(contract, "itemClaims", invoke(plan, "claims"));
        invoke(contract, "status", enumeration("ContractStatus", status));
    }

    private Object storage() throws Exception {
        Object logger = invoke(contractPlugin, "log");
        return contractLoader.loadClass("org.cubexmc.contract.storage.ContractStorage")
            .getConstructor(File.class, logger.getClass()).newInstance(database, logger);
    }

    private void save(Object contract) throws Exception {
        Object storage = storage();
        invoke(storage, "load");
        invoke(storage, "put", contract);
        invoke(storage, "save");
    }

    private Object reload(String id) throws Exception {
        Object storage = storage();
        invoke(storage, "load");
        return ((Optional<?>) invoke(storage, "findById", id)).orElseThrow();
    }

    private Object participant(Object contract, String role) throws Exception {
        return ((Optional<?>) invoke(contract, "participant", role(role))).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private List<ItemStack> items(Object target, String method) throws Exception {
        return (List<ItemStack>) invoke(target, method);
    }

    @SuppressWarnings("unchecked")
    private List<ItemStack> claims(Object contract, String recipient) throws Exception {
        return (List<ItemStack>) invoke(contract, "itemClaims", role(recipient));
    }

    private Object role(String name) throws Exception { return enumeration("ParticipantRole", name); }
    private Class<?> model(String name) throws Exception { return contractLoader.loadClass("org.cubexmc.contract.model." + name); }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object enumeration(String type, String name) throws Exception { return Enum.valueOf((Class) model(type), name); }

    private Object invoke(Object target, String name, Object... args) throws Exception {
        Class<?> type = target instanceof Class<?> ? (Class<?>) target : target.getClass();
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            boolean matches = true;
            for (int i = 0; i < args.length; i++) {
                Class<?> parameter = method.getParameterTypes()[i];
                if (parameter == long.class) parameter = Long.class;
                if (args[i] != null && !parameter.isInstance(args[i])) { matches = false; break; }
            }
            if (matches) return method.invoke(target instanceof Class<?> ? null : target, args);
        }
        throw new NoSuchMethodException(type.getName() + "." + name + "/" + args.length);
    }

    private void record(String label, boolean passed) {
        if (!passed) throw new AssertionError(label);
        results.add("PASS " + label);
        getLogger().info("PROBE PASS " + label);
    }
}
