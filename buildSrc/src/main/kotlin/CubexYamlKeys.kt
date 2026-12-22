/**
 * YAML 1.1 把裸写的 `on` / `off` / `yes` / `no` 当成布尔值。拿它们当键时,Bukkit 读出来的键是
 * `true` / `false`,代码按 `help.on` 去找就找不到,玩家看到的是裸 key。
 *
 * 编译、单测、两种语言的键集对比都发现不了(两边一起变成 `true`),所以由 jarGate 拦。
 */
object CubexYamlKeys {
    private val BOOLEAN_KEY = Regex("""^\s*(?:- )?(on|off|yes|no)\s*:(?:\s|$)""", RegexOption.IGNORE_CASE)

    /** 返回 `行号: 键`。加了引号的键没有问题。 */
    fun booleanKeys(yaml: String): List<String> = yaml.lineSequence().mapIndexedNotNull { index, line ->
        BOOLEAN_KEY.find(line)?.let { "${index + 1}: ${it.groupValues[1]}" }
    }.toList()
}
