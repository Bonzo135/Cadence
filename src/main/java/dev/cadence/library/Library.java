package dev.cadence.library;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Local persistence for a streaming catalog: remembers metadata of tracks you played / liked /
 * added to playlists (tracks.json) and your playlists (playlists.json). No audio files are stored.
 */
public final class Library {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path tracksFile, playlistFile;
    private final Map<String, Track> known = new LinkedHashMap<>();
    private Map<String, List<String>> playlists = new LinkedHashMap<>();

    public Library(Path dir) {
        tracksFile = dir.resolve("tracks.json");
        playlistFile = dir.resolve("playlists.json");
        try {
            if (Files.exists(tracksFile)) {
                Map<String, Track> m = GSON.fromJson(Files.readString(tracksFile),
                        new TypeToken<LinkedHashMap<String, Track>>() {}.getType());
                if (m != null) known.putAll(m);
            }
            if (Files.exists(playlistFile)) {
                Map<String, List<String>> m = GSON.fromJson(Files.readString(playlistFile),
                        new TypeToken<LinkedHashMap<String, List<String>>>() {}.getType());
                if (m != null) playlists = m;
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void remember(Track t) {
        if (known.put(t.id(), t) == null) saveTracks();
    }

    public synchronized Collection<Track> known() {
        return new ArrayList<>(known.values());
    }

    public synchronized List<String> playlistNames() {
        return new ArrayList<>(playlists.keySet());
    }

    public synchronized List<Track> playlistTracks(String name) {
        List<Track> out = new ArrayList<>();
        for (String id : playlists.getOrDefault(name, List.of())) {
            Track t = known.get(id);
            if (t != null) out.add(t);
        }
        return out;
    }

    public synchronized String createPlaylist() {
        int n = playlists.size() + 1;
        String name = "Playlist " + n;
        while (playlists.containsKey(name)) name = "Playlist " + (++n);
        playlists.put(name, new ArrayList<>());
        savePlaylists();
        return name;
    }

    public synchronized void addToPlaylist(String name, Track t) {
        List<String> l = playlists.get(name);
        if (l == null) return;
        remember(t);
        if (!l.contains(t.id())) {
            l.add(t.id());
            savePlaylists();
        }
    }

    public synchronized void removeFromPlaylist(String name, Track t) {
        List<String> l = playlists.get(name);
        if (l != null && l.remove(t.id())) savePlaylists();
    }

    private void saveTracks() {
        write(tracksFile, GSON.toJson(known));
    }

    private void savePlaylists() {
        write(playlistFile, GSON.toJson(playlists));
    }

    private static void write(Path p, String s) {
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, s);
        } catch (IOException ignored) {
        }
    }
}
