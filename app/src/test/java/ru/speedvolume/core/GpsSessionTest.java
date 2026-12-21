package ru.speedvolume.core;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class GpsSessionTest {
    private static final String CAR = "AA:BB:CC:00:00:01";
    private static final String HEADPHONES = "AA:BB:CC:00:00:02";

    private static final class RecordingSource implements GpsSession.Source {
        int subscriptions;
        int unsubscriptions;
        boolean registered;
        boolean failNextSubscription;
        boolean failNextUnsubscription;
        @Override public void subscribe() {
            subscriptions++;
            if (failNextSubscription) {
                failNextSubscription = false;
                throw new IllegalStateException("Temporary provider failure");
            }
            registered = true;
        }
        @Override public void unsubscribe() {
            unsubscriptions++;
            if (failNextUnsubscription) {
                failNextUnsubscription = false;
                throw new IllegalStateException("Temporary removal failure");
            }
            registered = false;
        }
    }

    @Test public void waitingWithoutCarNeverStartsGpsEvenAcrossManyChecks() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        for (long time = 0; time <= 3_600_000; time += 30_000) session.reconcile(false, true, time);
        assertEquals(0, source.subscriptions);
        assertEquals(0, source.unsubscriptions);
        assertFalse(source.registered);
        assertEquals(30_000, session.nextCheckDelayMs());
    }

    @Test public void connectionStartsExactlyOneSubscription() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        session.reconcile(true, true, 1_000);
        session.reconcile(true, true, 2_000);
        session.reconcile(true, true, 3_000);
        assertEquals(1, source.subscriptions);
        assertTrue(source.registered);
        assertEquals(1_000, session.nextCheckDelayMs());
    }

    @Test public void disconnectRemovesSubscriptionAndInvalidatesSpeed() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(false, true, 4_000);
        assertEquals(1, source.unsubscriptions);
        assertFalse(source.registered);
        assertFalse(session.ready(4_000));
        assertFalse(session.hasFix());
        assertEquals(30_000, session.nextCheckDelayMs());
    }

    @Test public void repeatedDisconnectedChecksDoNotRepeatedlyRemoveListener() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(false, true, 4_000);
        session.reconcile(false, true, 5_000);
        session.reconcile(false, true, 35_000);
        assertEquals(1, source.subscriptions);
        assertEquals(1, source.unsubscriptions);
    }

    @Test public void reconnectionRequiresTwoNewFixesRatherThanOldSpeed() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(false, true, 4_000);
        session.reconcile(true, true, 5_000);
        assertEquals(2, source.subscriptions);
        assertFalse(session.ready(5_000));
        assertFalse(session.accept(10, 5, 0.1, 4_900, 5_000));
        assertTrue(session.accept(10, 5, 0.1, 5_100, 5_100));
        assertFalse(session.ready(5_100));
        assertTrue(session.accept(10, 5, 0.1, 6_100, 6_100));
        assertTrue(session.ready(6_100));
    }

    @Test public void fixesArrivingDuringPauseCannotReactivateGpsOrRefreshSpeed() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(false, true, 4_000);
        assertFalse(session.accept(30, 5, 0.1, 5_000, 5_000));
        assertFalse(session.ready(5_000));
        assertEquals(1, source.subscriptions);
        assertFalse(source.registered);
    }

    @Test public void pausedPlayerDoesNotPretendCarDisconnected() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        BluetoothRoutePolicy.Endpoint pausedCar = new BluetoothRoutePolicy.Endpoint(CAR, "Car", false);
        boolean connected = BluetoothRoutePolicy.hasSelectedConnection(false, Collections.singleton(CAR),
                Collections.singletonList(pausedCar));
        session.reconcile(connected, true, 1_000);
        assertTrue(source.registered);
    }

    @Test public void unrelatedHeadphonesDoNotKeepGpsRunningWhenSelectedCarIsGone() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        boolean connected = BluetoothRoutePolicy.hasSelectedConnection(false, Collections.singleton(CAR),
                Collections.singletonList(new BluetoothRoutePolicy.Endpoint(HEADPHONES, "Headphones", true)));
        session.reconcile(connected, true, 4_000);
        assertFalse(source.registered);
        assertEquals(1, source.unsubscriptions);
    }

    @Test public void anotherSelectedCarKeepsGpsEnabled() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        boolean connected = BluetoothRoutePolicy.hasSelectedConnection(false,
                new java.util.HashSet<>(Arrays.asList(CAR, HEADPHONES)),
                Collections.singletonList(new BluetoothRoutePolicy.Endpoint(HEADPHONES, "Second car", false)));
        session.reconcile(connected, true, 4_000);
        assertTrue(source.registered);
        assertEquals(1, source.subscriptions);
        assertEquals(0, source.unsubscriptions);
    }

    @Test public void cachedSystemBluetoothRouteWithoutProfileConnectionDoesNotStartGps() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        assertTrue(BluetoothRoutePolicy.evaluate(false, Collections.singleton(CAR), Collections.emptyList(),
                Collections.singletonList(new BluetoothRoutePolicy.Output(true, CAR)), false, false).allowed);
        boolean connected = BluetoothRoutePolicy.hasSelectedConnection(false, Collections.singleton(CAR), Collections.emptyList());
        session.reconcile(connected, true, 1_000);
        assertFalse(source.registered);
        assertEquals(0, source.subscriptions);
    }

    @Test public void disablingAndReenablingLocationRecreatesGpsSubscription() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(true, false, 4_000);
        assertFalse(source.registered);
        assertEquals(0, session.controlSpeedKmh(4_000), 0.001);
        session.reconcile(true, true, 5_000);
        assertTrue(source.registered);
        assertEquals(2, source.subscriptions);
        assertFalse(session.ready(5_000));
    }

    @Test public void explicitStopRemovesSubscriptionOnlyOnce() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.stop();
        session.stop();
        assertFalse(source.registered);
        assertEquals(1, source.unsubscriptions);
        assertFalse(session.ready(4_000));
    }

    @Test public void initiallyDisabledLocationDoesNotCreateSubscription() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        session.reconcile(true, false, 1_000);
        assertEquals(0, source.subscriptions);
        assertEquals(30_000, session.nextCheckDelayMs());
    }

    @Test public void anyDeviceModeTreatsAnAudioConnectionAsPresence() {
        assertTrue(BluetoothRoutePolicy.hasSelectedConnection(true, Collections.emptySet(),
                Collections.singletonList(new BluetoothRoutePolicy.Endpoint(HEADPHONES, "Audio", false))));
        assertFalse(BluetoothRoutePolicy.hasSelectedConnection(true, Collections.emptySet(), Collections.emptyList()));
    }

    @Test public void rejectedSubscriptionDoesNotLeaveSessionFalselyActive() {
        GpsSession session = new GpsSession(new GpsSession.Source() {
            @Override public void subscribe() { throw new SecurityException("Permission revoked"); }
            @Override public void unsubscribe() { fail("There is no active listener"); }
        });
        try { session.reconcile(true, true, 1_000); fail("Expected a denied request"); }
        catch (SecurityException expected) { assertFalse(session.active()); }
        assertFalse(session.ready(2_000));
        session.stop();
    }

    @Test public void shortTunnelDoesNotRestartGpsAndResumesWithFreshSpeeds() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(true, true, 10_000);
        assertEquals(1, source.subscriptions);
        assertTrue(session.accept(15, 5, 0.1, 12_000, 12_000));
        assertFalse(session.ready(12_000));
        assertTrue(session.accept(15, 5, 0.1, 13_000, 13_000));
        assertTrue(session.ready(13_000));
        assertEquals(0, session.recoveryAttempts());
    }

    @Test public void lostSpeedMovesVolumeTowardTheConfiguredStandstillPoint() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        assertEquals(36, session.controlSpeedKmh(10_999), 0.001);
        assertFalse(session.ready(11_000));
        VolumeCurve curve = new VolumeCurve(Arrays.asList(
                new VolumeCurve.Point(0, 37), new VolumeCurve.Point(100, 80)));
        int target = curve.targetIndex(session.controlSpeedKmh(11_000), 0, 100, 66);
        assertEquals(37, target);
        VolumeRamp ramp = new VolumeRamp(66, false);
        assertEquals(65, ramp.next(11_000, 66, false, target, true, 2_000, 500));

        assertTrue(session.accept(5, 5, 0.1, 12_000, 12_000));
        assertEquals(0, session.controlSpeedKmh(12_000), 0.001);
        assertTrue(session.accept(5, 5, 0.1, 13_000, 13_000));
        assertEquals(18, session.controlSpeedKmh(13_000), 0.001);
    }

    @Test public void initialSearchAndBluetoothReconnectWaitForConfirmedSpeed() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        session.reconcile(true, true, 1_000);
        assertTrue(Double.isNaN(session.controlSpeedKmh(1_000)));
        session.accept(10, 5, 0.1, 2_000, 2_000);
        assertTrue(Double.isNaN(session.controlSpeedKmh(2_000)));
        session.accept(10, 5, 0.1, 3_000, 3_000);
        assertEquals(36, session.controlSpeedKmh(3_000), 0.001);

        session.reconcile(false, true, 11_000);
        assertTrue(Double.isNaN(session.controlSpeedKmh(11_000)));
        assertFalse(source.registered);
        session.reconcile(true, true, 12_000);
        assertTrue(Double.isNaN(session.controlSpeedKmh(12_000)));
    }

    @Test public void missingSpeedForOneMinuteRenewsOnlyTheGpsSubscription() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(true, true, 62_999);
        assertEquals(1, source.subscriptions);
        session.reconcile(true, true, 63_000);
        assertEquals(2, source.subscriptions);
        assertEquals(1, source.unsubscriptions);
        assertTrue(session.active());
        assertTrue(session.recovering());
        assertFalse(session.ready(63_000));
        assertEquals(1, session.recoveryAttempts());
    }

    @Test public void severalMinuteTunnelRecoversWithoutStoppingAutomation() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        long previousRenewal = 1_000;
        int previousSubscriptions = 1;
        for (long time = 4_000; time <= 303_000; time += 1_000) {
            session.reconcile(true, true, time);
            if (source.subscriptions != previousSubscriptions) {
                assertTrue(time - previousRenewal >= 60_000);
                previousRenewal = time;
                previousSubscriptions = source.subscriptions;
            }
        }
        assertEquals(5, session.recoveryAttempts());
        assertTrue(source.registered);
        assertTrue(session.accept(5, 5, 0.1, 304_000, 304_000));
        assertFalse(session.ready(304_000));
        assertTrue(session.accept(5, 5, 0.1, 305_000, 305_000));
        assertTrue(session.ready(305_000));
        assertFalse(session.recovering());
        assertEquals(18, session.speedKmh(), 0.001);
    }

    @Test public void healthyGpsDoesNotGetPeriodicallyRestarted() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        for (long time = 4_000; time <= 600_000; time += 1_000) {
            session.accept(10, 5, 0.1, time, time);
            session.reconcile(true, true, time);
        }
        assertEquals(1, source.subscriptions);
        assertEquals(0, source.unsubscriptions);
        assertEquals(0, session.recoveryAttempts());
    }

    @Test public void lowerSpeedIsConfirmedAfterAnIncorrectFirstFixAfterTheTunnel() {
        RecordingSource source = new RecordingSource();
        GpsSession session = new GpsSession(source);
        session.reconcile(true, true, 1_000);
        session.accept(25, 5, 0.1, 2_000, 2_000);
        session.accept(25, 5, 0.1, 3_000, 3_000);
        assertTrue(session.ready(3_000));

        for (long time = 4_000; time <= 183_000; time += 1_000) {
            session.reconcile(true, true, time);
        }
        assertEquals(3, session.recoveryAttempts());
        assertFalse(session.ready(183_000));

        // The first fix still reports 90 km/h. The next two fixes report 18 km/h.
        assertTrue(session.accept(25, 5, 0.1, 184_000, 184_000));
        assertFalse(session.ready(184_000));
        assertTrue(session.accept(5, 5, 0.1, 185_000, 185_000));
        assertFalse(session.ready(185_000));
        assertTrue(session.accept(5, 5, 0.1, 186_000, 186_000));
        assertTrue(session.ready(186_000));
        assertEquals(18, session.speedKmh(), 0.001);

        int current = 66;
        int target = VolumeCurve.defaults().targetIndex(session.speedKmh(), 0, 100, current);
        VolumeRamp ramp = new VolumeRamp(current, false);
        assertEquals(65, ramp.next(186_000, current, false, target, true, 500, 500));
    }

    @Test public void inconsistentFirstFixesCannotKeepPostponingGpsRecovery() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        assertTrue(session.accept(25, 5, 0.1, 62_000, 62_000));
        session.reconcile(true, true, 63_000);
        for (long time = 63_000; time <= 70_000; time += 1_000) {
            double speed = time % 2_000 == 0 ? 40 : 0;
            assertTrue(session.accept(speed, 5, 0.1, time, time));
            assertFalse(session.ready(time));
            session.reconcile(true, true, time);
            assertEquals(time < 70_000 ? 1 : 2, source.subscriptions);
        }
        assertEquals(1, session.recoveryAttempts());
        assertTrue(source.registered);
    }

    @Test public void firstReacquiredSampleGetsTimeForItsSecondConfirmation() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        assertTrue(session.accept(20, 5, 0.1, 62_500, 62_500));
        assertFalse(session.ready(62_500));
        session.reconcile(true, true, 63_000);
        assertEquals(1, source.subscriptions);
        session.accept(20, 5, 0.1, 63_500, 63_500);
        session.reconcile(true, true, 64_000);
        assertTrue(session.ready(64_000));
        assertEquals(0, session.recoveryAttempts());
    }

    @Test public void cachedFixFromBeforeRenewalCannotResumeControl() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        session.reconcile(true, true, 63_000);
        assertFalse(session.accept(30, 5, 0.1, 62_000, 63_100));
        assertFalse(session.ready(63_100));
        assertTrue(session.accept(10, 5, 0.1, 63_500, 63_500));
        assertFalse(session.ready(63_500));
        session.accept(10, 5, 0.1, 64_500, 64_500);
        assertTrue(session.ready(64_500));
    }

    @Test public void rejectedInaccurateCallbacksDoNotHideAStalledSpeedSource() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        for (long time = 4_000; time <= 63_000; time += 1_000) {
            assertFalse(session.accept(10, 100, 8, time, time));
            session.reconcile(true, true, time);
        }
        assertEquals(1, session.recoveryAttempts());
        assertEquals(2, source.subscriptions);
        assertFalse(session.ready(63_000));
    }

    @Test public void temporaryRestartFailureRetriesWithoutKillingTheSession() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        source.failNextSubscription = true;
        session.reconcile(true, true, 63_000);
        assertFalse(session.active());
        assertTrue(session.recovering());
        assertEquals("IllegalStateException", session.recoveryError());
        assertEquals(0, session.controlSpeedKmh(63_000), 0.001);
        session.reconcile(true, true, 92_999);
        assertEquals(2, source.subscriptions);
        session.reconcile(true, true, 93_000);
        assertTrue(session.active());
        assertEquals(3, source.subscriptions);
        assertEquals(2, session.recoveryAttempts());
        session.accept(10, 5, 0.1, 94_000, 94_000);
        session.accept(10, 5, 0.1, 95_000, 95_000);
        assertTrue(session.ready(95_000));
        assertFalse(session.recovering());
    }

    @Test public void lostBluetoothCancelsPendingGpsRecovery() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        source.failNextSubscription = true;
        session.reconcile(true, true, 63_000);
        session.reconcile(false, true, 64_000);
        session.reconcile(false, true, 600_000);
        assertEquals(2, source.subscriptions);
        assertFalse(session.active());
        assertFalse(session.recovering());
    }

    @Test public void recoveryDoesNotOverrideManualMute() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        VolumeRamp ramp = new VolumeRamp(0, true);
        session.reconcile(true, true, 63_000);
        session.accept(10, 5, 0.1, 64_000, 64_000);
        session.accept(10, 5, 0.1, 65_000, 65_000);
        assertTrue(session.ready(65_000));
        assertEquals(-1, ramp.next(65_000, 0, true, 10, session.ready(65_000), 2_000, 1_000));
        assertTrue(ramp.userMuted());
    }

    @Test public void lostBluetoothStillRemovesListenerAfterTemporaryUnsubscribeFailure() {
        RecordingSource source = new RecordingSource();
        GpsSession session = readySession(source);
        source.failNextUnsubscription = true;
        session.reconcile(true, true, 63_000);
        assertTrue(source.registered);
        assertFalse(session.active());
        session.reconcile(false, true, 64_000);
        assertFalse(source.registered);
        assertEquals(1, source.subscriptions);
        assertEquals(2, source.unsubscriptions);
        assertFalse(session.recovering());
    }

    private static GpsSession readySession(RecordingSource source) {
        GpsSession session = new GpsSession(source);
        session.reconcile(true, true, 1_000);
        session.accept(10, 5, 0.1, 2_000, 2_000);
        session.accept(10, 5, 0.1, 3_000, 3_000);
        assertTrue(session.ready(3_000));
        return session;
    }
}
