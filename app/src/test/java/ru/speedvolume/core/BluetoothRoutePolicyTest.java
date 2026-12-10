package ru.speedvolume.core;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static org.junit.Assert.*;
import ru.speedvolume.core.BluetoothRoutePolicy.Decision;
import ru.speedvolume.core.BluetoothRoutePolicy.Endpoint;
import ru.speedvolume.core.BluetoothRoutePolicy.Output;

public class BluetoothRoutePolicyTest {
    private static final String CAR = "AA:BB:CC:00:00:01";
    private static final String OTHER = "AA:BB:CC:00:00:02";
    private static final List<Output> SPEAKER = Collections.singletonList(new Output(false, ""));

    @Test public void actualSelectedA2dpPlaybackOverridesSystemReportingSpeaker() {
        Decision result = evaluate(false, select(CAR), devices(car(true)), SPEAKER, false);
        assertTrue(result.allowed);
        assertTrue(result.streaming);
        assertTrue(result.message.contains("Автомобиль"));
    }

    @Test public void actualPlaybackWorksWhenRoutingQueryFailsOrIsEmpty() {
        assertTrue(evaluate(false, select(CAR), devices(car(true)), Collections.emptyList(), false).allowed);
    }

    @Test public void anyOneOfSeveralSelectedCarsMayBeActive() {
        assertTrue(evaluate(false, select(CAR, OTHER), devices(other(true)), SPEAKER, false).allowed);
    }

    @Test public void merelyPairedDeviceDoesNotEnableAutomation() {
        assertFalse(evaluate(false, select(CAR), Collections.emptyList(), SPEAKER, false).allowed);
    }

    @Test public void connectedIdleCarDoesNotPermitChangingActivePhoneSpeaker() {
        assertFalse(evaluate(false, select(CAR), devices(car(false)), SPEAKER, false).allowed);
    }

    @Test public void playingUnselectedDeviceDoesNotPassTheFilter() {
        assertFalse(evaluate(false, select(CAR), devices(car(false), other(true)), SPEAKER, false).allowed);
    }

    @Test public void matchingUsesAddressEvenWhenTwoDevicesHaveIdenticalNames() {
        Endpoint wrong = new Endpoint(OTHER, "Автомобиль", true);
        assertFalse(evaluate(false, select(CAR), devices(wrong), SPEAKER, false).allowed);
    }

    @Test public void explicitMediaRouteCanIdentifySelectedLeAudioDevice() {
        Decision result = evaluate(false, select(CAR), devices(car(false)),
                Collections.singletonList(new Output(true, CAR)), false);
        assertTrue(result.allowed);
        assertFalse(result.streaming);
    }

    @Test public void explicitRouteIsSufficientWhileProfileProxyIsStillLoading() {
        assertTrue(evaluate(false, select(CAR), Collections.emptyList(),
                Collections.singletonList(new Output(true, CAR)), false).allowed);
    }

    @Test public void addressHiddenByAndroidCanBeResolvedWithOneConnectedAudioDevice() {
        assertTrue(evaluate(false, select(CAR), devices(car(false)),
                Collections.singletonList(new Output(true, "")), false).allowed);
    }

    @Test public void hiddenAddressDoesNotGuessAmongSelectedAndUnselectedDevices() {
        assertFalse(evaluate(false, select(CAR), devices(car(false), other(false)),
                Collections.singletonList(new Output(true, "")), false).allowed);
    }

    @Test public void hiddenAddressIsSafeWhenEveryConnectedAudioDeviceIsSelected() {
        assertTrue(evaluate(false, select(CAR, OTHER), devices(car(false), other(false)),
                Collections.singletonList(new Output(true, "")), false).allowed);
    }

    @Test public void unselectedActualPlaybackCannotBeMistakenForIdleSelectedDevice() {
        assertFalse(evaluate(false, select(CAR), devices(car(false), other(true)),
                Collections.singletonList(new Output(true, "")), true).allowed);
    }

    @Test public void emptyExplicitSelectionDoesNotBecomeAnyDeviceMode() {
        assertFalse(evaluate(false, Collections.emptySet(), devices(car(true)), SPEAKER, false).allowed);
    }

    @Test public void anyDeviceModeWorksWithoutAnExplicitSelection() {
        assertTrue(evaluate(true, Collections.emptySet(), devices(car(true)), SPEAKER, false).allowed);
    }

    @Test public void anyDeviceModeSupportsSystemBluetoothRouteWithoutProfileMetadata() {
        assertTrue(evaluate(true, Collections.emptySet(), Collections.emptyList(),
                Collections.singletonList(new Output(true, "")), false).allowed);
    }

    @Test public void legacyRouteCanResolveUnambiguousSelectedDevice() {
        assertTrue(evaluate(false, select(CAR), devices(car(false)), Collections.emptyList(), true).allowed);
    }

    @Test public void legacyRouteCannotOverrideKnownUnselectedOutput() {
        assertFalse(evaluate(false, select(CAR), devices(car(false), other(false)),
                Collections.singletonList(new Output(true, OTHER)), true).allowed);
    }

    @Test public void disconnectionBlocksAutomation() {
        assertFalse(evaluate(false, select(CAR), Collections.emptyList(), Collections.emptyList(), false).allowed);
    }

    @Test public void routeIdentityDoesNotChangeWhenEvidenceChangesFromPlayingToSystemRoute() {
        Decision playing = evaluate(false, select(CAR), devices(car(true)), SPEAKER, false);
        Decision routed = evaluate(false, select(CAR), devices(car(false)),
                Collections.singletonList(new Output(true, CAR)), false);
        assertEquals(playing.key, routed.key);
    }

    @Test public void routeIdentityDoesNotDependOnProfileListOrder() {
        Decision first = evaluate(true, Collections.emptySet(), devices(car(true), other(true)), SPEAKER, false);
        Decision second = evaluate(true, Collections.emptySet(), devices(other(true), car(true)), SPEAKER, false);
        assertEquals(first.key, second.key);
    }

    @Test public void selectionAddressMatchingIsCaseInsensitive() {
        assertTrue(evaluate(false, select(CAR.toLowerCase(java.util.Locale.ROOT)), devices(car(true)), SPEAKER, false).allowed);
    }

    @Test public void pausedCarAllowsControlWhenAndroidReportsDefaultSpeaker() {
        Decision result = BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(false)), SPEAKER, false, false);
        assertTrue(result.allowed);
        assertFalse(result.streaming);
    }

    @Test public void mediaConnectionAllowsControlBeforeAnyPlayerHasStarted() {
        assertTrue(BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(false)),
                Collections.emptyList(), false, false).allowed);
    }

    @Test public void silentConnectionDoesNotGuessAmongSelectedAndUnselectedDevices() {
        assertFalse(BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(false), other(false)),
                SPEAKER, false, false).allowed);
        assertTrue(BluetoothRoutePolicy.evaluate(false, select(CAR, OTHER), devices(car(false), other(false)),
                SPEAKER, false, false).allowed);
    }

    @Test public void anyDeviceModeAcceptsAnIdleMediaConnection() {
        assertTrue(BluetoothRoutePolicy.evaluate(true, Collections.emptySet(), devices(car(false)),
                SPEAKER, false, false).allowed);
    }

    @Test public void idleUnselectedOrDisconnectedCarStillCannotControlVolume() {
        assertFalse(BluetoothRoutePolicy.evaluate(false, select(CAR), devices(other(false)),
                SPEAKER, false, false).allowed);
        assertFalse(BluetoothRoutePolicy.evaluate(false, select(CAR), Collections.emptyList(),
                SPEAKER, false, false).allowed);
        assertFalse(BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(false), other(false)),
                Collections.singletonList(new Output(true, OTHER)), false, false).allowed);
    }

    @Test public void playbackPauseAndResumeKeepIdentityAndVolumeControl() {
        Decision playing = BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(true)), SPEAKER, false, true);
        Decision paused = BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(false)), SPEAKER, false, false);
        Decision resumed = BluetoothRoutePolicy.evaluate(false, select(CAR), devices(car(true)), SPEAKER, false, true);
        assertEquals(playing.key, paused.key);
        assertEquals(paused.key, resumed.key);
        VolumeRamp ramp = new VolumeRamp(50, false);
        assertEquals(51, ramp.next(2_000, 50, false, 80, playing.allowed, 500, 500));
        assertEquals(52, ramp.next(2_500, 51, false, 80, paused.allowed, 500, 500));
        assertEquals(53, ramp.next(3_000, 52, false, 80, resumed.allowed, 500, 500));
    }

    private static Endpoint car(boolean playing) { return new Endpoint(CAR, "Автомобиль", playing); }
    private static Endpoint other(boolean playing) { return new Endpoint(OTHER, "Другое устройство", playing); }
    private static List<Endpoint> devices(Endpoint... devices) { return Arrays.asList(devices); }
    private static Set<String> select(String... addresses) { return new HashSet<>(Arrays.asList(addresses)); }
    private static Decision evaluate(boolean any, Set<String> selection, List<Endpoint> connected,
                                     List<Output> routed, boolean legacy) {
        // Existing route checks describe active audio; idle cases pass false explicitly.
        return BluetoothRoutePolicy.evaluate(any, selection, connected, routed, legacy, true);
    }
}
