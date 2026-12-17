package dev.cadence.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Listening history that feeds the recommender. Saved to stats.json. */
public final class Stats {
    public static final class TrackStat {
        public int plays;
        public int completes;
        public int skips;
        public boolean liked;
        public long lastPlayed;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private Map<String, TrackStat> map = new HashMap<>();

    public Stats(Path file) {
        this.file = file;
        try {
            if (Files.exists(file)) {
                Map<String, TrackStat> m = GSON.fromJson(Files.readString(file),
                        new TypeToken<Map<String, TrackStat>>() {}.getType());
                if (m != null) map = m;
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized TrackStat get(String id) {
        return map.computeIfAbsent(id, k -> new TrackStat());
    }

    public synchronized boolean has(String id) {
        return map.containsKey(id);
    }

    public synchronized void recordPlay(Track t) {
        TrackStat s = get(t.id());
        s.plays++;
        s.lastPlayed = System.currentTimeMillis();
        save();
    }

    public synchronized void recordComplete(Track t) {
        get(t.id()).completes++;
        save();
    }

    public synchronized void recordSkip(Track t) {
        get(t.id()).skips++;
        save();
    }

    public synchronized boolean toggleLike(Track t) {
        TrackStat s = get(t.id());
        s.liked = !s.liked;
        save();
        return s.liked;
    }

    public synchronized boolean isLiked(Track t) {
        TrackStat s = map.get(t.id());
        return s != null && s.liked;
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(map));
        } catch (IOException ignored) {
        }
    }
}
