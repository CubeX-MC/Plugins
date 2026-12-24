package org.cubexmc.contract.storage

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.config.AtomicYamlFiles
import org.cubexmc.core.CubexLogger
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * 不涉及托管资金的存档（信誉、批次接单记录、模板）的读写。
 *
 * 这些文件坏了不必拦住插件启动，但也不能当成"没有数据"直接覆盖：
 * 读不出来时先把原文件另存一份，再从空白开始。
 */
internal object SideFiles {
    fun read(file: File, logger: CubexLogger): YamlConfiguration =
        try {
            AtomicYamlFiles.read(file)
        } catch (ex: InvalidConfigurationException) {
            val copy = File(file.absoluteFile.parentFile, "${file.name}.unreadable-${System.currentTimeMillis()}")
            Files.copy(file.toPath(), copy.toPath())
            logger.severe("${file.name} is unreadable (${ex.message}). Kept it as ${copy.name} and started a new one.")
            YamlConfiguration()
        }

    @Throws(IOException::class)
    fun write(file: File, yaml: YamlConfiguration) {
        try {
            AtomicYamlFiles.write(file, yaml)
        } catch (ex: InvalidConfigurationException) {
            throw IOException("${file.name} would not be readable after saving", ex)
        }
    }
}
