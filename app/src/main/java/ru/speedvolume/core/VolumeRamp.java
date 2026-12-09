package ru.speedvolume.core;

/** One device volume step per interval, with explicit respect for external changes and mute. */
public final class VolumeRamp {
    public enum WriteMethod { RELATIVE, ABSOLUTE }
    public static final long MANUAL_HOLD_MS = 20_000;
    private int observed;
    private int pending = -1;
    private long pendingUntil;
    private long blockedUntil;
    private long lastWrite = -1;
    private long manualUntil;
    private boolean userMuted;
    private boolean automaticZero;
    private WriteMethod nextMethod = WriteMethod.RELATIVE;
    private WriteMethod pendingMethod = WriteMethod.RELATIVE;
    private int appliedWrites;
    private int rejectedWrites;
    private int unconfirmedWrites;

    public VolumeRamp(int current, boolean muted) { resync(current, muted, 0); }

    public void resync(int current, boolean muted, long now) {
        observed = current;
        pending = -1;
        userMuted = current == 0 || muted;
        automaticZero = false;
        manualUntil = 0;
        blockedUntil = now + 2_000;
        lastWrite = -1;
        unconfirmedWrites = 0;
    }

    /** Returns -1 if no write should be made. Call only once for each observation. */
    public int next(long now, int current, boolean muted, int target, boolean allowed,
                    long riseInterval, long fallInterval) {
        if (pending >= 0) {
            if (current == pending) {
                appliedWrites++;
                unconfirmedWrites = 0;
                observed = current;
                automaticZero = current == 0;
                pending = -1;
            } else if (current == observed && now < pendingUntil) {
                // AudioManager can apply a write asynchronously. Never issue a second write yet.
                return -1;
            } else {
                if (current == observed) {
                    rejectPending();
                    blockedUntil = Math.max(blockedUntil, now + 5_000);
                }
                pending = -1;
            }
        }
        if (current != observed) {
            unconfirmedWrites = 0;
            observed = current;
            automaticZero = false;
            manualUntil = now + MANUAL_HOLD_MS;
            userMuted = current == 0 || muted;
        }
        if (muted && !automaticZero) userMuted = true;
        if (userMuted && current > 0 && !muted) {
            userMuted = false;
            manualUntil = now + MANUAL_HOLD_MS;
        }
        long interval = Math.max(1_000, target > current ? riseInterval : fallInterval);
        if (!allowed || target < 0 || userMuted || now < manualUntil || now < blockedUntil
                || (lastWrite >= 0 && now - lastWrite < interval) || target == current) {
            return -1;
        }
        pending = current + Integer.signum(target - current);
        pendingMethod = nextMethod;
        pendingUntil = now + 2_000;
        lastWrite = now;
        return pending;
    }

    public void writeFailed(int current, long now) {
        if (pending >= 0) rejectPending();
        observed = current;
        pending = -1;
        blockedUntil = now + 10_000;
    }

    public boolean userMuted() { return userMuted; }
    public long manualRemaining(long now) { return Math.max(0, manualUntil - now); }
    public WriteMethod writeMethod() { return pending >= 0 ? pendingMethod : nextMethod; }
    public int appliedWrites() { return appliedWrites; }
    public int rejectedWrites() { return rejectedWrites; }
    public int unconfirmedWrites() { return unconfirmedWrites; }

    private void rejectPending() {
        rejectedWrites++;
        unconfirmedWrites++;
        // Some vendor firmware silently rejects only absolute volume changes in background.
        // Start with relative one-step changes and keep whichever public API is confirmed.
        nextMethod = pendingMethod == WriteMethod.RELATIVE ? WriteMethod.ABSOLUTE : WriteMethod.RELATIVE;
    }
}

