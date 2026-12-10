package ru.speedvolume.core;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public class VolumeCurveTest {
    private final VolumeCurve curve = VolumeCurve.defaults();

    @Test public void interpolatesBetweenUserPoints() {
        assertEquals(47.5, curve.percentAt(45), 0.001);
        assertEquals(62.5, curve.percentAt(80), 0.001);
    }

    @Test public void holdsEndpointsOutsideConfiguredSpeeds() {
        assertEquals(25, curve.percentAt(-10), 0.001);
        assertEquals(80, curve.percentAt(300), 0.001);
    }

    @Test public void mapsToRealDeviceVolumeSteps() {
        assertEquals(8, curve.indexAt(60, 0, 15));
        assertEquals(6, curve.indexAt(60, 2, 10));
    }

    @Test public void acceptsDecreasingVolumeAndSortsSpeeds() {
        VolumeCurve descending = new VolumeCurve(Arrays.asList(
                new VolumeCurve.Point(100, 30), new VolumeCurve.Point(0, 50)));
        assertEquals(40, descending.percentAt(50), 0.001);
        assertEquals(0, descending.points().get(0).speed);
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsDuplicateSpeed() {
        new VolumeCurve(Arrays.asList(new VolumeCurve.Point(0, 30), new VolumeCurve.Point(0, 40)));
    }

    @Test(expected = IllegalArgumentException.class) public void requiresZeroSpeedPoint() {
        new VolumeCurve(Arrays.asList(new VolumeCurve.Point(10, 30), new VolumeCurve.Point(80, 40)));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsUnsafePercentage() {
        new VolumeCurve(Arrays.asList(new VolumeCurve.Point(0, 30), new VolumeCurve.Point(80, 101)));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsNonFiniteSpeed() {
        curve.percentAt(Double.NaN);
    }

    @Test public void cannotBeChangedByMutatingTheSourceList() {
        ArrayList<VolumeCurve.Point> source = new ArrayList<>(curve.points());
        VolumeCurve copy = new VolumeCurve(source);
        source.clear();
        assertEquals(5, copy.points().size());
    }

    @Test public void smallGpsFluctuationsNearStepBoundaryDoNotAlternateVolume() {
        VolumeCurve linear = new VolumeCurve(Arrays.asList(new VolumeCurve.Point(0, 0), new VolumeCurve.Point(100, 100)));
        assertEquals(5, linear.targetIndex(55, 0, 10, 5));
        assertEquals(5, linear.targetIndex(56, 0, 10, 5));
        assertEquals(6, linear.targetIndex(57, 0, 10, 5));
        assertEquals(6, linear.targetIndex(54, 0, 10, 6));
        assertEquals(5, linear.targetIndex(53, 0, 10, 6));
    }

    @Test public void minimumPointRoundsUpAndCannotBeRetainedBelowByHysteresis() {
        VolumeCurve curve = new VolumeCurve(Arrays.asList(new VolumeCurve.Point(0, 30), new VolumeCurve.Point(100, 90)));
        assertEquals(5, curve.targetIndex(0, 0, 15, 4));
        assertEquals(5, curve.targetIndex(0.1, 0, 15, 4));
        assertTrue(curve.targetIndex(0, 0, 15, 4) * 100.0 / 15 >= 30);
    }

    @Test public void fineScaleNeverRoundsBelowMinimumCurveVolume() {
        assertEquals(38, curve.targetIndex(0, 0, 150, 37));
        assertEquals(38, curve.targetIndex(0, 0, 150, 38));
    }

    @Test public void intentionallyDescendingCurveStillUsesItsConfiguredPoints() {
        VolumeCurve descending = new VolumeCurve(Arrays.asList(new VolumeCurve.Point(0, 50), new VolumeCurve.Point(100, 30)));
        assertEquals(50, descending.targetIndex(0, 0, 100, 70));
        assertEquals(30, descending.targetIndex(100, 0, 100, 70));
    }
}

