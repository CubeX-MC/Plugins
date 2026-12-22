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
                probeReviews();
                probeLoanModel();
                probeStateStorage();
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

    private void probeReviews() throws Exception {
        Object contract = service("reviews", item(Material.DIAMOND, 1, "review-context"));
        invoke(contract, "contractorUuid", BUYER);
        invoke(contract, "contractorName", "Buyer");
        invoke(contract, "status", enumeration("ContractStatus", "COMPLETED"));
        Object contracts = storage();
        invoke(contracts, "load");
        invoke(contracts, "put", contract);
        invoke(contracts, "save");
        File file = new File(getDataFolder(), "reviews.yml");
        Class<?> type = contractLoader.loadClass("org.cubexmc.contract.storage.ContractReviewStore");
        Object reviews = type.getConstructor(File.class).newInstance(file);
        Object logger = invoke(contractPlugin, "log");
        Class<?> pendingType = contractLoader.loadClass("org.cubexmc.contract.storage.PendingTransactionStore");
        Object pending = pendingType.getConstructor(File.class, logger.getClass()).newInstance(new File(getDataFolder(), "pending.yml"), logger);
        Class<?> serviceType = contractLoader.loadClass("org.cubexmc.contract.service.ContractReviewService");
        Object service = serviceType.getConstructor(contractPlugin.getClass(), contracts.getClass(), type, pendingType)
            .newInstance(contractPlugin, contracts, reviews, pending);
        org.bukkit.entity.Player actor = (org.bukkit.entity.Player) java.lang.reflect.Proxy.newProxyInstance(
            org.bukkit.entity.Player.class.getClassLoader(), new Class<?>[]{org.bukkit.entity.Player.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getUniqueId": return OWNER;
                    case "getName": return "Owner";
                    case "hasPermission": return true;
                    case "hashCode": return OWNER.hashCode();
                    case "equals": return proxy == args[0];
                    case "toString": return "SyntheticReviewActor";
                    default: throw new UnsupportedOperationException(method.getName());
                }
            });
        Object result = invoke(service, "submit", actor, "reviews", BUYER, 5, "Paper round-trip 中文 <red>");
        record("review commits with a synthetic actor and no optional mirror", (Boolean) invoke(result, "success"));
        Object reloaded = type.getConstructor(File.class).newInstance(file);
        invoke(reloaded, "load");
        record("review survives a new storage instance", ((List<?>) invoke(reloaded, "all")).size() == 1);
        result = invoke(service, "submit", actor, "reviews", BUYER, 1, "retry");
        record("review duplicate is rejected after the committed write", !(Boolean) invoke(result, "success"));
        long points = ((Number) invoke(invoke(reloaded, "summary", BUYER), "getPoints")).longValue();
        record("review points are distinct from legacy completion counts", points == 2L);
        record("bounded publishing policy uses local review points", ((Number) invoke(model("ReviewLimitPolicy"), "effectiveLimit", 3, 100L, 10, 5, 2)).intValue() == 8);
        String future = "version: 2\nreviews: {}\n";
        Files.writeString(file.toPath(), future, StandardCharsets.UTF_8);
        expectFailure("future review format refuses reload", () -> invoke(reloaded, "load"));
        record("future review failure retains memory and disk", ((List<?>) invoke(reloaded, "all")).size() == 1 && Files.readString(file.toPath()).equals(future));
    }

    private void probeLoanModel() throws Exception {
        Class<?> participant = model("Participant");
        Object creditor = participant.getConstructor(model("ParticipantRole"), UUID.class, String.class, List.class)
            .newInstance(role("CREDITOR"), OWNER, "Owner", List.of(invoke(model("Asset"), "money", new BigDecimal("100.00"))));
        Object debtor = participant.getConstructor(model("ParticipantRole"), UUID.class, String.class, List.class)
            .newInstance(role("DEBTOR"), BUYER, "Buyer", List.of());
        Object loan = invoke(model("Contract"), "createLoan", "loan", creditor, debtor, "Loan", "Model only",
            new BigDecimal("110.00"), 1_000L, false, 1_000L, 10_000L);
        Object terms = invoke(loan, "loanAgreement");
        record("loan offers distinguish reserved principal", new BigDecimal("100.00").equals(invoke(terms, "escrowedPrincipal")));
        Object active = invoke(terms, "activate", 2_000L);
        invoke(loan, "status", enumeration("ContractStatus", "IN_PROGRESS"));
        invoke(loan, "acceptedAt", 2_000L);
        invoke(loan, "loanAgreement", active);
        save(loan);
        Object loaded = invoke(reload("loan"), "loanAgreement");
        record("disbursed loan stays out of escrow after a real server YAML round-trip", ((BigDecimal) invoke(loaded, "escrowedPrincipal")).signum() == 0);
        record("loan due time survives persistence", ((Number) invoke(loaded, "dueAt")).longValue() == 3_000L);
        expectFailure("active loan cannot be cancelled as an escrow refund", () -> invoke(loaded, "cancel", 2_500L));
    }

    private void probeStateStorage() throws Exception {
        Plugin state = getServer().getPluginManager().getPlugin("StateCharge");
        if (state == null) { getLogger().info("StateCharge storage probe outside this scenario's scope"); return; }
        Object logger = invoke(state, "log");
        Class<?> type = state.getClass().getClassLoader().loadClass("org.cubexmc.statecharge.storage.StateStorage");
        File file = new File(getDataFolder(), "states.yml");
        File backup = new File(getDataFolder(), "states.yml.bak");
        String v1 = "players:\n  " + OWNER + ":\n    small: 1800\n";
        Files.writeString(file.toPath(), v1, StandardCharsets.UTF_8);
        Object store = type.getConstructor(File.class, logger.getClass()).newInstance(file, logger);
        invoke(store, "load");
        record("v1 prepaid data is ignored without inventing accrued time", ((Number) invoke(store, "size")).intValue() == 0);
        invoke(store, "setActive", OWNER, "fly", true);
        invoke(store, "addAccrued", OWNER, "fly", 13L);
        invoke(store, "flushIfDirty");
        record("first v2 save retains the original v1 backup", Files.readString(backup.toPath()).equals(v1));
        Object reloaded = type.getConstructor(File.class, logger.getClass()).newInstance(file, logger);
        invoke(reloaded, "load");
        record("v2 state and accrued seconds persist on the real server", (Boolean) invoke(reloaded, "isActive", OWNER, "fly") && ((Number) invoke(reloaded, "accruedSeconds", OWNER, "fly")).longValue() == 13L);
        String future = "storage-version: 3\nfuture-data: keep\n";
        Files.writeString(file.toPath(), future, StandardCharsets.UTF_8);
        invoke(reloaded, "addAccrued", OWNER, "fly", 5L);
        expectFailure("dirty StateCharge reload refuses a future schema", () -> invoke(reloaded, "reload"));
        record("future primary and good backup are unchanged after dirty reload", Files.readString(file.toPath()).equals(future) && Files.readString(backup.toPath()).equals(v1));
        record("failed reload retains dirty live state", (Boolean) invoke(reloaded, "isDirty") && ((Number) invoke(reloaded, "accruedSeconds", OWNER, "fly")).longValue() == 18L);
        expectFailure("future StateCharge load cannot fall back to v1 backup", () -> invoke(reloaded, "load"));
    }

    private interface CheckedAction { void run() throws Exception; }
    private void expectFailure(String label, CheckedAction action) throws Exception {
        boolean rejected = false;
        try { action.run(); } catch (java.lang.reflect.InvocationTargetException expected) {
            if (!(expected.getCause() instanceof IllegalArgumentException) && !(expected.getCause() instanceof IllegalStateException) &&
                !(expected.getCause() instanceof java.io.IOException)) throw expected;
            rejected = true;
        }
        record(label, rejected);
    }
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
                if (parameter == int.class) parameter = Integer.class;
                if (parameter == boolean.class) parameter = Boolean.class;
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
