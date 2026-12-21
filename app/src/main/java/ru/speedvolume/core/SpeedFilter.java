package ru.speedvolume.core;

/** Uses the monotonic clock for fix ordering, filtering and loss detection. */
public final class SpeedFilter {
    public static final long STALE_MS = 8_000;
    private long lastFix = -1;
    private double lastRaw;
    private double smoothed;
    private int consecutive;

    public boolean accept(double metersPerSecond, double accuracyMeters,
                          double speedAccuracy, long fixTime, long now) {
        if (!Double.isFinite(metersPerSecond) || metersPerSecond < 0 || metersPerSecond > 85
                || !Double.isFinite(accuracyMeters) || accuracyMeters < 0 || accuracyMeters > 50
                || (!Double.isNaN(speedAccuracy) && (!Double.isFinite(speedAccuracy)
                    || speedAccuracy < 0 || speedAccuracy > 2.5))
                || fixTime < 0 || now < fixTime || now - fixTime > 3_000 || fixTime <= lastFix) {
            return false;
        }
        boolean reacquired = lastFix < 0 || fixTime - lastFix >= STALE_MS;
        double deltaSeconds = reacquired ? 0 : (fixTime - lastFix) / 1000.0;
        boolean jump = !reacquired && Math.abs(metersPerSecond - lastRaw) > Math.max(8, 12 * deltaSeconds);
        if (jump && consecutive >= 2) return false;
        double kmh = metersPerSecond * 3.6;
        if (kmh < 3) kmh = 0;
        // An unconfirmed fix can be wrong while satellites are reacquired.
        // A contradictory fix becomes the first sample of a new pair.
        boolean firstSample = reacquired || jump;
        if (firstSample || consecutive == 1) {
            smoothed = kmh;
        } else {
            // Three second low-pass filter, independent of GPS update frequency.
            double alpha = 1 - Math.exp(-deltaSeconds / 3.0);
            smoothed += alpha * (kmh - smoothed);
        }
        consecutive = firstSample ? 1 : 2;
        lastFix = fixTime;
        lastRaw = metersPerSecond;
        return true;
    }

    public boolean ready(long now) {
        return consecutive >= 2 && lastFix >= 0 && now >= lastFix && now - lastFix < STALE_MS;
    }

    public boolean hasFix() { return lastFix >= 0; }
    public double speedKmh() { return smoothed; }
    public void invalidate() { lastFix = -1; consecutive = 0; }
}

