package ru.speedvolume;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.session.MediaSession;
import ru.speedvolume.core.VolumeWriteStrategy.Method;

/** Absolute writes only. Own session stays inactive and never starts playback or audio focus. */
final class MediaVolumeWriter implements AutoCloseable {
    private final Context context;
    private final AudioManager audio;
    private MediaSession session;
    private boolean closed;

    MediaVolumeWriter(Context context, AudioManager audio) {
        this.context = context.getApplicationContext();
        this.audio = audio;
    }

    void write(int index, Method method) {
        if (closed) throw new IllegalStateException("Volume writer is closed");
        if (method == Method.AUDIO_MANAGER) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0);
            return;
        }
        if (session == null) {
            MediaSession candidate = new MediaSession(context, "SpeedVolumePreciseVolume");
            try {
                candidate.setPlaybackToLocal(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                candidate.setActive(false);
                session = candidate;
            } catch (RuntimeException error) {
                candidate.release();
                throw error;
            }
        }
        // Local-session volume is handled by the system MediaSessionService/AudioService
        // path, while a direct AudioManager call can be filtered by vendor client code.
        // Never set the session active, request audio focus, or start a silent player.
        session.getController().setVolumeTo(index, 0);
    }

    void suspend() {
        if (session != null) {
            session.release();
            session = null;
        }
    }

    @Override public void close() {
        closed = true;
        suspend();
    }
}
