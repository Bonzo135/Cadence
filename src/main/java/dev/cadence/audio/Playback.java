package dev.cadence.audio;

import dev.cadence.library.Library;
import dev.cadence.library.Stats;
import dev.cadence.net.Audius;
import dev.cadence.library.Track;
import dev.cadence.recommend.Recommender;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Queue + transport controls on top of {@link AudioPlayer}; records history for the recommender. */
public final class Playback implements AudioPlayer.Listener {
    public final AudioPlayer audio;
    private final Library lib;
    private final Stats stats;
    private final Recommender recommender;
    private final Random rng = new Random();

    private List<Track> queue = new ArrayList<>();
    private int index = -1;
    public volatile boolean shuffle;
    public volatile boolean repeat;

    public Playback(Library lib, Stats stats, Recommender recommender, Audius api) {
        this.lib = lib;
        this.audio = new AudioPlayer(this, api);
        this.stats = stats;
        this.recommender = recommender;
    }

    public synchronized void playList(List<Track> tracks, int start) {
        if (tracks.isEmpty()) return;
        queue = new ArrayList<>(tracks);
        index = Math.max(0, Math.min(start, queue.size() - 1));
        startCurrent();
    }

    public void playRadio(Track seed) {
        Thread th = new Thread(() -> {
            try {
                playList(recommender.radio(seed, 30), 0);
            } catch (Exception e) {
                System.err.println("[Cadence] Radio failed: " + e);
            }
        }, "Cadence-Radio");
        th.setDaemon(true);
        th.start();
    }

    private void startCurrent() {
        Track t = current();
        if (t == null) return;
        lib.remember(t);
        stats.recordPlay(t);
        audio.play(t, 0);
    }

    public synchronized Track current() {
        return index >= 0 && index < queue.size() ? queue.get(index) : null;
    }

    public synchronized List<Track> queue() {
        return new ArrayList<>(queue);
    }

    public void togglePause() {
        if (audio.isActive()) audio.setPaused(!audio.isPaused());
        else if (current() != null) startCurrent();
    }

    public synchronized void next(boolean byUser) {
        if (queue.isEmpty()) return;
        Track c = current();
        if (byUser && c != null && audio.positionMs() < 30_000) stats.recordSkip(c);
        if (shuffle) index = rng.nextInt(queue.size());
        else index++;
        if (index >= queue.size()) {
            if (repeat) index = 0;
            else {
                index = queue.size() - 1;
                audio.stop();
                return;
            }
        }
        startCurrent();
    }

    public synchronized void previous() {
        if (queue.isEmpty()) return;
        if (audio.positionMs() > 3000) {
            audio.play(current(), 0);
            return;
        }
        index = Math.max(0, index - 1);
        startCurrent();
    }

    public synchronized void seek(long ms) {
        Track c = current();
        if (c != null) audio.play(c, Math.max(0, ms));
    }

    @Override
    public void onFinished(Track t, boolean completed) {
        if (completed) stats.recordComplete(t);
        next(false);
    }
}
