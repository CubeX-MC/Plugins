package org.cubexmc.metro.train;

import static org.mockito.Mockito.*;
import java.util.List;
import org.bukkit.NamespacedKey;
import org.cubexmc.metro.Metro;
import org.cubexmc.metro.control.TrainControlMode;
import org.cubexmc.metro.estimation.TravelTimeEstimator;
import org.cubexmc.metro.model.Line;
import org.cubexmc.metro.model.Stop;
import org.cubexmc.metro.service.LineService;
import org.junit.jupiter.api.Test;

class TrainTravelSampleTest {
    @Test void recordsTerminalSegmentExactlyOnceAfterNavigationResetsTarget() {
        checkArrival(List.of("a", "b"), 0, 1, false, "a", "b");
    }

    @Test void recordsLoopClosingSegmentUsingOriginalEndpoints() {
        checkArrival(List.of("a", "b", "a"), 1, 2, true, "b", "a");
    }

    @Test void recordsIntermediateStopAfterNavigationResetsTarget() {
        checkArrival(List.of("a", "b", "c"), 0, 1, false, "a", "b");
    }

    @Test void lowTpsRecordsElapsedWallTimeRatherThanAssumingTwentyTicksPerSecond() {
        checkArrival(List.of("a", "b"), 0, 1, false, "a", "b", 20.0);
    }

    private void checkArrival(List<String> stops, int from, int to, boolean loop, String fromId, String toId) {
        checkArrival(stops, from, to, loop, fromId, toId, 10.0);
    }

    private void checkArrival(List<String> stops, int from, int to, boolean loop, String fromId, String toId, double seconds) {
        Metro plugin = mock(Metro.class);
        TravelTimeEstimator estimator = mock(TravelTimeEstimator.class);
        when(plugin.getTravelTimeEstimator()).thenReturn(estimator);
        when(plugin.isUseUnboardedSamples()).thenReturn(true);
        when(plugin.getUnboardedSampleWeight()).thenReturn(0.5);
        LineService service = mock(LineService.class);
        when(service.getPlugin()).thenReturn(plugin);
        when(service.getLineId()).thenReturn("red");
        when(service.getTrainKey()).thenReturn(mock(NamespacedKey.class));
        when(service.isLoopLine()).thenReturn(loop);
        Line line = mock(Line.class);
        when(line.getControlMode()).thenReturn(TrainControlMode.REACTIVE);
        java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong();
        TrainInstance train = new TrainInstance(service, line, new TrainConsist(), stops, 0, 20, clock::get);
        train.getNavigator().setCurrentIndex(from);
        train.getNavigator().setTargetIndex(to);
        train.setState(TrainInstance.TrainState.MOVING, 20);
        train.onSegmentStart(20);
        clock.set((long) (seconds * 1_000_000_000L));
        org.junit.jupiter.api.Assertions.assertEquals(seconds, train.getSegmentElapsedSeconds(220), 1e-9);
        train.handleArrival(new Stop(toId, toId), 220);
        train.tryRecordTravelTimeSample(220);
        verify(estimator, times(1)).record("red", fromId, toId, seconds, 0.5);
    }
}
