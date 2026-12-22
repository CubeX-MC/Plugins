/** Classifies repository bytecode before excluding relocated third-party libraries. */
object CubexJarClasses {
    fun isUnexpectedSharedClass(path: String, namespace: String, knownPrefixes: List<String>): Boolean =
        path.endsWith(".class") && path.startsWith(namespace) && knownPrefixes.none(path::startsWith)

    /** 本仓库自己写的类:插件业务类,加上打进来的 cubex-* 共享模块;第三方 shade 库不算。 */
    fun isOwnClass(path: String, sharedPrefixes: List<String>, shadedPrefixes: List<String>): Boolean =
        path.endsWith(".class") && (
            sharedPrefixes.any(path::startsWith) ||
                path.startsWith("org/cubexmc/") && shadedPrefixes.none(path::startsWith)
            )

    fun expectedMajor(
        path: String,
        pluginMajor: Int,
        sharedMajor: Int,
        sharedPrefixes: List<String>,
        shadedPrefixes: List<String>,
    ): Int? {
        if (!isOwnClass(path, sharedPrefixes, shadedPrefixes)) return null
        return if (sharedPrefixes.any(path::startsWith)) sharedMajor else pluginMajor
    }
}
