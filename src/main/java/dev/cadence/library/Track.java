package dev.cadence.library;

/** A streamable song. {@code id} looks like "audius:XYZ12". */
public record Track(String id, String title, String artist, String genre, String album, long durationMs) {
    public String albumKey() {
        return album == null || album.isBlank() ? artist + " — " + genre : artist + " — " + album;
    }

    public Track withAlbum(String a) {
        return new Track(id, title, artist, genre, a, durationMs);
    }
}
