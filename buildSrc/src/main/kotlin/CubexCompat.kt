import java.io.File

/**
 * 全仓唯一的服务端版本口径。新 MC 版本出来时只改这里,再跑 `compatGateAll`。
 */
object CubexCompat {
    /** 1.x 编号的最后一版 API;存量服务器的主要落点。 */
    const val LEGACY = "1.21.11-R0.1-SNAPSHOT"

    /** 当前最新的 **STABLE** 通道 paper-api。ALPHA 版本用 `-PcompatServer=<服务端目录>` 本地核对。 */
    const val LATEST_STABLE = "26.3.build.270-stable"

    /** `runServer` 的默认版本;`-PmcVersion=` 可临时换成别的版本。 */
    const val DEFAULT_RUN_SERVER = "1.21.11"

    val apiVersions: List<String> = listOf(LEGACY, LATEST_STABLE)

    private val serverApiPrefixes = listOf(
        "org/bukkit/", "org/spigotmc/", "io/papermc/", "com/destroystokyo/", "net/md_5/", "net/kyori/",
    )

    fun isServerApi(internalName: String): Boolean = serverApiPrefixes.any(internalName::startsWith)

    /** 26.x 起服务端要求 Java 25;1.20.5 起要求 21;更早 17。 */
    fun requiredJava(version: String): Int {
        val parts = version.substringBefore('-').split('.').mapNotNull(String::toIntOrNull)
        val major = parts.getOrElse(0) { 1 }
        if (major >= 26) return 25
        val minor = parts.getOrElse(1) { 0 }
        val patch = parts.getOrElse(2) { 0 }
        return if (minor > 20 || (minor == 20 && patch >= 5)) 21 else 17
    }

    /** 已启动过一次的 Paper/Folia 目录里,`libraries/` 与 `versions/` 就是完整的服务端 classpath。 */
    fun serverJars(serverDirectory: File): List<File> =
        listOf("libraries", "versions")
            .map(serverDirectory::resolve)
            .filter(File::isDirectory)
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "jar" }.toList() }

    /**
     * **服务端加载插件时会替它改写**的引用(CraftBukkit 的 `Commodore`)。
     *
     * 依据不是推断:2026-12-22 用 Paper 26.4.1-83 自带的 Commodore 转换了全部 12 个插件 jar,
     * 转换后再链接为 0 问题(见 PLAN.md 的 26.4.1 兼容记录)。新增条目前要同样验证一次;
     * 服务端没有改写的、真正删掉的 API 必须改代码,不能加进来。
     */
    val rewritten: Map<String, String> = mapOf(
        "method org/bukkit/inventory/InventoryView.getTopInventory()Lorg/bukkit/inventory/Inventory;" to
            "1.21 起 InventoryView 由抽象类变为接口,调用指令会被改写",
        "method org/bukkit/inventory/InventoryView.getBottomInventory()Lorg/bukkit/inventory/Inventory;" to
            "同上",
        "method org/bukkit/Sound.valueOf(Ljava/lang/String;)Lorg/bukkit/Sound;" to
            "1.21.3 起 Sound 由枚举变为接口,枚举方法会被改写",
        "method org/bukkit/Sound.name()Ljava/lang/String;" to "同上",
        "field org/bukkit/entity/EntityType.ENDER_CRYSTAL:Lorg/bukkit/entity/EntityType;" to
            "1.20.5 改名为 END_CRYSTAL",
        "field org/bukkit/Particle.TOTEM:Lorg/bukkit/Particle;" to "1.20.5 改名为 TOTEM_OF_UNDYING",
        "class org/spigotmc/event/entity/EntityMountEvent" to "1.20.3 起移到 org.bukkit.event.entity",
        "class org/spigotmc/event/entity/EntityDismountEvent" to "同上",
        "method org/bukkit/World.spawn(Lorg/bukkit/Location;Ljava/lang/Class;Lorg/bukkit/util/Consumer;)Lorg/bukkit/entity/Entity;" to
            "参数类型换成 java.util.function.Consumer",
    )
}
