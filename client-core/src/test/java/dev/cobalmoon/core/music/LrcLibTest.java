/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LrcLibTest {
    private static JsonObject rec(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    @Test
    void pickKeepsSyncedResultsCloseInLength() {
        JsonArray a = JsonParser.parseString("""
                [{"id":1,"duration":200,"syncedLyrics":null,"plainLyrics":"x"},
                 {"id":2,"duration":230,"syncedLyrics":"[00:01.00]far"},
                 {"id":3,"duration":202,"syncedLyrics":"[00:01.00]close"},
                 {"id":4,"duration":201.5,"syncedLyrics":"[00:01.00]closest"}]""").getAsJsonArray();
        assertEquals(4, LrcLib.pick(a, 201).get("id").getAsInt());
        assertNull(LrcLib.pick(a, 100), "nothing within 3 s");
        assertNotNull(LrcLib.pick(a, 0), "unknown length: any synced one");
        assertNull(LrcLib.pick(new JsonArray(), 200));
    }

    @Test
    void fromRecordBuildsAnLrcOrSaysWhy() {
        LrcLib.Fetched f = LrcLib.fromRecord(rec("{\"instrumental\":false,\"syncedLyrics\":\"[00:01.00]Hello\\n[00:03.00]World\"}"),
                "Artist", "Song", "Album");
        assertEquals(LrcLib.Result.FOUND, f.result());
        Lyrics.Sheet s = Lyrics.parse(f.lrc());
        assertTrue(s.synced());
        assertEquals(2, s.lines().size());
        assertEquals("Artist", s.artist());
        assertEquals("Song", s.title());

        assertEquals(LrcLib.Result.INSTRUMENTAL, LrcLib.fromRecord(rec("{\"instrumental\":true,\"syncedLyrics\":null}"), "a", "b", "").result());
        LrcLib.Fetched plain = LrcLib.fromRecord(rec("{\"instrumental\":false,\"syncedLyrics\":null,\"plainLyrics\":\"x\"}"), "a", "b", null);
        assertEquals(LrcLib.Result.UNSYNCED, plain.result());
        assertNull(plain.lrc());
        assertTrue(plain.retryAt() > System.currentTimeMillis());
    }
}
