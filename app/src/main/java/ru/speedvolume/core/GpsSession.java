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
    private boolean hadConfirmedSpeed;
    private long startedAt = -1;
    private long lastAcceptedAt = -1;
    private long lastHealthyAt = -1;
    private long confirmationUntil = -1;
    private boolean recovering;
    private long nextRetryAt = -1;
    private int recoveryAttempts;
    private String recoveryError = "";

    public GpsSession(Source source) { this.source = source; }

    /** Keeps one subscription and renews a stalled one without restarting the application. */
    public boolean reconcile(boolean selectedBluetoothConnected, boolean providerEnabled, long now) {
        boolean wanted = selectedBluetoothConnected && providerEnabled;
        if (!wanted) {
            if (!selectedBluetoothConnected) hadConfirmedSpeed = false;
            boolean hadSubscription = subscriptionMayExist;
            active = false;
            startedAt = -1;
            lastAcceptedAt = -1;
            lastHealthyAt = -1;
            confirmationUntil = -1;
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
        if (now >= reference && now - reference >= RECOVERY_TIMEOUT_MS) {
            if (lastAcceptedAt >= 0 && now - lastAcceptedAt < SpeedFilter.STALE_MS) {
                // Open one window for confirmation. Replacing a provisional fix cannot extend it.
                if (confirmationUntil < 0) confirmationUntil = lastAcceptedAt + SpeedFilter.STALE_MS;
                if (now < confirmationUntil) return false;
            }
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
        confirmationUntil = -1;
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
        confirmationUntil = -1;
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
                hadConfirmedSpeed = true;
                lastHealthyAt = fixTime;
                confirmationUntil = -1;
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
    /** A GPS gap in an established session uses the curve's standstill point. */
    public double controlSpeedKmh(long now) {
        if (ready(now)) return filter.speedKmh();
        return hadConfirmedSpeed ? 0 : Double.NaN;
    }
    public long nextCheckDelayMs() { return active ? ACTIVE_CHECK_MS : IDLE_CHECK_MS; }
    public boolean recovering() { return recovering; }
    public int recoveryAttempts() { return recoveryAttempts; }
    public String recoveryError() { return recoveryError; }
}
