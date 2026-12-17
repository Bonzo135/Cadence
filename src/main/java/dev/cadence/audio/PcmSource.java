package dev.cadence.audio;

import dev.cadence.library.Track;
import dev.cadence.net.Audius;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;

/** Decoded audio as 16-bit signed little-endian PCM. */
public interface PcmSource extends AutoCloseable {
    AudioFormat format();

    /** Total length in ms, or 0 if unknown. */
    long durationMs();

    /** Reads PCM bytes. Returns -1 at end of stream. */
    int read(byte[] buf) throws IOException;

    @Override
    void close();

    static PcmSource open(Track t, Audius api) throws Exception {
        return new Mp3Source(api.openStream(t), t.durationMs());
    }
}
