package ru.speedvolume.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class VolumeRampTest {
    @Test public void changesByOnePercentAtConfiguredInterval() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(-1, ramp.next(1_000, 50, false, 90, true, 2_000, 1_000));
        assertEquals(51, ramp.next(2_000, 50, false, 90, true, 2_000, 1_000));
        assertEquals(-1, ramp.next(3_000, 51, false, 90, true, 2_000, 1_000));
        assertEquals(52, ramp.next(4_000, 51, false, 90, true, 2_000, 1_000));
    }

    @Test public void fineAndroidScaleMovesByOneDisplayedPercent() {
        VolumeRamp ramp = new VolumeRamp(75, false, 0, 150);
        int current = 75;
        int percent = 50;
        for (long time = 2_000; time <= 6_500; time += 500) {
            int next = ramp.next(time, current, false, 120, true, 500, 500);
            assertTrue(next > current);
            assertTrue(next - current <= 2);
            assertEquals(++percent, Math.round(next * 100.0 / 150));
            current = next;
        }
    }

    @Test public void fineScaleDecreaseMovesByOneDisplayedPercent() {
        VolumeRamp ramp = new VolumeRamp(120, false, 0, 150);
        int current = 120;
        int percent = 80;
        for (long time = 2_000; time <= 6_500; time += 500) {
            int next = ramp.next(time, current, false, 38, true, 500, 500);
            assertTrue(next < current);
            assertTrue(current - next <= 2);
            assertEquals(--percent, Math.round(next * 100.0 / 150));
            current = next;
        }
    }

    @Test public void nonzeroMinimumIsIncludedInPercentMapping() {
        VolumeRamp ramp = new VolumeRamp(110, false, 10, 210);
        assertEquals(112, ramp.next(2_000, 110, false, 190, true, 500, 500));
        assertEquals(110, ramp.next(2_500, 112, false, 20, true, 500, 500));
    }

    @Test public void coarseAndroidScaleUsesItsSmallestAvailableIndex() {
        VolumeRamp ramp = new VolumeRamp(5, false, 0, 15);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 500, 500));
    }

    @Test public void declineNeverCommandsBelowCurveFloor() {
        VolumeCurve curve = VolumeCurve.defaults();
        VolumeRamp ramp = new VolumeRamp(120, false, 0, 150);
        int current = 120;
        int target = curve.targetIndex(0, 0, 150, current);
        assertEquals(38, target);
        for (long time = 2_000; time <= 60_000; time += 500) {
            int next = ramp.next(time, current, false, target, true, 500, 500);
            if (next >= 0) {
                assertTrue(next >= target);
                assertTrue(next < current);
                current = next;
            }
        }
        assertEquals(target, current);
        assertTrue(current * 100.0 / 150 >= 25);
    }

    @Test public void lastStepStopsExactlyAtTargetInsteadOfOvershooting() {
        VolumeRamp up = new VolumeRamp(100, false, 0, 200);
        assertEquals(101, up.next(2_000, 100, false, 101, true, 500, 500));
        VolumeRamp down = new VolumeRamp(100, false, 0, 200);
        assertEquals(99, down.next(2_000, 100, false, 99, true, 500, 500));
        assertEquals(-1, down.next(2_500, 99, false, 99, true, 500, 500));
    }

    @Test public void externalButtonChangeHasNoTwentySecondPause() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(41, ramp.next(3_000, 40, false, 90, true, 500, 500));
        assertEquals(42, ramp.next(3_500, 41, false, 90, true, 500, 500));
    }

    @Test public void externalChangeDuringOwnWriteRebasesAtNormalInterval() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 500, 500);
        assertEquals(-1, ramp.next(2_200, 43, false, 90, true, 500, 500));
        assertEquals(44, ramp.next(2_500, 43, false, 90, true, 500, 500));
    }

    @Test public void delayedBluetoothChangeDoesNotIntroduceManualHold() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 1_000, 1_000);
        ramp.next(2_500, 51, false, 90, true, 1_000, 1_000);
        assertEquals(54, ramp.next(3_000, 53, false, 90, true, 1_000, 1_000));
    }

    @Test public void manualMuteNeverGetsAutomaticallyUnmuted() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(3_000, 0, true, 90, true, 500, 500);
        assertTrue(ramp.userMuted());
        assertEquals(-1, ramp.next(600_000, 0, true, 90, true, 500, 500));
        assertEquals(4, ramp.next(601_000, 3, false, 90, true, 500, 500));
        assertFalse(ramp.userMuted());
    }

    @Test public void initialMutedVolumeIsPreserved() {
        VolumeRamp ramp = new VolumeRamp(0, true);
        assertEquals(-1, ramp.next(50_000, 0, true, 90, true, 500, 500));
    }

    @Test public void hardwareMuteWithoutIndexChangeIsPreserved() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 500, 500);
        assertEquals(-1, ramp.next(2_100, 50, true, 90, true, 500, 500));
        assertTrue(ramp.userMuted());
        assertEquals(-1, ramp.next(50_000, 50, true, 90, true, 500, 500));
        assertEquals(51, ramp.next(51_000, 50, false, 90, true, 500, 500));
    }

    @Test public void zeroInTheCurveCanResumeAtHigherSpeed() {
        VolumeRamp ramp = new VolumeRamp(1, false);
        assertEquals(0, ramp.next(2_000, 1, false, 0, true, 500, 500));
        assertEquals(-1, ramp.next(2_500, 0, true, 0, true, 500, 500));
        assertFalse(ramp.userMuted());
        assertEquals(1, ramp.next(3_000, 0, true, 50, true, 500, 500));
    }

    @Test public void asynchronousAudioWriteDoesNotCauseRepeatedSteps() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(51, ramp.next(2_000, 50, false, 90, true, 500, 500));
        assertEquals(-1, ramp.next(2_500, 50, false, 90, true, 500, 500));
        assertEquals(52, ramp.next(3_000, 51, false, 90, true, 500, 500));
        assertEquals(1, ramp.appliedWrites());
    }

    @Test public void ignoredAbsoluteCommandIsReportedWithoutCoarseFallback() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(51, ramp.next(2_000, 50, false, 90, true, 500, 500));
        assertEquals(-1, ramp.next(4_000, 50, false, 90, true, 500, 500));
        assertEquals(1, ramp.unconfirmedWrites());
        assertEquals(0, ramp.appliedWrites());
        assertEquals(-1, ramp.next(8_999, 50, false, 90, true, 500, 500));
        assertEquals(51, ramp.next(9_000, 50, false, 90, true, 500, 500));
        assertEquals(52, ramp.next(9_500, 51, false, 90, true, 500, 500));
        assertEquals(0, ramp.unconfirmedWrites());
    }

    @Test public void thrownAudioErrorHasBoundedRetryDelay() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 500, 500);
        ramp.writeFailed(50, 2_000);
        assertEquals(1, ramp.rejectedWrites());
        assertEquals(-1, ramp.next(11_999, 50, false, 90, true, 500, 500));
        assertEquals(51, ramp.next(12_000, 50, false, 90, true, 500, 500));
    }

    @Test public void bluetoothLossOrStaleGpsPreventsAllWrites() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(-1, ramp.next(5_000, 50, false, 90, false, 500, 500));
        assertEquals(-1, ramp.next(10_000, 50, false, -1, true, 500, 500));
    }

    @Test public void routeChangeUsesNewRouteVolumeAndMute() {
        VolumeRamp ramp = new VolumeRamp(80, false);
        ramp.resync(0, true, 30_000);
        assertEquals(-1, ramp.next(40_000, 0, true, 90, true, 500, 500));
        assertTrue(ramp.userMuted());
    }

    @Test public void halfSecondDecreaseIsIndependentOfSlowerIncrease() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(51, ramp.next(2_000, 50, false, 90, true, 2_000, 500));
        assertEquals(50, ramp.next(2_500, 51, false, 20, true, 2_000, 500));
        assertEquals(-1, ramp.next(3_000, 50, false, 90, true, 2_000, 500));
        assertEquals(51, ramp.next(4_500, 50, false, 90, true, 2_000, 500));
    }

    @Test public void slowDecreaseDoesNotBorrowFastIncreaseInterval() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(51, ramp.next(2_000, 50, false, 90, true, 500, 5_000));
        assertEquals(-1, ramp.next(3_000, 51, false, 20, true, 500, 5_000));
        assertEquals(50, ramp.next(7_000, 51, false, 20, true, 500, 5_000));
        assertEquals(51, ramp.next(7_500, 50, false, 90, true, 500, 5_000));
    }

    @Test public void changedIntervalAppliesWithoutRestart() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 5_000, 500);
        assertEquals(-1, ramp.next(2_500, 51, false, 90, true, 5_000, 500));
        assertEquals(52, ramp.next(3_000, 51, false, 90, true, 500, 500));
    }

    @Test public void intermediateCallbacksDoNotPostponeHalfSecondDeadline() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 500, 500);
        assertEquals(500, ramp.nextCheckDelayMs(2_000, 50, 90, true, 500, 500));
        ramp.next(2_200, 51, false, 90, true, 500, 500);
        assertEquals(300, ramp.nextCheckDelayMs(2_200, 51, 90, true, 500, 500));
        assertEquals(52, ramp.next(2_500, 51, false, 90, true, 500, 500));
    }

    @Test public void idleAndAtTargetDoNotSpeedUpChecks() {
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(1_000, ramp.nextCheckDelayMs(50_000, 50, 90, false, 500, 500));
        assertEquals(1_000, ramp.nextCheckDelayMs(50_000, 50, 50, true, 500, 500));
    }

    @Test public void fixedRangeAndOutOfRangeTargetsNeverWrite() {
        VolumeRamp fixed = new VolumeRamp(5, false, 5, 5);
        assertEquals(-1, fixed.next(5_000, 5, false, 5, true, 500, 500));
        VolumeRamp bounded = new VolumeRamp(5, false, 0, 15);
        assertEquals(-1, bounded.next(5_000, 5, false, 16, true, 500, 500));
    }

    @Test public void routeWithChangedScaleRequiresNewRamp() {
        VolumeRamp previous = new VolumeRamp(75, false, 0, 150);
        assertTrue(previous.rangeMatches(0, 150));
        assertFalse(previous.rangeMatches(0, 100));
        VolumeRamp replacement = new VolumeRamp(75, false, 0, 100);
        assertEquals(76, replacement.next(2_000, 75, false, 90, true, 500, 500));
    }
}
