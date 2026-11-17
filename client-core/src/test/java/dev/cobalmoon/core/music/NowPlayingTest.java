package dev.cobalmoon.core.music;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NowPlayingTest {
    @Test
    void positionMovesWhilePlayingAndStopsWhenPaused() {
        var playing = new NowPlaying.Track("Song", "Artist", "", "Spotify.exe", 60_000, 200_000, 1_000_000, true, 1_000_000);
        assertEquals(75_000, playing.positionAt(1_015_000));
        assertEquals(200_000, playing.positionAt(9_000_000)); // never past the end
        var paused = new NowPlaying.Track("Song", "Artist", "", "Spotify.exe", 60_000, 200_000, 1_000_000, false, 1_000_000);
        assertEquals(60_000, paused.positionAt(1_015_000));
    }

    @Test
    void clockFormat() {
        assertEquals("0:00", NowPlaying.clock(0));
        assertEquals("1:24", NowPlaying.clock(84_999));
        assertEquals("1:02:03", NowPlaying.clock(3_723_000));
    }

    @Test
    void readsHelperLines() {
        NowPlaying np = NowPlaying.get();
        np.accept(JsonParser.parseString("{\"ok\":true,\"title\":\"Runaway\",\"artist\":\"kamshi\",\"album\":\"\",\"app\":\"Spotify.exe\","
                + "\"pos\":84000,\"dur\":135000,\"updated\":0,\"playing\":true,\"key\":\"k\",\"cover\":\"\"}").getAsJsonObject());
        var t = np.track();
        assertNotNull(t);
        assertEquals("Runaway", t.title());
        assertEquals("kamshi", t.artist());
        assertEquals(135_000, t.durationMs());
        assertTrue(t.playing());
        assertArrayEquals(new byte[0], np.takeCover()); // "no cover" is reported once
        assertNull(np.takeCover());
        np.accept(JsonParser.parseString("{\"ok\":false}").getAsJsonObject());
        assertNull(np.track());
    }

    @Test
    void appNames() {
        assertEquals("Spotify", dev.cobalmoon.core.modules.ExtraHudModules.Music.appName("Spotify.exe"));
        assertEquals("Spotify", dev.cobalmoon.core.modules.ExtraHudModules.Music.appName("SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify"));
        assertEquals("Chrome", dev.cobalmoon.core.modules.ExtraHudModules.Music.appName("Chrome"));
    }
}
