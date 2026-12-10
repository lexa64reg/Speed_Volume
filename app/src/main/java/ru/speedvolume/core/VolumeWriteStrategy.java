package ru.speedvolume.core;

/** Chooses between two absolute APIs using actual AudioManager observations as confirmation. */
public final class VolumeWriteStrategy {
    public enum Method { MEDIA_SESSION, AUDIO_MANAGER }

    private Method selected = Method.MEDIA_SESSION;
    private Method pending;
    private boolean pendingBackground;
    private final long[][] requests = new long[2][2];
    private final long[][] confirmations = new long[2][2];
    private final long[][] rejections = new long[2][2];

    public Method requested(boolean background) {
        pending = selected;
        pendingBackground = background;
        record(requests);
        return pending;
    }

    public void confirmed() {
        if (pending == null) return;
        record(confirmations);
        selected = pending;
        pending = null;
    }

    public void rejected() {
        if (pending == null) return;
        record(rejections);
        selected = pending == Method.MEDIA_SESSION ? Method.AUDIO_MANAGER : Method.MEDIA_SESSION;
        pending = null;
    }

    private void record(long[][] counters) {
        counters[pending.ordinal()][0]++;
        if (pendingBackground) counters[pending.ordinal()][1]++;
    }

    public Method selected() { return selected; }
    public long requests(Method method, boolean backgroundOnly) { return requests[method.ordinal()][backgroundOnly ? 1 : 0]; }
    public long confirmations(Method method, boolean backgroundOnly) { return confirmations[method.ordinal()][backgroundOnly ? 1 : 0]; }
    public long rejections(Method method, boolean backgroundOnly) { return rejections[method.ordinal()][backgroundOnly ? 1 : 0]; }
}
