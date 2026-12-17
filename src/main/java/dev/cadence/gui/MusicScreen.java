package dev.cadence.gui;

import dev.cadence.CadenceClient;
import dev.cadence.audio.Playback;
import dev.cadence.library.Library;
import dev.cadence.library.Stats;
import dev.cadence.library.Track;
import dev.cadence.net.Audius;
import dev.cadence.net.PlaylistInfo;
import dev.cadence.recommend.Recommender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * Spotify-style screen: sidebar, main list, now-playing bar.
 * ALL Minecraft-version-specific GUI/input calls live in this file, so if a 26.x signature
 * differs from what is written here, this is the only file you need to touch.
 */
public final class MusicScreen extends Screen {
    private static final int BG = 0xFF121212, SIDE = 0xFF000000, PANEL = 0xFF181818, HOVER = 0xFF2A2A2A,
            GREEN = 0xFF1DB954, WHITE = 0xFFFFFFFF, GRAY = 0xFFB3B3B3, DARK = 0xFF404040;
    private static final int SIDE_W = 130, BAR_H = 58, ROW_H = 20, SIDE_ROW = 14;

    private enum View { HOME, TRENDING, ALBUMS, LIKED, SEARCH, PLAYLIST, ALBUM }

    private record SearchRes(List<Track> tracks, List<PlaylistInfo> playlists) {}

    private record Row(String c1, String c2, String c3, Track track, Runnable action, boolean header) {}

    private record SideItem(String label, boolean active, boolean heading, Runnable action) {}

    private final Library lib = CadenceClient.library;
    private final Stats stats = CadenceClient.stats;
    private final Recommender rec = CadenceClient.recommender;
    private final Audius api = CadenceClient.audius;
    private final Playback pb = CadenceClient.playback;

    private View view = View.HOME;
    private String arg = "";
    private List<Row> rows = new ArrayList<>();
    private double scroll;
    private int hoverRow = -1;
    private EditBox search;
    private String query = "";
    private PlaylistInfo selectedAlbum;
    private int token;

    public MusicScreen() {
        super(Component.literal("Cadence"));
    }

    @Override
    protected void init() {
        String old = search == null ? "" : search.getValue();
        search = new EditBox(this.font, SIDE_W + 12, 10, 260, 18, Component.literal("Search"));
        search.setHint(Component.literal("Search songs, artists, albums - press Enter"));
        search.setValue(old);
        search.setResponder(s -> query = s);
        addRenderableWidget(search);
        rebuild();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- data

    private void setView(View v, String a) {
        view = v;
        arg = a;
        scroll = 0;
        rebuild();
    }

    private <T> void async(Callable<T> work, Function<T, List<Row>> build) {
        int mine = token;
        rows = new ArrayList<>(List.of(header("Loading…")));
        CompletableFuture.supplyAsync(() -> {
            try {
                return work.call();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }).whenComplete((res, err) -> Minecraft.getInstance().execute(() -> {
            if (mine != token) return; // user navigated away
            if (err != null) {
                rows = new ArrayList<>(List.of(header("Couldn't reach Audius"),
                        new Row("Check your internet connection, then reopen this tab.", "", "", null, null, false)));
            } else {
                rows = build.apply(res);
            }
        }));
    }

    private void rebuild() {
        token++;
        List<Row> r = new ArrayList<>();
        switch (view) {
            case HOME -> async(() -> rec.home(10), home -> {
                List<Row> out = new ArrayList<>();
                out.add(header("Made for you"));
                addTracks(out, home.madeForYou());
                out.add(header("Discover"));
                addTracks(out, home.discover());
                List<Track> recent = rec.recent(8);
                if (!recent.isEmpty()) {
                    out.add(header("Recently played"));
                    addTracks(out, recent);
                }
                return out;
            });
            case TRENDING -> async(() -> api.trending(null, 50), l -> {
                List<Row> out = new ArrayList<>();
                out.add(header("Trending this week"));
                addTracks(out, l);
                return out;
            });
            case ALBUMS -> async(() -> api.trendingAlbums(40), l -> {
                List<Row> out = new ArrayList<>();
                out.add(header("Trending albums & playlists"));
                addPlaylists(out, l);
                return out;
            });
            case ALBUM -> {
                PlaylistInfo info = selectedAlbum;
                async(() -> api.playlistTracks(info), l -> {
                    List<Row> out = new ArrayList<>();
                    out.add(header(info.name() + "  -  " + info.owner()));
                    out.add(action("▶  Play", () -> pb.playList(l, 0)));
                    addTracks(out, l);
                    return out;
                });
            }
            case SEARCH -> {
                String q = query.trim();
                if (q.isEmpty()) {
                    r.add(header("Type something in the search bar and press Enter"));
                    rows = r;
                } else {
                    async(() -> new SearchRes(api.search(q, 30), api.searchPlaylists(q, 8)), res -> {
                        List<Row> out = new ArrayList<>();
                        out.add(header("Songs for \"" + q + "\""));
                        addTracks(out, res.tracks());
                        if (!res.playlists().isEmpty()) {
                            out.add(header("Albums & playlists"));
                            addPlaylists(out, res.playlists());
                        }
                        return out;
                    });
                }
            }
            case LIKED -> {
                List<Track> l = rec.liked();
                r.add(header("Liked songs (" + l.size() + ")"));
                if (!l.isEmpty()) r.add(action("▶  Play liked songs", () -> pb.playList(l, 0)));
                else r.add(new Row("Right-click any song (or hover + L) to like it.", "", "", null, null, false));
                addTracks(r, l);
                rows = r;
            }
            case PLAYLIST -> {
                List<Track> l = lib.playlistTracks(arg);
                r.add(header(arg + "   (hover a song: [Del] remove)"));
                if (!l.isEmpty()) {
                    r.add(action("▶  Play", () -> pb.playList(l, 0)));
                    r.add(action("⤮  Shuffle play", () -> {
                        List<Track> sh = new ArrayList<>(l);
                        Collections.shuffle(sh);
                        pb.playList(sh, 0);
                    }));
                } else {
                    r.add(new Row("Empty. Hover a song and press the number key of this playlist to add it.", "", "", null, null, false));
                }
                addTracks(r, l);
                rows = r;
            }
        }
    }

    private void addPlaylists(List<Row> out, List<PlaylistInfo> l) {
        for (PlaylistInfo p : l) {
            out.add(new Row(p.name(), p.owner(), (p.album() ? "Album · " : "Playlist · ") + p.trackCount() + " songs",
                    null, () -> {
                        selectedAlbum = p;
                        setView(View.ALBUM, p.id());
                    }, false));
        }
    }

    private static Row header(String t) {
        return new Row(t, "", "", null, null, true);
    }

    private static Row action(String t, Runnable a) {
        return new Row(t, "", "", null, a, false);
    }

    private void addTracks(List<Row> out, List<Track> list) {
        for (int i = 0; i < list.size(); i++) {
            Track t = list.get(i);
            int idx = i;
            out.add(new Row(t.title(), t.artist(), t.album() == null || t.album().isBlank() ? t.genre() : t.album(), t,
                    () -> pb.playList(list, idx), false));
        }
    }

    // ---------------------------------------------------------------- render

    private int mainLeft() { return SIDE_W + 12; }
    private int mainTop() { return 40; }
    private int mainBottom() { return this.height - BAR_H - 6; }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, this.width, this.height, BG);
        renderSidebar(g, mx, my);
        renderRows(g, mx, my);
        renderBar(g, mx, my);
        super.extractRenderState(g, mx, my, delta); // draws the search box
    }

    private List<SideItem> sideItems() {
        List<SideItem> l = new ArrayList<>();
        l.add(new SideItem("Home", view == View.HOME, false, () -> setView(View.HOME, "")));
        l.add(new SideItem("Trending", view == View.TRENDING, false, () -> setView(View.TRENDING, "")));
        l.add(new SideItem("Albums", view == View.ALBUMS || view == View.ALBUM, false, () -> setView(View.ALBUMS, "")));
        l.add(new SideItem("♥ Liked Songs", view == View.LIKED, false, () -> setView(View.LIKED, "")));
        l.add(new SideItem("PLAYLISTS", false, true, null));
        for (String n : lib.playlistNames()) {
            l.add(new SideItem(n, view == View.PLAYLIST && arg.equals(n), false, () -> setView(View.PLAYLIST, n)));
        }
        l.add(new SideItem("+ New playlist", false, false, () -> {
            String n = lib.createPlaylist();
            setView(View.PLAYLIST, n);
        }));
        return l;
    }

    private void renderSidebar(GuiGraphicsExtractor g, int mx, int my) {
        g.fill(0, 0, SIDE_W, this.height - BAR_H, SIDE);
        g.text(this.font, "Cadence", 10, 10, GREEN);
        int y = 34;
        for (SideItem it : sideItems()) {
            boolean hov = it.action() != null && mx >= 0 && mx < SIDE_W && my >= y && my < y + SIDE_ROW;
            if (hov) g.fill(4, y - 1, SIDE_W - 4, y + SIDE_ROW - 1, HOVER);
            int c = it.heading() ? 0xFF777777 : it.active() ? GREEN : hov ? WHITE : GRAY;
            g.text(this.font, this.font.plainSubstrByWidth(it.label(), SIDE_W - 20), 10, y + 2, c);
            y += SIDE_ROW + (it.heading() ? 2 : 0);
        }
    }

    private void renderRows(GuiGraphicsExtractor g, int mx, int my) {
        int left = mainLeft(), right = this.width - 12, top = mainTop(), bottom = mainBottom();
        int w = right - left;
        int contentH = rows.size() * ROW_H;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentH - (bottom - top))));
        hoverRow = -1;
        Track cur = pb.current();
        for (int i = 0; i < rows.size(); i++) {
            int y = top + i * ROW_H - (int) scroll;
            if (y + ROW_H < top || y > bottom) continue;
            Row r = rows.get(i);
            boolean hov = mx >= left && mx < right && my >= Math.max(y, top) && my < Math.min(y + ROW_H, bottom);
            if (hov) hoverRow = i;
            if (r.header()) {
                g.text(this.font, this.font.plainSubstrByWidth(r.c1(), w), left, y + 6, WHITE);
                continue;
            }
            if (hov && (r.action() != null)) g.fill(left - 4, y, right, y + ROW_H - 2, HOVER);
            boolean playing = cur != null && r.track() != null && r.track().id().equals(cur.id());
            int c1 = playing ? GREEN : WHITE;
            int col2 = left + (int) (w * 0.42), col3 = left + (int) (w * 0.70);
            String t1 = r.c1();
            if (r.track() != null && stats.isLiked(r.track())) t1 = "♥ " + t1;
            g.text(this.font, this.font.plainSubstrByWidth(t1, col2 - left - 8), left, y + 6, c1);
            g.text(this.font, this.font.plainSubstrByWidth(r.c2(), col3 - col2 - 8), col2, y + 6, GRAY);
            g.text(this.font, this.font.plainSubstrByWidth(r.c3(), right - col3), col3, y + 6, GRAY);
        }
    }

    // bar geometry
    private int barTop() { return this.height - BAR_H; }
    private int cx() { return this.width / 2; }
    private int progL() { return cx() - 140; }
    private int progR() { return cx() + 140; }
    private int progY() { return barTop() + 36; }
    private int volL() { return this.width - 110; }
    private int volR() { return this.width - 14; }
    private int volY() { return barTop() + 30; }

    private void renderBar(GuiGraphicsExtractor g, int mx, int my) {
        int top = barTop();
        g.fill(0, top, this.width, this.height, PANEL);
        Track t = pb.current();
        if (t != null) {
            g.text(this.font, this.font.plainSubstrByWidth(t.title(), cx() - 170 - 12), 12, top + 14, WHITE);
            g.text(this.font, this.font.plainSubstrByWidth(t.artist(), cx() - 170 - 12), 12, top + 28, GRAY);
        } else {
            g.text(this.font, "Nothing playing", 12, top + 20, GRAY);
        }

        int by = top + 8;
        button(g, cx() - 70, by, "S", pb.shuffle, mx, my);
        button(g, cx() - 40, by, "<<", false, mx, my);
        button(g, cx() - 10, by, pb.audio.isActive() && !pb.audio.isPaused() ? "||" : ">", true, mx, my);
        button(g, cx() + 20, by, ">>", false, mx, my);
        button(g, cx() + 50, by, "R", pb.repeat, mx, my);

        long pos = pb.audio.positionMs(), dur = pb.audio.durationMs();
        g.text(this.font, fmt(pos), progL() - 34, progY() - 2, GRAY);
        g.text(this.font, dur > 0 ? fmt(dur) : "--:--", progR() + 6, progY() - 2, GRAY);
        g.fill(progL(), progY(), progR(), progY() + 4, DARK);
        if (dur > 0) g.fill(progL(), progY(), progL() + (int) ((progR() - progL()) * Math.min(1.0, pos / (double) dur)), progY() + 4, GREEN);

        g.text(this.font, "Vol", volL() - 22, volY() - 2, GRAY);
        g.fill(volL(), volY(), volR(), volY() + 4, DARK);
        g.fill(volL(), volY(), volL() + (int) ((volR() - volL()) * pb.audio.volume()), volY() + 4, GREEN);
    }

    private void button(GuiGraphicsExtractor g, int x, int y, String label, boolean on, int mx, int my) {
        boolean hov = mx >= x && mx < x + 24 && my >= y && my < y + 18;
        g.fill(x, y, x + 24, y + 18, hov ? HOVER : 0xFF222222);
        g.text(this.font, label, x + 12 - this.font.width(label) / 2, y + 5, on ? GREEN : WHITE);
    }

    private boolean inBtn(double mx, double my, int x, int y) {
        return mx >= x && mx < x + 24 && my >= y && my < y + 18;
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if (super.mouseClicked(event, doubleClick)) return true;

        // sidebar
        if (mx < SIDE_W && my < this.height - BAR_H) {
            int y = 34;
            for (SideItem it : sideItems()) {
                if (it.action() != null && my >= y && my < y + SIDE_ROW) {
                    it.action().run();
                    return true;
                }
                y += SIDE_ROW + (it.heading() ? 2 : 0);
            }
            return true;
        }

        // bar
        int by = barTop() + 8;
        if (my >= barTop()) {
            if (inBtn(mx, my, cx() - 70, by)) pb.shuffle = !pb.shuffle;
            else if (inBtn(mx, my, cx() - 40, by)) pb.previous();
            else if (inBtn(mx, my, cx() - 10, by)) pb.togglePause();
            else if (inBtn(mx, my, cx() + 20, by)) pb.next(true);
            else if (inBtn(mx, my, cx() + 50, by)) pb.repeat = !pb.repeat;
            else if (mx >= progL() && mx <= progR() && my >= progY() - 4 && my <= progY() + 8) {
                long dur = pb.audio.durationMs();
                if (dur > 0) pb.seek((long) (dur * (mx - progL()) / (progR() - progL())));
            } else if (mx >= volL() && mx <= volR() && my >= volY() - 4 && my <= volY() + 8) {
                pb.audio.setVolume((float) ((mx - volL()) / (volR() - volL())));
            }
            return true;
        }

        // rows
        if (hoverRow >= 0 && hoverRow < rows.size()) {
            Row r = rows.get(hoverRow);
            if (button == 1 && r.track() != null) { // right click = like / unlike
                lib.remember(r.track());
                stats.toggleLike(r.track());
                if (view == View.LIKED) rebuild();
                return true;
            }
            if (button == 0 && r.action() != null) {
                r.action().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll -= sy * ROW_H * 2;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (search != null && search.isFocused()) {
            if (event.key() == 257 || event.key() == 335) { // Enter
                query = search.getValue();
                setView(View.SEARCH, "");
                return true;
            }
            return super.keyPressed(event);
        }
        int key = event.key();
        Row hov = hoverRow >= 0 && hoverRow < rows.size() ? rows.get(hoverRow) : null;
        Track t = hov == null ? null : hov.track();

        if (key == 32) { // space
            pb.togglePause();
            return true;
        }
        if (t != null) {
            if (key == 76) { // L = like
                lib.remember(t);
                stats.toggleLike(t);
                if (view == View.LIKED) rebuild();
                return true;
            }
            if (key == 82) { // R = start song radio
                pb.playRadio(t);
                return true;
            }
            if (key >= 49 && key <= 57) { // 1-9 = add to playlist n
                List<String> names = lib.playlistNames();
                int n = key - 49;
                if (n < names.size()) lib.addToPlaylist(names.get(n), t);
                return true;
            }
            if (key == 261 && view == View.PLAYLIST) { // Delete = remove from playlist
                lib.removeFromPlaylist(arg, t);
                rebuild();
                return true;
            }
        }
        return super.keyPressed(event);
    }
}
