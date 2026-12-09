package ru.speedvolume.core;

/** One device command per interval, with explicit respect for external changes and mute. */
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
    private int writeFrom;
    private int writeGoal;
    private int confirmedFrom;
    private int confirmedTo;
    private int confirmedGoal;
    private WriteMethod confirmedMethod = WriteMethod.RELATIVE;
    private boolean hasConfirmed;
    private long feedbackUntil;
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
        hasConfirmed = false;
        feedbackUntil = 0;
    }

    /** Returns -1 if no write should be made. Call only once for each observation. */
    public int next(long now, int current, boolean muted, int target, boolean allowed,
                    long riseInterval, long fallInterval) {
        if (pending >= 0) {
            if (matchesPending(current)) {
                appliedWrites++;
                unconfirmedWrites = 0;
                observed = current;
                automaticZero = current == 0;
                confirmedFrom = writeFrom;
                confirmedTo = current;
                confirmedGoal = writeGoal;
                confirmedMethod = pendingMethod;
                hasConfirmed = true;
                feedbackUntil = pendingUntil;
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
            if (matchesFeedback(now, current)) {
                confirmedTo = current;
                automaticZero = current == 0;
            } else {
                hasConfirmed = false;
                feedbackUntil = 0;
                automaticZero = false;
                manualUntil = now + MANUAL_HOLD_MS;
                userMuted = current == 0 || muted;
            }
        }
        if (muted && !automaticZero) userMuted = true;
        if (userMuted && current > 0 && !muted) {
            userMuted = false;
            manualUntil = now + MANUAL_HOLD_MS;
            hasConfirmed = false;
            feedbackUntil = 0;
        }
        long interval = interval(current, target, riseInterval, fallInterval);
        if (!allowed || target < 0 || userMuted || now < manualUntil || now < blockedUntil
                || (lastWrite >= 0 && now - lastWrite < interval) || target == current
                || alreadyNearest(current, target)) {
            return -1;
        }
        writeFrom = current;
        writeGoal = target;
        pending = current + Integer.signum(target - current);
        pendingMethod = nextMethod;
        pendingUntil = now + 2_000;
        lastWrite = now;
        return pending;
    }

    /** Keep ordinary one-second checks except when a shorter control deadline is due. */
    public long nextCheckDelayMs(long now, int current, int target, boolean allowed,
                                 long riseInterval, long fallInterval) {
        if (!allowed || target < 0 || userMuted || now < manualUntil || now < blockedUntil
                || target == current || alreadyNearest(current, target)) return 1_000;
        long interval = interval(current, target, riseInterval, fallInterval);
        long remaining = lastWrite < 0 ? 0 : lastWrite + interval - now;
        if (pending >= 0 && remaining <= 0) {
            // A delayed acknowledgement must not cause either repeated writes or a busy loop.
            remaining = Math.min(interval, Math.max(1, pendingUntil - now));
        }
        return Math.max(1, Math.min(1_000, remaining));
    }

    private static long interval(int current, int target, long riseInterval, long fallInterval) {
        return Math.max(500, target > current ? riseInterval : fallInterval);
    }

    private boolean matchesPending(int current) {
        // A nonzero curve target never authorizes treating an unexpected mute as our command.
        if (current == 0 && writeGoal != 0) return false;
        if (current == pending) return true;
        // Relative commands use the device's step, which can span several reported indices.
        return pendingMethod == WriteMethod.RELATIVE
                && Integer.signum(current - writeFrom) == Integer.signum(pending - writeFrom);
    }

    private boolean matchesFeedback(long now, int current) {
        // Bluetooth can report a second, quantized value for the same command. This window
        // stays anchored to the command, and never grows with subsequent observations.
        return hasConfirmed && now < feedbackUntil && confirmedMethod == WriteMethod.RELATIVE
                && (current != 0 || confirmedGoal == 0)
                && Integer.signum(current - confirmedFrom) == Integer.signum(confirmedTo - confirmedFrom);
    }

    private boolean alreadyNearest(int current, int target) {
        // If a coarse device step overshot the curve, do not bounce between two indices
        // when the current endpoint is closer. A curve target of zero remains explicit.
        return hasConfirmed && nextMethod == WriteMethod.RELATIVE && confirmedMethod == WriteMethod.RELATIVE
                && current == confirmedTo && target != 0 && Math.abs(confirmedTo - confirmedFrom) > 1
                && Integer.signum(target - current) == -Integer.signum(confirmedTo - confirmedFrom)
                && Math.abs(target - current) <= Math.abs(target - confirmedFrom);
    }

    public void writeFailed(int current, long now) {
        if (pending >= 0) rejectPending();
        observed = current;
        pending = -1;
        hasConfirmed = false;
        feedbackUntil = 0;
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
        hasConfirmed = false;
        feedbackUntil = 0;
        // Some vendor firmware silently rejects only absolute volume changes in background.
        // Start with relative one-step changes and keep whichever public API is confirmed.
        nextMethod = pendingMethod == WriteMethod.RELATIVE ? WriteMethod.ABSOLUTE : WriteMethod.RELATIVE;
    }
}

