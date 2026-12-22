package org.cubexmc.metro.train;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ArrivalHeuristicsTest {

    @Test
    void shouldRequireAccurateDockingAtEverySpeed() {
        assertEquals(0.25, ArrivalHeuristics.thresholdBlocks(0.0));
        assertEquals(0.25, ArrivalHeuristics.thresholdBlocks(1.2));
        assertTrue(ArrivalHeuristics.shouldArrive(0.0625, 0.4));
        assertFalse(ArrivalHeuristics.shouldArrive(0.09, 0.4));
    }
}
