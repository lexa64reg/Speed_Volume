package ru.speedvolume.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class SpeedFilterTest {
    @Test public void needsTwoFreshSamplesBeforeEnablingAutomation() {
        SpeedFilter filter = new SpeedFilter();
        assertTrue(filter.accept(10, 5, 0.2, 1_000, 1_000));
        assertFalse(filter.ready(1_000));
        assertTrue(filter.accept(10, 5, 0.2, 2_000, 2_000));
        assertTrue(filter.ready(2_000));
        assertEquals(36, filter.speedKmh(), 0.001);
    }

    @Test public void staleFixFreezesAutomationInsteadOfPretendingCarStopped() {
        SpeedFilter filter = readyFilter();
        assertFalse(filter.ready(10_000));
        assertEquals(36, filter.speedKmh(), 0.001);
    }

    @Test public void lostSignalRequiresTwoNewSamplesToResume() {
        SpeedFilter filter = readyFilter();
        assertTrue(filter.accept(20, 5, 0.1, 12_000, 12_000));
        assertFalse(filter.ready(12_000));
        assertTrue(filter.accept(20, 5, 0.1, 13_000, 13_000));
        assertTrue(filter.ready(13_000));
        assertEquals(72, filter.speedKmh(), 0.001);
    }

    @Test public void confirmedSpeedAfterSignalLossStartsFromTheNewReading() {
        SpeedFilter filter = readyFilter();
        assertTrue(filter.accept(25, 5, 0.1, 120_000, 120_000));
        assertFalse(filter.ready(120_000));
        assertTrue(filter.accept(15, 5, 0.1, 121_000, 121_000));
        assertTrue(filter.ready(121_000));
        assertEquals(54, filter.speedKmh(), 0.001);
    }

    @Test public void rejectsStaleReorderedAndFutureFixes() {
        SpeedFilter filter = readyFilter();
        assertFalse(filter.accept(10, 5, 0.1, 1_900, 2_100));
        assertFalse(filter.accept(10, 5, 0.1, 3_000, 7_000));
        assertFalse(filter.accept(10, 5, 0.1, 9_000, 7_000));
        assertEquals(36, filter.speedKmh(), 0.001);
    }

    @Test public void rejectsPoorAccuracyAndSpeedSpikes() {
        SpeedFilter filter = readyFilter();
        assertFalse(filter.accept(40, 5, 0.1, 3_000, 3_000));
        assertFalse(filter.accept(10, 80, 0.1, 3_000, 3_000));
        assertFalse(filter.accept(10, 5, 4, 3_000, 3_000));
        assertFalse(filter.accept(Double.NaN, 5, 0.1, 3_000, 3_000));
        assertFalse(filter.accept(-1, 5, 0.1, 3_000, 3_000));
    }

    @Test public void smoothsSpeedRatherThanJumpingToNewMeasurement() {
        SpeedFilter filter = readyFilter();
        assertTrue(filter.accept(15, 5, 0.1, 3_000, 3_000));
        assertTrue(filter.speedKmh() > 36);
        assertTrue(filter.speedKmh() < 54);
    }

    @Test public void supportsGpsWithoutReportedSpeedAccuracy() {
        SpeedFilter filter = new SpeedFilter();
        assertTrue(filter.accept(10, 5, Double.NaN, 1_000, 1_000));
    }

    @Test public void stationaryGpsNoiseDoesNotCreateSpeed() {
        SpeedFilter filter = new SpeedFilter();
        filter.accept(0.5, 5, 0.2, 1_000, 1_000);
        filter.accept(0.6, 5, 0.2, 2_000, 2_000);
        assertEquals(0, filter.speedKmh(), 0.001);
    }

    @Test public void disablingGpsImmediatelyInvalidatesOldSpeed() {
        SpeedFilter filter = readyFilter();
        filter.invalidate();
        assertFalse(filter.ready(2_001));
        assertFalse(filter.hasFix());
    }

    private static SpeedFilter readyFilter() {
        SpeedFilter filter = new SpeedFilter();
        filter.accept(10, 5, 0.1, 1_000, 1_000);
        filter.accept(10, 5, 0.1, 2_000, 2_000);
        return filter;
    }
}

