package dev.cadence.recommend;

import dev.cadence.library.Library;
import dev.cadence.library.Stats;
import dev.cadence.library.Track;
import dev.cadence.net.Audius;

import java.io.IOException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Taste-based recommender over live Audius data.
 * 1. Learns affinity for artists and genres from your history (likes, completions, skips, plays).
 * 2. Builds a candidate pool from trending (overall + your top genres) and searches for your top artists.
 * 3. Scores candidates: own history + artist affinity + genre affinity - recency penalty + jitter.
 * All methods that call the network must be run off the render thread.
 */
public final class Recommender {
    public record Home(List<Track> madeForYou, List<Track> discover) {}

    private final Library lib;
    private final Stats stats;
    private final Audius api;
    private final Random rng = new Random();

    public Recommender(Library lib, Stats stats, Audius api) {
        this.lib = lib;
        this.stats = stats;
        this.api = api;
    }

    private double own(Track t) {
        if (!stats.has(t.id())) return 0;
        Stats.TrackStat s = stats.get(t.id());
        return (s.liked ? 4 : 0) + s.completes - s.skips * 1.5 + Math.log1p(s.plays);
    }

    private Map<String, Double> affinity(Function<Track, String> key) {
        Map<String, Double> m = new HashMap<>();
        for (Track t : lib.known()) m.merge(key.apply(t), own(t), Double::sum);
        m.replaceAll((k, v) -> Math.max(-5, Math.min(10, v)));
        return m;
    }

    private static List<String> top(Map<String, Double> m, int n) {
        return m.entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(n).map(Map.Entry::getKey).collect(Collectors.toList());
    }

    private Collection<Track> candidates(Map<String, Double> artists, Map<String, Double> genres) throws IOException {
        Map<String, Track> pool = new LinkedHashMap<>();
        for (Track t : api.trending(null, 50)) pool.putIfAbsent(t.id(), t);
        for (String g : top(genres, 2)) {
            try {
                for (Track t : api.trending(g, 30)) pool.putIfAbsent(t.id(), t);
            } catch (IOException ignored) {
            }
        }
        for (String a : top(artists, 2)) {
            try {
                for (Track t : api.search(a, 15)) pool.putIfAbsent(t.id(), t);
            } catch (IOException ignored) {
            }
        }
        return pool.values();
    }

    public Home home(int n) throws IOException {
        Map<String, Double> art = affinity(Track::artist), gen = affinity(Track::genre);
        Collection<Track> pool = candidates(art, gen);
        long now = System.currentTimeMillis();

        List<Track> made = pool.stream()
                .sorted(Comparator.comparingDouble((Track t) -> -(own(t) + 0.6 * art.getOrDefault(t.artist(), 0.0)
                        + 0.5 * gen.getOrDefault(t.genre(), 0.0) + recency(t, now) + rng.nextDouble() * 0.7)))
                .limit(n).collect(Collectors.toList());
        Set<String> madeIds = made.stream().map(Track::id).collect(Collectors.toSet());

        List<Track> disc = pool.stream()
                .filter(t -> !madeIds.contains(t.id()) && (!stats.has(t.id()) || stats.get(t.id()).plays == 0))
                .sorted(Comparator.comparingDouble((Track t) -> -(art.getOrDefault(t.artist(), 0.0) * 0.5
                        + gen.getOrDefault(t.genre(), 0.0) * 0.7 + rng.nextDouble() * 1.5)))
                .limit(n).collect(Collectors.toList());
        return new Home(made, disc);
    }

    public List<Track> recent(int n) {
        return lib.known().stream()
                .filter(t -> stats.has(t.id()) && stats.get(t.id()).lastPlayed > 0)
                .sorted(Comparator.comparingLong((Track t) -> -stats.get(t.id()).lastPlayed))
                .limit(n).collect(Collectors.toList());
    }

    public List<Track> liked() {
        return lib.known().stream().filter(stats::isLiked).collect(Collectors.toList());
    }

    /** Song radio: the seed, then similar tracks (same artist > same genre > your taste). Blocking. */
    public List<Track> radio(Track seed, int n) throws IOException {
        Map<String, Track> pool = new LinkedHashMap<>();
        try {
            for (Track t : api.search(seed.artist(), 20)) pool.putIfAbsent(t.id(), t);
        } catch (IOException ignored) {
        }
        for (Track t : api.trending(seed.genre(), 40)) pool.putIfAbsent(t.id(), t);
        pool.remove(seed.id());
        Map<String, Double> art = affinity(Track::artist);
        List<Track> out = new ArrayList<>();
        out.add(seed);
        pool.values().stream()
                .sorted(Comparator.comparingDouble((Track t) -> -((t.artist().equals(seed.artist()) ? 3 : 0)
                        + (t.genre().equals(seed.genre()) ? 2 : 0) + 0.3 * own(t)
                        + 0.2 * art.getOrDefault(t.artist(), 0.0) + rng.nextDouble())))
                .limit(n - 1).forEach(out::add);
        return out;
    }

    private double recency(Track t, long now) {
        if (!stats.has(t.id())) return 0;
        long last = stats.get(t.id()).lastPlayed;
        if (last == 0) return 0;
        double h = (now - last) / 3_600_000.0;
        return h < 1 ? -3 : h < 12 ? -1 : 0;
    }
}
