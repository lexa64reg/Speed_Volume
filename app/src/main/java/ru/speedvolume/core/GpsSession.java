package ru.speedvolume.core;

/** Owns the GPS subscription. Bluetooth presence, not playback, controls its lifetime. */
public final class GpsSession {
    public static final long ACTIVE_CHECK_MS = 1_000;
    public static final long IDLE_CHECK_MS = 30_000;
    public static final long RECOVERY_TIMEOUT_MS = 60_000;
    public static final long RECOVERY_RETRY_MS = 30_000;

    public interface Source {
        void subscribe();
        void unsubscribe();
    }

    private final Source source;
    private final SpeedFilter filter = new SpeedFilter();
    private boolean active;
    private boolean subscriptionMayExist;
    private long startedAt = -1;
    private long lastAcceptedAt = -1;
    private long lastHealthyAt = -1;
    private boolean recovering;
    private long nextRetryAt = -1;
    private int recoveryAttempts;
    private String recoveryError = "";

    public GpsSession(Source source) { this.source = source; }

    /** Keeps one subscription and renews a stalled one without restarting the application. */
    public boolean reconcile(boolean selectedBluetoothConnected, boolean providerEnabled, long now) {
        boolean wanted = selectedBluetoothConnected && providerEnabled;
        if (!wanted) {
            boolean hadSubscription = subscriptionMayExist;
            active = false;
            startedAt = -1;
            lastAcceptedAt = -1;
            lastHealthyAt = -1;
            recovering = false;
            recoveryError = "";
            nextRetryAt = -1;
            filter.invalidate();
            removeSubscription();
            return hadSubscription;
        }
        if (!active) {
            if (recovering && now < nextRetryAt) return false;
            if (!recovering) return begin(now, false);
            recoveryAttempts++;
            try {
                removeSubscription();
                return begin(now, true);
            } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
                deferRetry(now, error);
                return true;
            }
        }

        long reference = lastHealthyAt >= 0 ? lastHealthyAt : startedAt;
        // A first good sample after a tunnel gets time for the second confirmation.
        boolean receivingFreshSample = lastAcceptedAt >= 0 && now - lastAcceptedAt < SpeedFilter.STALE_MS;
        if (now >= reference && now - reference >= RECOVERY_TIMEOUT_MS && !receivingFreshSample) {
            recovering = true;
            recoveryAttempts++;
            active = false;
            filter.invalidate();
            try {
                removeSubscription();
                return begin(now, true);
            } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
                deferRetry(now, error);
                return true;
            }
        }
        return false;
    }

    private boolean begin(long now, boolean recoveryAttempt) {
        filter.invalidate();
        startedAt = now;
        lastAcceptedAt = -1;
        lastHealthyAt = -1;
        try {
            source.subscribe();
            subscriptionMayExist = true;
            active = true;
            nextRetryAt = -1;
            recoveryError = "";
            return true;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
            active = false;
            if (!recoveryAttempt) throw error;
            deferRetry(now, error);
            return true;
        }
    }

    private void deferRetry(long now, RuntimeException error) {
        active = false;
        startedAt = -1;
        lastAcceptedAt = -1;
        lastHealthyAt = -1;
        recovering = true;
        recoveryError = error.getClass().getSimpleName();
        nextRetryAt = now + RECOVERY_RETRY_MS;
    }

    private void removeSubscription() {
        if (subscriptionMayExist) {
            source.unsubscribe();
            subscriptionMayExist = false;
        }
    }

    public boolean accept(double speed, double accuracy, double speedAccuracy, long fixTime, long now) {
        // A recently cached fix from before the reconnection must not resume automation.
        boolean accepted = active && fixTime >= startedAt && filter.accept(speed, accuracy, speedAccuracy, fixTime, now);
        if (accepted) {
            lastAcceptedAt = fixTime;
            if (filter.ready(now)) {
                lastHealthyAt = fixTime;
                recovering = false;
                recoveryError = "";
            }
        }
        return accepted;
    }

    public void stop() { reconcile(false, false, 0); }
    public boolean active() { return active; }
    public boolean ready(long now) { return active && filter.ready(now); }
    public boolean hasFix() { return active && filter.hasFix(); }
    public double speedKmh() { return filter.speedKmh(); }
    public long nextCheckDelayMs() { return active ? ACTIVE_CHECK_MS : IDLE_CHECK_MS; }
    public boolean recovering() { return recovering; }
    public int recoveryAttempts() { return recoveryAttempts; }
    public String recoveryError() { return recoveryError; }
}
