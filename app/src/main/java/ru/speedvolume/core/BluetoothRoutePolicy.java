package ru.speedvolume.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Decides which Bluetooth evidence is sufficient without depending on Android APIs. */
public final class BluetoothRoutePolicy {
    public static final class Endpoint {
        public final String address;
        public final String name;
        public final boolean playing;

        /** Only devices connected to a MEDIA profile (A2DP / LE Audio) belong here. */
        public Endpoint(String address, String name, boolean playing) {
            this.address = normalizeAddress(address);
            this.name = name == null || name.trim().isEmpty() ? "Bluetooth-аудио" : name;
            this.playing = playing;
        }
    }

    public static final class Output {
        public final boolean bluetooth;
        public final String address;
        public Output(boolean bluetooth, String address) {
            this.bluetooth = bluetooth;
            this.address = normalizeAddress(address);
        }
    }

    public static final class Decision {
        public final boolean allowed;
        public final boolean streaming;
        public final String key;
        public final String message;

        private Decision(boolean allowed, boolean streaming, String key, String message) {
            this.allowed = allowed;
            this.streaming = streaming;
            this.key = key;
            this.message = message;
        }
    }

    private BluetoothRoutePolicy() { }

    public static String normalizeAddress(String address) {
        return address == null ? "" : address.trim().toUpperCase(Locale.ROOT);
    }

    /** Physical connection to a selected MEDIA profile, including when its player is paused. */
    public static boolean hasSelectedConnection(boolean anyDevice, Set<String> selected, List<Endpoint> connected) {
        Set<String> selection = new HashSet<>();
        for (String address : selected) selection.add(normalizeAddress(address));
        selection.remove("");
        for (Endpoint endpoint : connected) {
            if (anyDevice || selection.contains(endpoint.address)) return true;
        }
        return false;
    }

    public static Decision evaluate(boolean anyDevice, Set<String> selected,
                                    List<Endpoint> connected, List<Output> mediaOutputs,
                                    boolean legacyBluetoothRoute, boolean mediaActive) {
        Set<String> selection = new HashSet<>();
        for (String address : selected) selection.add(normalizeAddress(address));
        selection.remove("");
        if (!anyDevice && selection.isEmpty()) return blocked("selection", "Выберите устройства Bluetooth в настройках");

        List<Endpoint> selectedPlaying = new ArrayList<>();
        boolean anotherDevicePlaying = false;
        for (Endpoint endpoint : connected) {
            if (endpoint.playing) {
                if (anyDevice || selection.contains(endpoint.address)) selectedPlaying.add(endpoint);
                else anotherDevicePlaying = true;
            }
        }
        // Actual A2DP streaming overrides a stale/default speaker returned by the routing query.
        if (!selectedPlaying.isEmpty()) return accepted(selectedPlaying, true);

        boolean unidentifiedBluetoothRoute = false;
        boolean identifiedBluetoothRoute = false;
        List<Endpoint> knownOutputs = new ArrayList<>();
        for (Output output : mediaOutputs) {
            if (!output.bluetooth) continue;
            if (output.address.isEmpty()) { unidentifiedBluetoothRoute = true; continue; }
            identifiedBluetoothRoute = true;
            if (anyDevice || selection.contains(output.address)) {
                String name = "Bluetooth-аудио";
                for (Endpoint endpoint : connected) {
                    if (endpoint.address.equals(output.address)) { name = endpoint.name; break; }
                }
                knownOutputs.add(new Endpoint(output.address, name, false));
            }
        }
        if (!knownOutputs.isEmpty()) return accepted(knownOutputs, false);

        if (unidentifiedBluetoothRoute || (legacyBluetoothRoute && !identifiedBluetoothRoute)) {
            if (!anotherDevicePlaying) {
                if (anyDevice) return accepted(connected, false);
                boolean allSelected = !connected.isEmpty();
                for (Endpoint endpoint : connected) allSelected &= selection.contains(endpoint.address);
                if (allSelected) return accepted(connected, false);
            }
            return blocked("unidentified", "Не удалось определить, какое Bluetooth-устройство выводит медиа");
        }
        if (anotherDevicePlaying || identifiedBluetoothRoute) {
            return blocked("other", "Медиа выводится на другое Bluetooth-устройство");
        }
        List<Endpoint> eligible = new ArrayList<>();
        for (Endpoint endpoint : connected) {
            if (anyDevice || selection.contains(endpoint.address)) eligible.add(endpoint);
        }
        if (eligible.isEmpty()) return blocked("disconnected", anyDevice ? "Нет подключённого Bluetooth-аудио"
                : "Ожидание выбранного Bluetooth-устройства");
        // A paused/stopped player often makes Android report its default speaker instead
        // of a future media route. An unambiguous MEDIA-profile connection is sufficient.
        // Active audio on another output still must not change the phone/wired volume.
        if (mediaActive) return blocked("other_output", "Медиа выводится не на выбранное Bluetooth-аудио");
        if (!anyDevice && eligible.size() != connected.size()) {
            return blocked("unidentified", "Не удалось определить, какое Bluetooth-устройство выводит медиа");
        }
        return accepted(eligible, false);
    }

    private static Decision accepted(List<Endpoint> endpoints, boolean streaming) {
        TreeSet<String> addresses = new TreeSet<>();
        List<Endpoint> sorted = new ArrayList<>(endpoints);
        Collections.sort(sorted, (left, right) -> left.address.compareTo(right.address));
        Set<String> names = new LinkedHashSet<>();
        for (Endpoint endpoint : sorted) {
            if (!endpoint.address.isEmpty()) addresses.add(endpoint.address);
            names.add(endpoint.name);
        }
        String key = addresses.isEmpty() ? "bt:system" : "bt:" + String.join(",", addresses);
        String name = names.isEmpty() ? "Bluetooth-аудио" : String.join(", ", names);
        return new Decision(true, streaming, key, (streaming ? "Передача медиа: " : "Выход медиа: ") + name);
    }

    private static Decision blocked(String key, String message) {
        return new Decision(false, false, "wait:" + key, message);
    }
}
