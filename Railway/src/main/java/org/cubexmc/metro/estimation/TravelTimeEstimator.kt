package org.cubexmc.metro.estimation

import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Objects
import java.util.function.Consumer
import java.util.Base64
import java.nio.file.Files
import org.cubexmc.core.Reloadable
import org.cubexmc.core.Terminable
import org.cubexmc.config.AtomicYamlFiles
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.metro.Metro

/**
 * Bayesian travel time estimator per line section using a Normal mean update
 * with fixed prior strength.
 * Stores a prior mean (mu0) and prior strength (kappa0) and maintains weighted
 * observations online.
 * Outliers are rejected based on a configurable sigma threshold using online
 * variance (Welford's method).
 * Optionally applies daily decay to observed weights to adapt over time.
 */
class TravelTimeEstimator private constructor(
    private val plugin: Metro?,
    private val settings: Settings,
    dataDir: File,
    private val clock: Clock,
    private val warningSink: Consumer<String>,
) : Reloadable, Terminable {
    private val storeFile: File
    private val statsByKey: MutableMap<String, SectionStats> = HashMap()
    private var writesBlocked = false

    init {
        if (!dataDir.exists()) {
            dataDir.mkdirs()
        }
        storeFile = File(dataDir, DATA_FILE)
    }

    constructor(plugin: Metro) : this(
        plugin,
        PluginSettings(plugin),
        File(plugin.dataFolder, DATA_DIR),
        Clock.systemUTC(),
        Consumer { message -> plugin.logger.warning(message) },
    )

    constructor(settings: Settings?, dataDir: File?, clock: Clock?) : this(
        null,
        settings ?: throw NullPointerException("settings"),
        dataDir ?: throw NullPointerException("dataDir"),
        clock ?: throw NullPointerException("clock"),
        Consumer { },
    )

    fun getPlugin(): Metro? = plugin

    @Synchronized
    fun load() {
        if (!storeFile.exists()) {
            writesBlocked = false
            return
        }
        val yaml = YamlConfiguration()
        try {
            yaml.load(storeFile)
        } catch (ex: Exception) {
            writesBlocked = true
            throw IllegalStateException("Cannot load travel time estimates; keeping in-memory samples", ex)
        }
        try {
            val loaded = HashMap<String, SectionStats>()
            require(!yaml.contains("schema-version") || yaml.isInt("schema-version")) { "Invalid travel time schema header" }
            val schemaVersion = yaml.getInt("schema-version", 1)
            require(schemaVersion in 1..2) { "Unsupported travel time schema $schemaVersion" }
            val root = yaml.getConfigurationSection("sections")
            requireNotNull(root) { "Missing or invalid travel time sections" }
            // Legacy YAML used raw IDs as paths; recursively recover IDs containing dots.
            fun readSections(parent: ConfigurationSection, prefix: String) {
                for (name in parent.getKeys(false)) {
                    val section = requireNotNull(parent.getConfigurationSection(name)) { "Invalid travel time section $name" }
                    val rawKey = if (prefix.isEmpty()) name else "$prefix.$name"
                    if (!section.contains("mu0") && !section.contains("estimate") &&
                        !section.contains("observed_weight") && !section.contains("mean")) {
                        require(schemaVersion == 1) { "Incomplete travel time section $rawKey" }
                        readSections(section, rawKey)
                        continue
                    }
                    if (schemaVersion == 2) {
                        require(listOf("mu0", "observed_weight", "observed_mean", "observed_m2").all { section.get(it) is Number } &&
                            (section.isInt("sampleCount") || section.isLong("sampleCount")) &&
                            (section.isInt("last_decay_epoch_day") || section.isLong("last_decay_epoch_day"))) {
                            "Incomplete travel time section $rawKey"
                        }
                        val decoded = String(Base64.getUrlDecoder().decode(rawKey), Charsets.UTF_8)
                        require(encodeKey(decoded) == rawKey && decoded.contains(':') && decoded.contains("->")) { "Invalid encoded travel time key" }
                    }
                    val storedKey = if (schemaVersion >= 2) rawKey else encodeKey(rawKey)
                    loaded[storedKey] = SectionStats.fromConfig(
                    section,
                    defaultSeconds(),
                    currentEpochDay(),
                    priorStrength(),
                )
                }
            }
            readSections(root, "")
            if (schemaVersion < 2) {
                val backup = File(storeFile.parentFile, "${storeFile.name}.bak-2").toPath()
                if (!Files.exists(backup)) Files.copy(storeFile.toPath(), backup)
            }
            statsByKey.clear()
            statsByKey.putAll(loaded)
            writesBlocked = false
        } catch (ex: Exception) {
            writesBlocked = true
            throw IllegalStateException("Cannot load travel time estimates; keeping in-memory samples", ex)
        }
    }

    @Synchronized
    fun save() {
        check(!writesBlocked) { "Cannot overwrite unreadable or unsupported travel time data; repair it and load successfully first" }
        val yaml = YamlConfiguration()
        yaml.set("schema-version", 2)
        val root = yaml.createSection("sections")
        for ((key, stats) in statsByKey) {
            val section = root.createSection(key)
            stats.applyDecay(currentEpochDay(), settings.decayPerDay())
            stats.writeTo(section, priorStrength())
        }
        try {
            AtomicYamlFiles.write(storeFile, yaml)
        } catch (ex: Exception) {
            warningSink.accept("Failed to save travel time estimates: ${ex.message}")
            throw IllegalStateException("Cannot persist travel time estimates", ex)
        }
    }

    @Synchronized
    override fun reload() {
        save()
        load()
    }

    override fun close() = save()

    @Synchronized
    fun estimateSeconds(lineId: String?, fromStopId: String?, toStopId: String?): Double {
        if (!settings.enabled() || lineId.isNullOrBlank() || fromStopId.isNullOrBlank() || toStopId.isNullOrBlank()) {
            return defaultSeconds()
        }
        val stats = getOrCreate(lineId, fromStopId, toStopId)
        stats.applyDecay(currentEpochDay(), settings.decayPerDay())
        return stats.posteriorEstimate(priorStrength())
    }

    @Synchronized
    fun record(
        lineId: String?,
        fromStopId: String?,
        toStopId: String?,
        durationSeconds: Double,
        sampleWeight: Double,
    ) {
        if (!settings.enabled()) {
            return
        }
        if (lineId.isNullOrBlank() || fromStopId.isNullOrBlank() || toStopId.isNullOrBlank() ||
            !durationSeconds.isFinite() || durationSeconds <= 0.01 || durationSeconds > 600.0) {
            return
        }
        if (!sampleWeight.isFinite() || sampleWeight <= 0.0) {
            return
        }

        val stats = getOrCreate(lineId, fromStopId, toStopId)
        stats.applyDecay(currentEpochDay(), settings.decayPerDay())
        if (stats.shouldReject(durationSeconds, settings.outlierSigma())) {
            stats.considerChangedRegime(durationSeconds, sampleWeight, priorStrength())
            return
        }
        stats.clearCandidate()
        stats.record(durationSeconds, sampleWeight.coerceAtMost(MAX_WEIGHT))
    }

    private fun getOrCreate(lineId: String?, fromStopId: String?, toStopId: String?): SectionStats {
        val key = key(lineId, fromStopId, toStopId)
        return statsByKey.getOrPut(key) {
            SectionStats(defaultSeconds(), currentEpochDay())
        }
    }

    private fun currentEpochDay(): Long =
        LocalDate.now(clock.withZone(ZoneOffset.UTC)).toEpochDay()

    private fun key(lineId: String?, fromStopId: String?, toStopId: String?): String =
        encodeKey("${Objects.toString(lineId, "?")}:${Objects.toString(fromStopId, "?")}->${Objects.toString(toStopId, "?")}")

    private fun defaultSeconds(): Double = validSeconds(settings.defaultSectionSeconds(), 10.0)

    private fun priorStrength(): Double = settings.priorStrength().let {
        if (it.isFinite()) it.coerceIn(0.0, MAX_WEIGHT) else 3.0
    }

    interface Settings {
        fun enabled(): Boolean

        fun defaultSectionSeconds(): Double

        fun priorStrength(): Double

        fun outlierSigma(): Double

        fun decayPerDay(): Double
    }

    private class PluginSettings(
        private val plugin: Metro,
    ) : Settings {
        override fun enabled(): Boolean = plugin.isTravelTimeEnabled

        override fun defaultSectionSeconds(): Double = plugin.defaultSectionSeconds

        override fun priorStrength(): Double = plugin.priorStrength

        override fun outlierSigma(): Double = plugin.outlierSigma

        override fun decayPerDay(): Double = plugin.decayPerDay
    }

    private class SectionStats(
        var mu0: Double,
        currentEpochDay: Long,
    ) {
        var observedMean: Double = mu0
        var observedWeight: Double = 0.0
        var observedM2: Double = 0.0
        var sampleCount: Long = 0
        var lastDecayEpochDay: Long = currentEpochDay
        private var candidateMean = 0.0
        private var candidateCount = 0
        private var candidateWeight = 0.0

        fun clearCandidate() {
            candidateMean = 0.0
            candidateCount = 0
            candidateWeight = 0.0
        }

        // Three consecutive, mutually consistent full journeys indicate a changed
        // speed/route regime. One isolated delay must not poison the existing estimate.
        fun considerChangedRegime(duration: Double, weight: Double, priorStrength: Double) {
            if (weight < 0.5) { clearCandidate(); return }
            if (candidateCount == 0 || abs(duration - candidateMean) > max(1.0, candidateMean * 0.2)) {
                candidateMean = duration
                candidateCount = 1
                candidateWeight = weight.coerceAtMost(MAX_WEIGHT / 3)
                return
            }
            val acceptedWeight = weight.coerceAtMost(MAX_WEIGHT / 3)
            candidateMean += (duration - candidateMean) * acceptedWeight / (candidateWeight + acceptedWeight)
            candidateWeight += acceptedWeight
            candidateCount++
            if (candidateCount >= 3) {
                // Carry the last learned prediction forward as the new regime's
                // prior. Reusing the original default after dropping old evidence
                // can move the prediction away from three confirmed new journeys.
                mu0 = posteriorEstimate(priorStrength)
                observedMean = candidateMean
                observedWeight = candidateWeight
                observedM2 = 0.0
                sampleCount = if (sampleCount > Long.MAX_VALUE - candidateCount) Long.MAX_VALUE else sampleCount + candidateCount
                clearCandidate()
            }
        }

        fun writeTo(section: ConfigurationSection, priorStrength: Double) {
            section.set("mu0", mu0)
            section.set("estimate", posteriorEstimate(priorStrength))
            section.set("sampleCount", sampleCount)
            section.set("observed_mean", observedMean)
            section.set("observed_weight", observedWeight)
            section.set("observed_m2", observedM2)
            section.set("last_decay_epoch_day", lastDecayEpochDay)
            section.set("candidate_mean", candidateMean)
            section.set("candidate_count", candidateCount)
            section.set("candidate_weight", candidateWeight)
        }

        fun applyDecay(currentEpochDay: Long, decayPerDay: Double) {
            if (currentEpochDay <= lastDecayEpochDay) {
                return
            }
            val daysElapsed = currentEpochDay - lastDecayEpochDay
            lastDecayEpochDay = currentEpochDay
            clearCandidate()

            if (observedWeight <= 0.0) {
                observedWeight = 0.0
                observedM2 = 0.0
                observedMean = mu0
                return
            }

            val retention = if (decayPerDay.isFinite()) decayPerDay.coerceIn(0.0, 1.0) else 1.0
            val factor = retention.pow(daysElapsed.toDouble())
            observedWeight *= factor
            observedM2 *= factor

            if (observedWeight <= MIN_OBSERVED_WEIGHT) {
                observedWeight = 0.0
                observedM2 = 0.0
                observedMean = mu0
            }
        }

        fun shouldReject(durationSeconds: Double, sigmaThreshold: Double): Boolean {
            if (!sigmaThreshold.isFinite() || sigmaThreshold <= 0.0) {
                return false
            }
            if (sampleCount < 2 || observedWeight < 2.0) {
                return false
            }
            val variance = observedM2 / observedWeight
            // A zero empirical variance must not admit arbitrary delays. The floor also
            // permits normal timing jitter rather than permanently freezing a section.
            val standardDeviation = max(sqrt(variance), max(1.0, observedMean * 0.1))
            return abs(durationSeconds - observedMean) > sigmaThreshold * standardDeviation
        }

        fun record(durationSeconds: Double, sampleWeight: Double) {
            if (observedWeight + sampleWeight > MAX_WEIGHT) {
                val retention = (MAX_WEIGHT - sampleWeight) / observedWeight
                observedWeight *= retention
                observedM2 *= retention
            }
            if (observedWeight <= 0.0) {
                observedMean = durationSeconds
                observedWeight = sampleWeight
                observedM2 = 0.0
                if (sampleCount < Long.MAX_VALUE) sampleCount++
                return
            }

            val newTotalWeight = observedWeight + sampleWeight
            val delta = durationSeconds - observedMean
            observedMean += (sampleWeight / newTotalWeight) * delta
            val delta2 = durationSeconds - observedMean
            observedM2 += sampleWeight * delta * delta2
            observedWeight = newTotalWeight
            if (sampleCount < Long.MAX_VALUE) sampleCount++
        }

        fun posteriorEstimate(priorStrength: Double): Double {
            val effectivePrior = max(0.0, priorStrength)
            if (observedWeight <= 0.0) {
                return mu0
            }
            return ((effectivePrior * mu0) + (observedWeight * observedMean)) /
                (effectivePrior + observedWeight)
        }

        companion object {
            fun fromConfig(
                section: ConfigurationSection,
                defaultSectionSeconds: Double,
                currentEpochDay: Long,
                priorStrength: Double,
            ): SectionStats {
                val mu0 = validSeconds(section.getDouble("mu0", defaultSectionSeconds), defaultSectionSeconds)
                val stats = SectionStats(mu0, currentEpochDay)
                stats.sampleCount = max(0L, section.getLong("sampleCount", 0L))

                if (section.contains("observed_weight") ||
                    section.contains("observed_mean") ||
                    section.contains("observed_m2")
                ) {
                    stats.observedWeight = finiteNonNegative(section.getDouble("observed_weight", 0.0)).coerceAtMost(MAX_WEIGHT)
                    stats.observedMean = validSeconds(section.getDouble("observed_mean", mu0), mu0)
                    stats.observedM2 = finiteNonNegative(section.getDouble("observed_m2", 0.0)).coerceAtMost(MAX_WEIGHT * 360000.0)
                    stats.lastDecayEpochDay = section.getLong("last_decay_epoch_day", currentEpochDay).coerceAtMost(currentEpochDay)
                    val candidate = section.getDouble("candidate_mean", 0.0)
                    val count = section.getInt("candidate_count", 0)
                    val weight = section.getDouble("candidate_weight", 0.0)
                    if (candidate.isFinite() && candidate > 0.01 && candidate <= 600.0 &&
                        count in 1..2 && weight.isFinite() && weight > 0 && weight <= MAX_WEIGHT) {
                        stats.candidateMean = candidate
                        stats.candidateCount = count
                        stats.candidateWeight = weight
                    }
                    return stats
                }

                if (section.contains("estimate")) {
                    stats.observedWeight = stats.sampleCount.toDouble().coerceAtMost(MAX_WEIGHT)
                    val posterior = validSeconds(section.getDouble("estimate", mu0), mu0)
                    // Legacy estimate is already a posterior, not an observation mean.
                    stats.observedMean = if (stats.observedWeight > 0.0) {
                        validSeconds((posterior * (priorStrength + stats.observedWeight) - priorStrength * mu0) /
                            stats.observedWeight, posterior)
                    } else mu0
                    stats.observedM2 = 0.0
                    stats.lastDecayEpochDay = currentEpochDay
                    return stats
                }

                if (section.contains("mean")) {
                    stats.observedMean = validSeconds(section.getDouble("mean", mu0), mu0)
                    stats.observedWeight = finiteNonNegative(section.getDouble("weight", 0.0)).coerceAtMost(MAX_WEIGHT)
                    stats.observedM2 = 0.0
                    stats.lastDecayEpochDay = currentEpochDay
                }
                return stats
            }
        }
    }

    companion object {
        private const val DATA_DIR = "data"
        private const val DATA_FILE = "travel_times.yml"
        private const val MIN_OBSERVED_WEIGHT = 1.0e-9
        private const val MAX_WEIGHT = 1.0e6

        private fun encodeKey(raw: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))

        private fun validSeconds(value: Double, fallback: Double): Double =
            if (value.isFinite() && value > 0.01 && value <= 600.0) value else fallback

        private fun finiteNonNegative(value: Double): Double =
            if (value.isFinite() && value >= 0.0) value else 0.0
    }
}
