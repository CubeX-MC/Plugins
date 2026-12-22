import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.api.attributes.java.TargetJvmVersion

plugins { id("cubex-kotlin-plugin") }

version = "0.1.0"
description = "Regions"

// The joint R1 dev server consumes Contract's shadowJar task provider. Configuration-on-demand
// otherwise leaves Contract unevaluated when :Regions:runServer is the entry task.
val runWithContract = providers.gradleProperty("regionsRunWithContract")
    .map(String::toBoolean)
    .getOrElse(true)
if (runWithContract) evaluationDependsOn(":Contract")

// 编译 API 基线保持 1.21.11（向下兼容的最低目标）。`-PregionsPaperApi=26.3.build.270-stable`
// 只用于"对最新 Paper API 编译一遍"的兼容门禁：26.x 的 paper-api 是 Java 25 字节码，
// 所以 classpath 的 JVM 属性跟着放宽到 25；产物字节码目标不变，不能拿它出发布包。
val paperApiVersion = providers.gradleProperty("regionsPaperApi").getOrElse("1.21.11-R0.1-SNAPSHOT")
val paperApiJvm = if (paperApiVersion.startsWith("1.")) 21 else 25

listOf("compileClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach { name ->
    configurations.named(name).configure {
        attributes { attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, paperApiJvm) }
    }
}

dependencies {
    compileOnly(CubexDeps.paperApi(paperApiVersion))
    implementation(project(":modules:cubex-core"))
    implementation(project(":modules:cubex-config"))
    implementation(project(":modules:cubex-command"))
    implementation(project(":modules:cubex-i18n"))
    implementation(project(":modules:cubex-scheduler"))
    implementation(project(":modules:cubex-integrations"))
    // ChatInputState:聊天提问状态机与两条聊天链路的去重(PLAN §7.4)
    implementation(project(":modules:cubex-gui"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testImplementation(CubexDeps.mockitoCore)
}

tasks.shadowJar {
    archiveBaseName.set("regions")
    relocate("com.tcoded.folialib", "${CubexRelocations.libsNamespace(project.name)}.folialib")
    // Paper 在运行时提供 Adventure。Regions 编译到 paper-api 并直接把服务器自己的 Component
    // 交给 Paper/Folia API，所以既不 bundle 也不 relocate net.kyori（与 Contract/StateCharge 同一取舍）。
    // 注意:cubex-i18n 把 adventure 声明成 implementation,runtimeClasspath 会传递带进来;
    // 不显式 exclude 就会在成品里留下未 relocate 的 net/kyori/** 副本(REPO-V01 审计发现过 541 项)。
    exclude("net/kyori/**")
    // ShadowJar 的 exclude 变更不会被 Gradle 当作任务输入（只跟踪声明过的输入），
    // 否则改打包取舍后任务仍 UP-TO-DATE、成品继续带旧副本。显式声明这个取舍。
    inputs.property("paperProvidedAdventure", true)
}

tasks.processResources {
    filesMatching("plugin.yml") {
        expand("project" to mapOf("version" to project.version))
    }
}

tasks.runServer {
    runDirectory(file(if (runWithContract) "run" else "run-no-contract"))
    // R1 fault-injection harness: Regions stays compile-independent from Contract, but the dev
    // server receives Contract's deployable jar plus the same Vault stack Contract uses itself.
    if (runWithContract) {
        pluginJars(project(":Contract").tasks.named<ShadowJar>("shadowJar").flatMap { it.archiveFile })
    }
    downloadPlugins {
        github("MilkBowl", "Vault", "1.7.3", "Vault.jar")
        github("EssentialsX", "Essentials", "2.20.1", "EssentialsX-2.20.1.jar")
    }
}
