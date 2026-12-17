package dev.cadence.audio;

import dev.cadence.library.Track;
import dev.cadence.net.Audius;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * Low-level streaming player. Runs on its own thread and talks to Java Sound directly,
 * so it is independent from Minecraft's sound engine (and keeps playing in menus).
 */
public final class AudioPlayer {
    public interface Listener {
        /** Called on the audio thread when a track ends naturally or fails. */
        void onFinished(Track t, boolean completed);
    }

    private final Listener listener;
    private final Audius api;
    private volatile Worker worker;
    private volatile boolean paused;
    private volatile float volume = 0.8f;
    private volatile long positionMs;
    private volatile long durationMs;
    private volatile Track current;

    public AudioPlayer(Listener l, Audius api) {
        this.listener = l;
        this.api = api;
    }

    public synchronized void play(Track t, long startMs) {
        if (worker != null) worker.cancelled = true;
        current = t;
        paused = false;
        positionMs = startMs;
        durationMs = 0;
        Worker w = new Worker(t, startMs);
        worker = w;
        Thread th = new Thread(w, "Cadence-Audio");
        th.setDaemon(true);
        th.start();
    }

    public synchronized void stop() {
        if (worker != null) worker.cancelled = true;
        worker = null;
        current = null;
        paused = false;
        positionMs = 0;
    }

    public void setPaused(boolean p) {
        paused = p;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isActive() {
        return worker != null && current != null;
    }

    public void setVolume(float v) {
        volume = Math.max(0f, Math.min(1f, v));
    }

    public float volume() {
        return volume;
    }

    public long positionMs() {
        return positionMs;
    }

    public long durationMs() {
        return durationMs;
    }

    public Track current() {
        return current;
    }

    private final class Worker implements Runnable {
        final Track track;
        final long startMs;
        volatile boolean cancelled;

        Worker(Track t, long startMs) {
            this.track = t;
            this.startMs = startMs;
        }

        @Override
        public void run() {
            PcmSource src = null;
            SourceDataLine line = null;
            boolean completed = false;
            try {
                src = PcmSource.open(track, api);
                AudioFormat fmt = src.format();
                if (!cancelled) durationMs = src.durationMs();
                int frame = fmt.getFrameSize();
                double bps = fmt.getFrameRate() * frame;
                byte[] buf = new byte[4096];

                long skip = (long) (startMs / 1000.0 * bps);
                while (skip > 0 && !cancelled) {
                    int n = src.read(buf);
                    if (n < 0) break;
                    skip -= n;
                }

                line = AudioSystem.getSourceDataLine(fmt);
                line.open(fmt, (int) (bps / 4));
                line.start();

                int n;
                while (!cancelled && (n = src.read(buf)) >= 0) {
                    n -= n % frame;
                    applyVolume(buf, n);
                    int off = 0;
                    while (off < n && !cancelled) {
                        if (paused) {
                            line.stop();
                            while (paused && !cancelled) Thread.sleep(40);
                            if (cancelled) break;
                            line.start();
                        }
                        off += line.write(buf, off, n - off);
                        positionMs = startMs + line.getMicrosecondPosition() / 1000;
                    }
                }
                if (!cancelled) {
                    line.drain();
                    completed = true;
                }
            } catch (Exception e) {
                System.err.println("[Cadence] Playback error for " + track.id() + ": " + e);
            } finally {
                if (line != null) {
                    if (cancelled) line.flush();
                    line.close();
                }
                if (src != null) src.close();
            }
            if (!cancelled) listener.onFinished(track, completed);
        }

        private void applyVolume(byte[] b, int n) {
            float v = volume;
            v = v * v; // perceptual curve
            for (int i = 0; i + 1 < n; i += 2) {
                short s = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
                s = (short) (s * v);
                b[i] = (byte) (s & 0xFF);
                b[i + 1] = (byte) ((s >> 8) & 0xFF);
            }
        }
    }
}
