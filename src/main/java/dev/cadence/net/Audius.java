package dev.cadence.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cadence.library.Track;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Client for the free public Audius REST API (no API key needed for reads).
 * Docs: https://docs.audius.org/developers/guides/rest-api
 * Audius asks apps to pass app_name and to credit artists (we always show the artist name).
 */
public final class Audius {
    private static final String APP = "Cadence";
    private static final String[] HOSTS = {
            "https://api.audius.co/v1",
            "https://discoveryprovider.audius.co/v1"
    };
    private static final String PREFIX = "audius:";

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private JsonObject getJson(String path, String query) throws IOException {
        IOException last = null;
        for (String host : HOSTS) {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(host + path + "?" + query + "&app_name=" + APP))
                        .timeout(Duration.ofSeconds(15)).header("Accept", "application/json").GET().build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 200) return JsonParser.parseString(res.body()).getAsJsonObject();
                last = new IOException("HTTP " + res.statusCode() + " from " + host);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("No Audius host reachable");
    }

    // ------------------------------------------------------------ tracks

    public List<Track> trending(String genre, int limit) throws IOException {
        String q = "limit=" + limit + "&time=week" + (genre == null || genre.isBlank() ? "" : "&genre=" + enc(genre));
        return tracks(getJson("/tracks/trending", q).getAsJsonArray("data"), "");
    }

    public List<Track> search(String query, int limit) throws IOException {
        return tracks(getJson("/tracks/search", "query=" + enc(query) + "&limit=" + limit).getAsJsonArray("data"), "");
    }

    // ------------------------------------------------------------ albums / playlists

    public List<PlaylistInfo> trendingAlbums(int limit) throws IOException {
        List<PlaylistInfo> all = playlists(getJson("/playlists/trending", "limit=" + limit).getAsJsonArray("data"));
        List<PlaylistInfo> albums = all.stream().filter(PlaylistInfo::album).toList();
        return albums.size() >= 5 ? albums : all;
    }

    public List<PlaylistInfo> searchPlaylists(String query, int limit) throws IOException {
        return playlists(getJson("/playlists/search", "query=" + enc(query) + "&limit=" + limit).getAsJsonArray("data"));
    }

    public List<Track> playlistTracks(PlaylistInfo p) throws IOException {
        return tracks(getJson("/playlists/" + enc(p.id()) + "/tracks", "limit=100").getAsJsonArray("data"), p.name());
    }

    // ------------------------------------------------------------ streaming

    /** Opens the MP3 stream for a track (follows Audius' redirect to a content node). */
    public InputStream openStream(Track t) throws IOException {
        String raw = t.id().startsWith(PREFIX) ? t.id().substring(PREFIX.length()) : t.id();
        IOException last = null;
        for (String host : HOSTS) {
            try {
                HttpRequest req = HttpRequest.newBuilder(
                        URI.create(host + "/tracks/" + enc(raw) + "/stream?app_name=" + APP)).GET().build();
                HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (res.statusCode() == 200) return res.body();
                res.body().close();
                last = new IOException("Stream HTTP " + res.statusCode());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Stream unavailable");
    }

    // ------------------------------------------------------------ parsing

    private static String str(JsonObject o, String k, String def) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? def : e.getAsString();
    }

    private static String owner(JsonObject o) {
        JsonElement u = o.get("user");
        return u != null && u.isJsonObject() ? str(u.getAsJsonObject(), "name", "Unknown artist") : "Unknown artist";
    }

    private static List<Track> tracks(JsonArray arr, String album) {
        List<Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            JsonElement stream = o.get("is_streamable");
            if (stream != null && !stream.isJsonNull() && !stream.getAsBoolean()) continue;
            String id = str(o, "id", null);
            if (id == null) continue;
            long durMs = o.has("duration") && !o.get("duration").isJsonNull() ? o.get("duration").getAsLong() * 1000 : 0;
            out.add(new Track(PREFIX + id, str(o, "title", "Untitled"), owner(o), str(o, "genre", "Other"), album, durMs));
        }
        return out;
    }

    private static List<PlaylistInfo> playlists(JsonArray arr) {
        List<PlaylistInfo> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id", null);
            if (id == null) continue;
            int count = o.has("track_count") && !o.get("track_count").isJsonNull() ? o.get("track_count").getAsInt() : 0;
            boolean album = o.has("is_album") && !o.get("is_album").isJsonNull() && o.get("is_album").getAsBoolean();
            out.add(new PlaylistInfo(id, str(o, "playlist_name", "Untitled"), owner(o), count, album));
        }
        return out;
    }
}
