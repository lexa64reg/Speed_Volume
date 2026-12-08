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
        @Override public void subscribe() { subscriptions++; registered = true; }
        @Override public void unsubscribe() { unsubscriptions++; registered = false; }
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
                Collections.singletonList(new BluetoothRoutePolicy.Output(true, CAR)), false).allowed);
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

    private static GpsSession readySession(RecordingSource source) {
        GpsSession session = new GpsSession(source);
        session.reconcile(true, true, 1_000);
        session.accept(10, 5, 0.1, 2_000, 2_000);
        session.accept(10, 5, 0.1, 3_000, 3_000);
        assertTrue(session.ready(3_000));
        return session;
    }
}
