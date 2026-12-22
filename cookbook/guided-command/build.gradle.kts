plugins { id("cubex-kotlin-plugin") }

version = "1.0.0"
description = "Cookbook 06 — 会自己解释的命令"

cubex { packaging.set(CubexPackagingMode.EXTERNAL) }

dependencies {
    compileOnly(CubexDeps.spigotApi("1.18.2-R0.1-SNAPSHOT"))
    implementation(project(":modules:cubex-core"))
    implementation(project(":modules:cubex-command"))
    testImplementation(CubexDeps.junitJupiter)
    testImplementation(CubexDeps.mockitoCore)
    testImplementation(CubexDeps.spigotApi("1.18.2-R0.1-SNAPSHOT"))
}

tasks.processResources {
    filesMatching("plugin.yml") { expand("version" to project.version) }
}

tasks.shadowJar { archiveBaseName.set("CookbookGuidedCommand") }
