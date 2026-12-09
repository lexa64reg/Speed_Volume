package ru.speedvolume.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class VolumeRampTest {
    @Test public void changesOnlyOneStepAtConfiguredInterval() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(-1, ramp.next(1_000, 5, false, 12, true, 2_000, 2_000));
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 2_000, 2_000));
        assertEquals(-1, ramp.next(3_000, 6, false, 12, true, 2_000, 2_000));
        assertEquals(7, ramp.next(4_000, 6, false, 12, true, 2_000, 2_000));
    }

    @Test public void bluetoothLossOrStaleGpsPreventsAllWrites() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(-1, ramp.next(5_000, 5, false, 12, false, 2_000, 2_000));
        assertEquals(-1, ramp.next(10_000, 5, false, -1, true, 2_000, 2_000));
    }

    @Test public void manualVolumeChangeHasPriorityForTwentySeconds() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(-1, ramp.next(3_000, 4, false, 12, true, 2_000, 2_000));
        assertEquals(20_000, ramp.manualRemaining(3_000));
        assertEquals(-1, ramp.next(22_999, 4, false, 12, true, 2_000, 2_000));
        assertEquals(5, ramp.next(23_000, 4, false, 12, true, 2_000, 2_000));
    }

    @Test public void manualMuteNeverGetsAutomaticallyUnmuted() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        ramp.next(3_000, 0, true, 12, true, 2_000, 2_000);
        assertTrue(ramp.userMuted());
        assertEquals(-1, ramp.next(600_000, 0, true, 12, true, 2_000, 2_000));
        ramp.next(601_000, 3, false, 12, true, 2_000, 2_000);
        assertFalse(ramp.userMuted());
        assertEquals(-1, ramp.next(610_000, 3, false, 12, true, 2_000, 2_000));
        assertEquals(4, ramp.next(621_000, 3, false, 12, true, 2_000, 2_000));
    }

    @Test public void initialMutedVolumeIsPreserved() {
        VolumeRamp ramp = new VolumeRamp(0, true);
        assertEquals(-1, ramp.next(50_000, 0, true, 12, true, 2_000, 2_000));
    }

    @Test public void hardwareMuteWithoutIndexChangeIsPreserved() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(-1, ramp.next(5_000, 5, true, 12, true, 2_000, 2_000));
        assertTrue(ramp.userMuted());
        assertEquals(-1, ramp.next(50_000, 5, true, 12, true, 2_000, 2_000));
        assertEquals(-1, ramp.next(51_000, 5, false, 12, true, 2_000, 2_000));
        assertEquals(6, ramp.next(71_000, 5, false, 12, true, 2_000, 2_000));
    }

    @Test public void zeroInTheCurveCanResumeAtHigherSpeed() {
        VolumeRamp ramp = new VolumeRamp(1, false);
        assertEquals(0, ramp.next(2_000, 1, false, 0, true, 2_000, 2_000));
        assertEquals(-1, ramp.next(3_000, 0, true, 0, true, 2_000, 2_000));
        assertFalse(ramp.userMuted());
        assertEquals(1, ramp.next(4_000, 0, true, 5, true, 2_000, 2_000));
    }

    @Test public void asynchronousAudioWriteDoesNotCauseRepeatedSteps() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 1_000, 1_000));
        assertEquals(-1, ramp.next(3_000, 5, false, 12, true, 1_000, 1_000));
        assertEquals(7, ramp.next(3_500, 6, false, 12, true, 1_000, 1_000));
        assertEquals(0, ramp.manualRemaining(3_500));
    }

    @Test public void platformRejectedWriteBacksOff() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 2_000, 2_000));
        assertEquals(-1, ramp.next(4_000, 5, false, 12, true, 2_000, 2_000));
        assertEquals(-1, ramp.next(8_999, 5, false, 12, true, 2_000, 2_000));
        assertEquals(6, ramp.next(9_000, 5, false, 12, true, 2_000, 2_000));
    }

    @Test public void routeChangeUsesNewRouteVolumeInsteadOfOldRouteTarget() {
        VolumeRamp ramp = new VolumeRamp(8, false);
        ramp.resync(0, true, 30_000);
        assertEquals(-1, ramp.next(40_000, 0, true, 12, true, 2_000, 2_000));
        assertTrue(ramp.userMuted());
    }

    @Test public void followsLowerTargetInSingleSteps() {
        VolumeRamp ramp = new VolumeRamp(9, false);
        assertEquals(8, ramp.next(2_000, 9, false, 3, true, 2_000, 2_000));
        assertEquals(7, ramp.next(4_000, 8, false, 3, true, 2_000, 2_000));
    }

    @Test public void fastDecreaseDoesNotWaitForSlowIncreaseInterval() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 5_000, 1_000));
        assertEquals(5, ramp.next(3_000, 6, false, 2, true, 5_000, 1_000));
        assertEquals(4, ramp.next(4_000, 5, false, 2, true, 5_000, 1_000));
        assertEquals(-1, ramp.next(5_000, 4, false, 12, true, 5_000, 1_000));
        assertEquals(5, ramp.next(9_000, 4, false, 12, true, 5_000, 1_000));
    }

    @Test public void slowDecreaseDoesNotBorrowFastIncreaseInterval() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 1_000, 5_000));
        assertEquals(-1, ramp.next(3_000, 6, false, 2, true, 1_000, 5_000));
        assertEquals(5, ramp.next(7_000, 6, false, 2, true, 1_000, 5_000));
        assertEquals(6, ramp.next(8_000, 5, false, 12, true, 1_000, 5_000));
    }

    @Test public void changedIntervalAppliesWithoutRestartingAutomation() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 5_000, 1_000));
        assertEquals(-1, ramp.next(3_000, 6, false, 12, true, 5_000, 1_000));
        assertEquals(7, ramp.next(4_000, 6, false, 12, true, 1_000, 1_000));
    }

    @Test public void backgroundAbsoluteVolumeBlockDoesNotPreventRelativeControl() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        SimulatedAudio audio = new SimulatedAudio(5, true, false);
        for (long time = 0; time <= 12_000; time += 1_000) {
            int next = ramp.next(time, audio.current, false, 10, true, 2_000, 1_000);
            if (next >= 0) audio.apply(next, ramp.writeMethod());
        }
        assertEquals(10, audio.current);
        assertEquals(5, ramp.appliedWrites());
        assertEquals(0, ramp.rejectedWrites());
        assertEquals(0, audio.absoluteCalls);
    }

    @Test public void rejectedRelativeCommandSwitchesToAbsoluteAndKeepsWorkingMethod() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        SimulatedAudio audio = new SimulatedAudio(5, false, true);
        for (long time = 0; time <= 17_000; time += 1_000) {
            int next = ramp.next(time, audio.current, false, 8, true, 2_000, 1_000);
            if (next >= 0) audio.apply(next, ramp.writeMethod());
        }
        assertEquals(8, audio.current);
        assertEquals(1, audio.relativeCalls);
        assertEquals(3, audio.absoluteCalls);
        assertEquals(1, ramp.rejectedWrites());
        assertEquals(3, ramp.appliedWrites());
        assertEquals(0, ramp.unconfirmedWrites());
    }

    @Test public void silentlyIgnoredCommandsAreReportedRatherThanCountedAsSuccess() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        SimulatedAudio audio = new SimulatedAudio(5, false, false);
        for (long time = 0; time <= 12_000; time += 1_000) {
            int next = ramp.next(time, audio.current, false, 10, true, 2_000, 1_000);
            if (next >= 0) audio.apply(next, ramp.writeMethod());
        }
        assertEquals(5, audio.current);
        assertEquals(0, ramp.appliedWrites());
        assertEquals(2, ramp.rejectedWrites());
        assertEquals(2, ramp.unconfirmedWrites());
        assertEquals(1, audio.relativeCalls);
        assertEquals(1, audio.absoluteCalls);
    }

    @Test public void asynchronousAcknowledgementDoesNotTriggerFallbackTooEarly() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 10, true, 2_000, 1_000));
        assertEquals(VolumeRamp.WriteMethod.RELATIVE, ramp.writeMethod());
        assertEquals(-1, ramp.next(3_000, 5, false, 10, true, 2_000, 1_000));
        assertEquals(0, ramp.rejectedWrites());
        assertEquals(-1, ramp.next(3_500, 6, false, 10, true, 2_000, 1_000));
        assertEquals(1, ramp.appliedWrites());
        assertEquals(VolumeRamp.WriteMethod.RELATIVE, ramp.writeMethod());
    }

    @Test public void thrownAudioErrorAlsoSelectsFallbackMethod() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 10, true, 2_000, 1_000));
        ramp.writeFailed(5, 2_000);
        assertEquals(1, ramp.rejectedWrites());
        assertEquals(1, ramp.unconfirmedWrites());
        assertEquals(6, ramp.next(12_000, 5, false, 10, true, 2_000, 1_000));
        assertEquals(VolumeRamp.WriteMethod.ABSOLUTE, ramp.writeMethod());
    }

    @Test public void manualMuteStillHasPriorityAfterAnUnappliedWrite() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        ramp.next(2_000, 5, false, 10, true, 2_000, 1_000);
        ramp.next(4_000, 5, false, 10, true, 2_000, 1_000);
        ramp.next(5_000, 0, true, 10, true, 2_000, 1_000);
        assertTrue(ramp.userMuted());
        assertEquals(-1, ramp.next(100_000, 0, true, 10, true, 2_000, 1_000));
    }

    @Test public void relativeIncreaseCanApplyMoreThanOneReportedIndex() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 15, true, 2_000, 1_000));
        assertEquals(-1, ramp.next(3_000, 8, false, 15, true, 2_000, 1_000));
        assertEquals(0, ramp.manualRemaining(3_000));
        assertEquals(1, ramp.appliedWrites());
        assertEquals(9, ramp.next(4_000, 8, false, 15, true, 2_000, 1_000));
    }

    @Test public void relativeDecreaseCanApplyMoreThanOneReportedIndex() {
        VolumeRamp ramp = new VolumeRamp(15, false);
        assertEquals(14, ramp.next(2_000, 15, false, 3, true, 2_000, 2_000));
        assertEquals(-1, ramp.next(3_000, 10, false, 3, true, 2_000, 2_000));
        assertEquals(0, ramp.manualRemaining(3_000));
        assertEquals(9, ramp.next(4_000, 10, false, 3, true, 2_000, 2_000));
    }

    @Test public void delayedBluetoothFeedbackDoesNotStartManualPause() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 15, true, 5_000, 5_000));
        assertEquals(-1, ramp.next(2_500, 6, false, 15, true, 5_000, 5_000));
        assertEquals(-1, ramp.next(3_000, 8, false, 15, true, 5_000, 5_000));
        assertEquals(0, ramp.manualRemaining(3_000));
        assertEquals(1, ramp.appliedWrites());
        assertEquals(9, ramp.next(7_000, 8, false, 15, true, 5_000, 5_000));
    }

    @Test public void oppositeChangeDuringOwnWriteStillStartsManualPause() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        ramp.next(2_000, 5, false, 15, true, 2_000, 1_000);
        assertEquals(-1, ramp.next(2_500, 4, false, 15, true, 2_000, 1_000));
        assertEquals(20_000, ramp.manualRemaining(2_500));
        assertEquals(-1, ramp.next(22_499, 4, false, 15, true, 2_000, 1_000));
        assertEquals(5, ramp.next(22_500, 4, false, 15, true, 2_000, 1_000));
    }

    @Test public void manualZeroDuringOwnDecreaseIsPreserved() {
        VolumeRamp ramp = new VolumeRamp(10, false);
        ramp.next(2_000, 10, false, 3, true, 2_000, 1_000);
        assertEquals(-1, ramp.next(2_500, 0, true, 3, true, 2_000, 1_000));
        assertTrue(ramp.userMuted());
        assertEquals(-1, ramp.next(100_000, 0, true, 12, true, 2_000, 1_000));
    }

    @Test public void ownFeedbackWindowDoesNotHideLaterManualIncrease() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        ramp.next(2_000, 5, false, 15, true, 5_000, 5_000);
        ramp.next(2_500, 6, false, 15, true, 5_000, 5_000);
        assertEquals(-1, ramp.next(4_001, 8, false, 15, true, 5_000, 5_000));
        assertEquals(20_000, ramp.manualRemaining(4_001));
    }

    @Test public void halfSecondStepsWorkWithoutManualPause() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 500, 500));
        assertEquals(-1, ramp.next(2_499, 6, false, 12, true, 500, 500));
        assertEquals(7, ramp.next(2_500, 6, false, 12, true, 500, 500));
        assertEquals(8, ramp.next(3_000, 7, false, 12, true, 500, 500));
        assertEquals(0, ramp.manualRemaining(3_000));
    }

    @Test public void halfSecondDecreaseIsIndependentOfSlowerIncrease() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 12, true, 2_000, 500));
        assertEquals(5, ramp.next(2_500, 6, false, 2, true, 2_000, 500));
        assertEquals(-1, ramp.next(3_000, 5, false, 12, true, 2_000, 500));
        assertEquals(6, ramp.next(4_500, 5, false, 12, true, 2_000, 500));
    }

    @Test public void coarseRelativeStepDoesNotOscillateAroundCurveTarget() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        assertEquals(6, ramp.next(2_000, 5, false, 8, true, 500, 500));
        assertEquals(-1, ramp.next(2_500, 10, false, 8, true, 500, 500));
        assertEquals(0, ramp.manualRemaining(2_500));
        assertEquals(-1, ramp.next(20_000, 10, false, 8, true, 500, 500));
        assertEquals(9, ramp.next(21_000, 10, false, 7, true, 500, 500));
        assertEquals(-1, ramp.next(21_500, 5, false, 7, true, 500, 500));
        assertEquals(6, ramp.next(22_000, 5, false, 8, true, 500, 500));
    }

    @Test public void halfSecondDeadlineIsNotPostponedByIntermediateCallbacks() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        ramp.next(2_000, 5, false, 12, true, 500, 2_000);
        assertEquals(500, ramp.nextCheckDelayMs(2_000, 5, 12, true, 500, 2_000));
        ramp.next(2_200, 6, false, 12, true, 500, 2_000);
        assertEquals(300, ramp.nextCheckDelayMs(2_200, 6, 12, true, 500, 2_000));
        assertEquals(7, ramp.next(2_500, 6, false, 12, true, 500, 2_000));
    }

    @Test public void halfSecondSelectionDoesNotSpeedUpChecksDuringPauseOrAtTarget() {
        VolumeRamp ramp = new VolumeRamp(5, false);
        ramp.next(2_000, 5, false, 12, true, 500, 500);
        ramp.next(2_500, 6, false, 12, true, 500, 500);
        ramp.next(2_600, 4, false, 12, true, 500, 500);
        assertEquals(1_000, ramp.nextCheckDelayMs(2_600, 4, 12, true, 500, 500));
        assertEquals(1_000, ramp.nextCheckDelayMs(50_000, 4, 12, false, 500, 500));
        assertEquals(1_000, ramp.nextCheckDelayMs(50_000, 4, 4, true, 500, 500));
    }

    private static final class SimulatedAudio {
        int current;
        int relativeCalls;
        int absoluteCalls;
        final boolean relativeWorks;
        final boolean absoluteWorks;
        SimulatedAudio(int current, boolean relativeWorks, boolean absoluteWorks) {
            this.current = current;
            this.relativeWorks = relativeWorks;
            this.absoluteWorks = absoluteWorks;
        }
        void apply(int target, VolumeRamp.WriteMethod method) {
            if (method == VolumeRamp.WriteMethod.RELATIVE) {
                relativeCalls++;
                if (relativeWorks) current += Integer.signum(target - current);
            } else {
                absoluteCalls++;
                if (absoluteWorks) current = target;
            }
        }
    }
}

