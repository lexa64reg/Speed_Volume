package ru.speedvolume;

import java.util.concurrent.CopyOnWriteArraySet;

/** Process-local state: never persist an enabled switch after Android stops the service. */
final class LiveState {
    // Diagnostic only. Volume automation must never depend on activity focus.
    static volatile boolean uiResumed;
    interface Listener { void changed(Snapshot state); }

    static final class Snapshot {
        final boolean running;
        final boolean gpsReady;
        final boolean gpsListening;
        final boolean bluetooth;
        final boolean adjusting;
        final double speed;
        final int actualPercent;
        final int targetPercent;
        final String status;
        final String bluetoothDiagnostic;

        Snapshot(boolean running, boolean gpsReady, boolean gpsListening, boolean bluetooth, boolean adjusting,
                 double speed, int actualPercent, int targetPercent, String status, String bluetoothDiagnostic) {
            this.running = running;
            this.gpsReady = gpsReady;
            this.gpsListening = gpsListening;
            this.bluetooth = bluetooth;
            this.adjusting = adjusting;
            this.speed = speed;
            this.actualPercent = actualPercent;
            this.targetPercent = targetPercent;
            this.status = status;
            this.bluetoothDiagnostic = bluetoothDiagnostic;
        }
    }

    static volatile Snapshot current = stopped("Автоматика выключена");
    private static final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();

    static Snapshot stopped(String message) {
        return new Snapshot(false, false, false, false, false, Double.NaN, -1, -1, message,
                "Запустите автоматику, чтобы получить состояние подключения Bluetooth");
    }

    static void publish(Snapshot state) {
        current = state;
        for (Listener listener : listeners) listener.changed(state);
    }

    static void subscribe(Listener listener) { listeners.add(listener); listener.changed(current); }
    static void unsubscribe(Listener listener) { listeners.remove(listener); }
}

