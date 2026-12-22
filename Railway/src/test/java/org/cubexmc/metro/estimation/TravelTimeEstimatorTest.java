package org.cubexmc.metro.estimation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TravelTimeEstimatorTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

    @TempDir
    File tempDir;

    @Test
    void shouldPersistAndReloadWeightedEstimate() {
        TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 60.0, 1.0);

        assertEquals(37.5, estimator.estimateSeconds("red", "a", "b"), 1.0e-9);
        estimator.save();

        TravelTimeEstimator reloaded = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        reloaded.load();
        assertEquals(37.5, reloaded.estimateSeconds("red", "a", "b"), 1.0e-9);
    }

    @Test
    void shouldIgnoreInvalidDurationsAndWeights() {
        TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);

        estimator.record("red", "a", "b", 0.01, 1.0);
        estimator.record("red", "a", "b", 601.0, 1.0);
        estimator.record("red", "a", "b", 60.0, 0.0);
        estimator.record("red", "a", "b", Double.NaN, 1.0);
        estimator.record("red", "a", "b", 60.0, Double.NaN);
        estimator.record("red", "a", "b", 60.0, Double.POSITIVE_INFINITY);

        assertEquals(30.0, estimator.estimateSeconds("red", "a", "b"), 1.0e-9);
    }

    @Test
    void shouldKeepDottedSectionIdsSeparateAcrossPersistence() {
        TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        estimator.record("red.branch", "a.platform", "b", 60.0, 1.0);
        estimator.record("red", "a", "b", 20.0, 1.0);
        estimator.save();
        TravelTimeEstimator reloaded = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        reloaded.load();
        assertEquals(37.5, reloaded.estimateSeconds("red.branch", "a.platform", "b"), 1.0e-9);
        assertEquals(27.5, reloaded.estimateSeconds("red", "a", "b"), 1.0e-9);
    }

    @Test
    void shouldPreserveLegacyPosteriorInsteadOfApplyingPriorTwice() throws Exception {
        Files.writeString(new File(tempDir, "travel_times.yml").toPath(),
                "sections:\n  red:a->b:\n    mu0: 30.0\n    estimate: 37.5\n    sampleCount: 1\n");
        TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        estimator.load();
        assertEquals(37.5, estimator.estimateSeconds("red", "a", "b"), 1.0e-9);
        File backup = new File(tempDir, "travel_times.yml.bak-2");
        assertTrue(backup.isFile());
        String legacy = Files.readString(backup.toPath());
        estimator.save();
        estimator.load();
        assertEquals(37.5, estimator.estimateSeconds("red", "a", "b"), 1.0e-9);
        assertEquals(legacy, Files.readString(backup.toPath()));
    }

    @Test
    void shouldApplyDailyRetentionOnlyOnceAndKeepPosteriorFinite() {
        FixedSettings settings = new FixedSettings() {
            @Override public double decayPerDay() { return 0.5; }
        };
        TravelTimeEstimator estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 60, 1);
        estimator.save();
        Clock tomorrow = Clock.fixed(Instant.EPOCH.plusSeconds(86400), ZoneOffset.UTC);
        TravelTimeEstimator reloaded = new TravelTimeEstimator(settings, tempDir, tomorrow);
        reloaded.load();
        assertEquals(120.0 / 3.5, reloaded.estimateSeconds("red", "a", "b"), 1e-9);
        assertEquals(120.0 / 3.5, reloaded.estimateSeconds("red", "a", "b"), 1e-9);
    }

    @Test
    void shouldRejectOutlierEvenAfterRepeatedIdenticalSamples() {
        FixedSettings settings = new FixedSettings() {
            @Override public double outlierSigma() { return 4; }
        };
        TravelTimeEstimator estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 30, 1);
        estimator.record("red", "a", "b", 30, 1);
        estimator.record("red", "a", "b", 500, 1);
        assertEquals(30, estimator.estimateSeconds("red", "a", "b"), 1e-9);
    }

    @Test
    void shouldAdaptToThreeConsistentChangedJourneysAcrossRestart() {
        FixedSettings settings = new FixedSettings() {
            @Override public double outlierSigma() { return 4; }
        };
        TravelTimeEstimator estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 30, 1);
        estimator.record("red", "a", "b", 30, 1);
        estimator.record("red", "a", "b", 60, 1);
        estimator.record("red", "a", "b", 60, 1);
        assertEquals(30, estimator.estimateSeconds("red", "a", "b"), 1e-9);
        estimator.save();
        TravelTimeEstimator reloaded = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        reloaded.load();
        reloaded.record("red", "a", "b", 60, 1);
        assertEquals(45, reloaded.estimateSeconds("red", "a", "b"), 1e-9);
    }

    @Test
    void changedRegimeShouldMoveTowardConfirmedJourneysInsteadOfReturningToStaleDefault() {
        FixedSettings settings = new FixedSettings() {
            @Override public double defaultSectionSeconds() { return 100; }
            @Override public double outlierSigma() { return 4; }
        };
        TravelTimeEstimator estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        for (int i = 0; i < 24; i++) estimator.record("red", "a", "b", 30, 1);
        double before = estimator.estimateSeconds("red", "a", "b");
        estimator.record("red", "a", "b", 10, 1);
        estimator.record("red", "a", "b", 10, 1);
        assertEquals(before, estimator.estimateSeconds("red", "a", "b"), 1e-9);
        estimator.save();
        estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        estimator.load();
        estimator.record("red", "a", "b", 10, 1);
        double changed = estimator.estimateSeconds("red", "a", "b");
        assertTrue(changed >= 10 && changed < before, "A confirmed faster regime must move ETA toward its observations");
        assertEquals((before + 10) / 2, changed, 1e-9);
        estimator.save();
        estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        estimator.load();
        assertEquals(changed, estimator.estimateSeconds("red", "a", "b"), 1e-9);
        for (int i = 0; i < 24; i++) estimator.record("red", "a", "b", 10, 1);
        assertTrue(Math.abs(estimator.estimateSeconds("red", "a", "b") - 10) < 3);
    }

    @Test
    void shouldNotTreatLowWeightOrAlternatingOutliersAsChangedRegime() {
        FixedSettings settings = new FixedSettings() {
            @Override public double outlierSigma() { return 4; }
        };
        TravelTimeEstimator estimator = new TravelTimeEstimator(settings, tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 30, 1);
        estimator.record("red", "a", "b", 30, 1);
        for (int i = 0; i < 10; i++) estimator.record("red", "a", "b", 500, 0.2);
        for (int i = 0; i < 10; i++) estimator.record("red", "a", "b", i % 2 == 0 ? 100 : 500, 1);
        assertEquals(30, estimator.estimateSeconds("red", "a", "b"), 1e-9);
    }

    @Test
    void shouldNotClearInMemorySamplesWhenLoadingMalformedYaml() throws Exception {
        TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 60, 1);
        Files.writeString(new File(tempDir, "travel_times.yml").toPath(), "sections: [broken\n");
        assertThrows(IllegalStateException.class, estimator::load);
        assertEquals(37.5, estimator.estimateSeconds("red", "a", "b"), 1e-9);
        assertThrows(IllegalStateException.class, estimator::save);
    }

    @Test
    void shouldRejectFutureSchemaWithoutLosingInMemoryEstimates() throws Exception {
        TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
        estimator.record("red", "a", "b", 60, 1);
        Files.writeString(new File(tempDir, "travel_times.yml").toPath(), "schema-version: 99\nsections: {}\n");
        assertThrows(IllegalStateException.class, estimator::load);
        assertEquals(37.5, estimator.estimateSeconds("red", "a", "b"), 1e-9);
        assertThrows(IllegalStateException.class, estimator::close);
    }

    @Test
    void shouldPreserveSamplesAndFileForStructurallyInvalidYaml() throws Exception {
        for (String data : new String[]{"schema-version: two\nsections: {}\n", "schema-version: 2\n",
                "schema-version: 2\nsections: []\n", "schema-version: 2\nsections:\n  broken: 42\n",
                "schema-version: 2\nsections:\n  broken:\n    mu0: 30\n"}) {
            TravelTimeEstimator estimator = new TravelTimeEstimator(new FixedSettings(), tempDir, FIXED_CLOCK);
            estimator.record("red", "a", "b", 60, 1);
            var file = new File(tempDir, "travel_times.yml").toPath();
            Files.writeString(file, data);
            assertThrows(IllegalStateException.class, estimator::load);
            assertEquals(37.5, estimator.estimateSeconds("red", "a", "b"), 1e-9);
            assertThrows(IllegalStateException.class, estimator::save);
            assertEquals(data, Files.readString(file));
        }
    }

    private static class FixedSettings implements TravelTimeEstimator.Settings {
        @Override
        public boolean enabled() { return true; }

        @Override
        public double defaultSectionSeconds() { return 30.0; }

        @Override
        public double priorStrength() { return 3.0; }

        @Override
        public double outlierSigma() { return 0.0; }

        @Override
        public double decayPerDay() { return 1.0; }
    }
}
