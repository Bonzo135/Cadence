package dev.cadence.audio;

import javazoom.jl.decoder.*;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;

final class Mp3Source implements PcmSource {
    private final InputStream raw;
    private final Bitstream bs;
    private final Decoder dec = new Decoder();
    private final AudioFormat fmt;
    private final long durationMs;
    private byte[] pending;
    private int pos;

    Mp3Source(InputStream in, long knownDurationMs) throws Exception {
        raw = new BufferedInputStream(in, 1 << 16);
        bs = new Bitstream(raw);
        Header h = bs.readFrame();
        if (h == null) throw new IOException("Empty or invalid MP3");
        durationMs = knownDurationMs;
        SampleBuffer out = (SampleBuffer) dec.decodeFrame(h, bs);
        fmt = new AudioFormat(dec.getOutputFrequency(), 16, dec.getOutputChannels(), true, false);
        pending = toBytes(out);
        bs.closeFrame();
    }

    private static byte[] toBytes(SampleBuffer sb) {
        short[] s = sb.getBuffer();
        int len = sb.getBufferLength();
        byte[] b = new byte[len * 2];
        for (int i = 0; i < len; i++) {
            b[2 * i] = (byte) (s[i] & 0xFF);
            b[2 * i + 1] = (byte) ((s[i] >> 8) & 0xFF);
        }
        return b;
    }

    @Override
    public AudioFormat format() {
        return fmt;
    }

    @Override
    public long durationMs() {
        return durationMs;
    }

    @Override
    public int read(byte[] buf) throws IOException {
        try {
            while (pos >= pending.length) {
                Header h = bs.readFrame();
                if (h == null) return -1;
                pending = toBytes((SampleBuffer) dec.decodeFrame(h, bs));
                pos = 0;
                bs.closeFrame();
            }
        } catch (BitstreamException | DecoderException e) {
            throw new IOException(e);
        }
        int n = Math.min(buf.length, pending.length - pos);
        System.arraycopy(pending, pos, buf, 0, n);
        pos += n;
        return n;
    }

    @Override
    public void close() {
        try {
            bs.close();
        } catch (BitstreamException ignored) {
        }
        try {
            raw.close();
        } catch (IOException ignored) {
        }
    }
}
