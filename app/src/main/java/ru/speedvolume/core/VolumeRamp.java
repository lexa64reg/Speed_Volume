package ru.speedvolume.core;

/** Absolute volume commands, moving by one percentage point at the configured interval. */
public final class VolumeRamp {
    private final int minimum;
    private final int maximum;
    private int observed;
    private int pending = -1;
    private long pendingUntil;
    private long blockedUntil;
    private long lastWrite = -1;
    private boolean userMuted;
    private boolean automaticZero;
    private int appliedWrites;
    private int rejectedWrites;
    private int unconfirmedWrites;

    public VolumeRamp(int current, boolean muted) { this(current, muted, 0, 100); }

    public VolumeRamp(int current, boolean muted, int minimum, int maximum) {
        if (minimum < 0 || maximum < minimum) throw new IllegalArgumentException("Invalid volume range");
        this.minimum = minimum;
        this.maximum = maximum;
        resync(current, muted, 0);
    }

    public void resync(int current, boolean muted, long now) {
        observed = current;
        pending = -1;
        userMuted = current == 0 || muted;
        automaticZero = false;
        blockedUntil = now + 2_000;
        lastWrite = -1;
        unconfirmedWrites = 0;
    }

    /** Returns an absolute index, or -1. External changes never start a manual hold timer. */
    public int next(long now, int current, boolean muted, int target, boolean allowed,
                    long riseInterval, long fallInterval) {
        if (pending >= 0 && current == pending) {
            appliedWrites++;
            unconfirmedWrites = 0;
            observed = current;
            automaticZero = current == 0;
            pending = -1;
        } else if (current != observed) {
            // Rebase immediately after a button press, another app or Bluetooth feedback.
            observed = current;
            pending = -1;
            unconfirmedWrites = 0;
            automaticZero = false;
            userMuted = current == 0 || muted;
        } else if (pending >= 0) {
            if (muted && !automaticZero) {
                pending = -1;
                userMuted = true;
            } else if (now < pendingUntil) return -1;
            else {
                rejectPending();
                blockedUntil = Math.max(blockedUntil, now + 5_000);
            }
        }
        if (muted && !automaticZero) userMuted = true;
        if (userMuted && current > 0 && !muted) userMuted = false;
        long interval = interval(current, target, riseInterval, fallInterval);
        if (!allowed || maximum <= minimum || target < minimum || target > maximum || userMuted
                || now < blockedUntil || (lastWrite >= 0 && now - lastWrite < interval)
                || target == current) return -1;
        pending = nextIndex(current, target);
        pendingUntil = now + 2_000;
        lastWrite = now;
        return pending;
    }

    private int nextIndex(int current, int target) {
        int direction = Integer.signum(target - current);
        int percent = (int) Math.round((current - minimum) * 100.0 / (maximum - minimum));
        int index = minimum + (int) Math.round((maximum - minimum) * (percent + direction) / 100.0);
        // Never cross the requested curve target, even on the last, shorter step.
        int next = direction > 0 ? Math.min(target, Math.max(current + 1, index))
                : Math.max(target, Math.min(current - 1, index));
        return Math.max(minimum, Math.min(maximum, next));
    }

    public long nextCheckDelayMs(long now, int current, int target, boolean allowed,
                                 long riseInterval, long fallInterval) {
        if (!allowed || maximum <= minimum || target < minimum || target > maximum || userMuted
                || now < blockedUntil || target == current) return 1_000;
        long interval = interval(current, target, riseInterval, fallInterval);
        long remaining = lastWrite < 0 ? 0 : lastWrite + interval - now;
        if (pending >= 0 && remaining <= 0) {
            remaining = Math.min(interval, Math.max(1, pendingUntil - now));
        }
        return Math.max(1, Math.min(1_000, remaining));
    }

    private static long interval(int current, int target, long riseInterval, long fallInterval) {
        return Math.max(500, target > current ? riseInterval : fallInterval);
    }

    public void writeFailed(int current, long now) {
        if (pending >= 0) rejectPending();
        observed = current;
        pending = -1;
        blockedUntil = now + 10_000;
    }

    public boolean userMuted() { return userMuted; }
    public boolean rangeMatches(int minimum, int maximum) { return this.minimum == minimum && this.maximum == maximum; }
    public int appliedWrites() { return appliedWrites; }
    public int rejectedWrites() { return rejectedWrites; }
    public int unconfirmedWrites() { return unconfirmedWrites; }

    private void rejectPending() {
        pending = -1;
        rejectedWrites++;
        unconfirmedWrites++;
    }
}
