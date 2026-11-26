package dev.cobalmoon.core.music;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LyricsTest {
    @TempDir Path dir;

    @Test
    void lrcLinesTagsAndRepeatedTimes() {
        Lyrics.Sheet s = Lyrics.parse("""
                ﻿[ti:Test Song]
                [ar:Test Band]
                [offset:+250]
                [00:12.50]Second line
                [00:05.00][00:30.00]First line, sung twice
                [00:20.123]<00:20.123>Word <00:21.00>timed
                [00:25.0]
                not a lyric line
                """);
        assertTrue(s.synced());
        assertEquals("Test Song", s.title());
        assertEquals("Test Band", s.artist());
        assertEquals(250, s.offsetMs());
        assertEquals(5, s.lines().size());
        assertEquals(5000, s.lines().get(0).timeMs());
        assertEquals("First line, sung twice", s.lines().get(0).text());
        assertEquals(12500, s.lines().get(1).timeMs(), "two digits are hundredths");
        assertEquals("Word timed", s.lines().get(2).text(), "word timings removed");
        assertEquals(20123, s.lines().get(2).timeMs());
        assertEquals("", s.lines().get(3).text(), "an empty line is a gap");
        assertEquals(30000, s.lines().get(4).timeMs());
    }

    @Test
    void theLineFollowsThePositionWithTheOffset() {
        Lyrics.Sheet s = Lyrics.parse("[00:01.00]a\n[00:03.00]b\n[00:05.00]c\n[offset:500]");
        assertEquals(-1, s.indexAt(0), "before the first line");
        assertEquals(0, s.indexAt(1000));
        assertEquals(0, s.indexAt(2400));
        assertEquals(1, s.indexAt(2500), "the file's offset shows lines half a second sooner");
        assertEquals(2, s.indexAt(60_000));
        assertFalse(Lyrics.parse("just words\nno times").synced(), "never invent times");
    }

    @Test
    void songsAreFoundByNameOrTags() throws Exception {
        Files.writeString(dir.resolve("Test Band - Test Song.lrc"), "[00:01.00]x");
        Files.createDirectories(dir.resolve("albums"));
        Files.writeString(dir.resolve("albums/whatever.lrc"), "[ti:Other Song]\n[ar:Someone]\n[00:01.00]y");
        Files.writeString(dir.resolve("Lonely Title.lrc"), "[00:01.00]z");
        Lyrics.Library lib = new Lyrics.Library(dir);
        lib.refresh();
        assertEquals(3, lib.files());
        assertEquals("Test Band - Test Song.lrc", lib.find("Test Band", "Test Song (Remastered 2011)").getFileName().toString());
        assertEquals("whatever.lrc", lib.find("SOMEONE", "Other Song").getFileName().toString(), "by its tags, any case");
        assertEquals("Lonely Title.lrc", lib.find("Anybody", "Lonely Title").getFileName().toString(), "by the title alone");
        assertNull(lib.find("Nobody", "Unknown"));
        Files.writeString(dir.resolve("New One.lrc"), "[00:01.00]n");
        lib.refresh();
        assertNotNull(lib.find("", "New One"), "a new file is picked up when the folder changes");
    }

    @Test
    void namesAreComparableAndSafe() {
        assertEquals("cancion de amor", Lyrics.normalize("Canción de Amor (feat. Alguien) [Live]"));
        assertEquals("song", Lyrics.normalize("Song - Remastered 2009"));
        assertEquals("AC_DC - Back_In Black.lrc", Lyrics.fileName("AC/DC", "Back:In Black"));
        assertEquals("Title.lrc", Lyrics.fileName("", "Title"));
    }

    @Test
    void linesFadeAsTheyScroll() {
        assertEquals(1f, FloatingLyrics.weight(0f, false, false), 1e-6f);
        assertEquals(0f, FloatingLyrics.weight(1f, false, false), 1e-6f, "no next line wanted");
        assertEquals(0.42f, FloatingLyrics.weight(1f, false, true), 1e-6f, "the next line, dimmer");
        assertEquals(0.42f, FloatingLyrics.weight(-1f, true, false), 1e-6f);
        assertEquals(0f, FloatingLyrics.weight(2f, true, true), 1e-6f);
        float last = 1f;
        for (float r = 0; r <= 1f; r += 0.05f) {
            float w = FloatingLyrics.weight(r, false, true);
            assertTrue(w <= last + 1e-6f, "never jumps up while scrolling away");
            last = w;
        }
    }
}
