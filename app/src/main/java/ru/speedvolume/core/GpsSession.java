package ru.speedvolume.core;

/** Owns the GPS subscription. Bluetooth presence, not playback, controls its lifetime. */
public final class GpsSession {
    public static final long ACTIVE_CHECK_MS = 1_000;
    public static final long IDLE_CHECK_MS = 30_000;

    public interface Source {
        void subscribe();
        void unsubscribe();
    }

    private final Source source;
    private final SpeedFilter filter = new SpeedFilter();
    private boolean active;
    private long startedAt = -1;

    public GpsSession(Source source) { this.source = source; }

    /** Returns true only when an actual subscribe/unsubscribe transition was necessary. */
    public boolean reconcile(boolean selectedBluetoothConnected, boolean providerEnabled, long now) {
        boolean wanted = selectedBluetoothConnected && providerEnabled;
        if (wanted == active) return false;
        filter.invalidate();
        if (wanted) {
            startedAt = now;
            source.subscribe();
            active = true;
        } else {
            active = false;
            startedAt = -1;
            source.unsubscribe();
        }
        return true;
    }

    public boolean accept(double speed, double accuracy, double speedAccuracy, long fixTime, long now) {
        // A recently cached fix from before the reconnection must not resume automation.
        return active && fixTime >= startedAt && filter.accept(speed, accuracy, speedAccuracy, fixTime, now);
    }

    public void stop() { reconcile(false, false, 0); }
    public boolean active() { return active; }
    public boolean ready(long now) { return active && filter.ready(now); }
    public boolean hasFix() { return active && filter.hasFix(); }
    public double speedKmh() { return filter.speedKmh(); }
    public long nextCheckDelayMs() { return active ? ACTIVE_CHECK_MS : IDLE_CHECK_MS; }
}
