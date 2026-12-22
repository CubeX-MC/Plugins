package org.cubexmc.ecobalancer

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.logging.FileHandler
import java.util.logging.Logger
import java.util.zip.GZIPInputStream

class FileLoggerLifecycleTest {
    @TempDir lateinit var directory: Path
    private lateinit var plugin: EcoBalancer
    private lateinit var config: YamlConfiguration
    private lateinit var fileLogger: Logger

    @BeforeEach
    fun setup() {
        plugin = mock(EcoBalancer::class.java)
        config = YamlConfiguration()
        config.set("file-logging", true)
        fileLogger = Logger.getLogger("EcoBalancerLoggerTest-${UUID.randomUUID()}")
        `when`(plugin.dataFolder).thenReturn(directory.toFile())
        `when`(plugin.config).thenReturn(config)
        `when`(plugin.logger).thenReturn(Logger.getAnonymousLogger())
        EcoBalancer::class.java.getDeclaredField("fileLogger").apply { isAccessible = true }.set(plugin, fileLogger)
    }

    private fun invoke(name: String, vararg args: Any) {
        EcoBalancer::class.java.declaredMethods.single { it.name == name }.apply { isAccessible = true }
            .invoke(plugin, *args)
    }

    private fun handler(): FileHandler? = EcoBalancer::class.java.getDeclaredField("fileHandler")
        .apply { isAccessible = true }.get(plugin) as FileHandler?

    private fun archives(): List<String> = Files.list(directory.resolve("logs")).use { paths ->
        paths.filter { it.fileName.toString().endsWith(".log.gz") }.map { path ->
            GZIPInputStream(Files.newInputStream(path)).bufferedReader().use { it.readText() }
        }.toList()
    }

    @Test
    fun duplicateInitializationRetainsOneHandlerAndShutdownReleasesItsFile() {
        invoke("updateFileLoggerFromConfig")
        val first = handler()
        try {
            invoke("initFileLogger", true)
            invoke("updateFileLoggerFromConfig")
            assertSame(first, handler())
            assertEquals(1, fileLogger.handlers.size)
            fileLogger.info("only one handler")
        } finally {
            invoke("closeFileLoggerOnShutdown")
        }
        assertNull(handler())
        assertEquals(0, fileLogger.handlers.size)
        assertFalse(Files.exists(directory.resolve("logs/latest.log.lck")))
        assertFalse(Files.exists(directory.resolve("logs/latest.log")))
        assertTrue(archives().single().contains("only one handler"))
    }

    @Test
    fun startupAndReloadTogglePreserveSeparateArchivesEvenInTheSameMinute() {
        val logs = Files.createDirectories(directory.resolve("logs"))
        Files.writeString(logs.resolve("latest.log"), "previous server run")
        invoke("updateFileLoggerFromConfig")
        try {
            assertTrue(archives().single().contains("previous server run"))
            fileLogger.info("before toggle")
            config.set("file-logging", false)
            invoke("updateFileLoggerFromConfig")
            assertNull(handler())
            config.set("file-logging", true)
            invoke("updateFileLoggerFromConfig")
            fileLogger.info("after toggle")
        } finally {
            invoke("closeFileLoggerOnShutdown")
        }
        val contents = archives()
        assertEquals(3, contents.size)
        assertTrue(contents.any { it.contains("previous server run") })
        assertTrue(contents.any { it.contains("before toggle") })
        assertTrue(contents.any { it.contains("after toggle") })
        assertEquals(0, fileLogger.handlers.size)
    }
}
