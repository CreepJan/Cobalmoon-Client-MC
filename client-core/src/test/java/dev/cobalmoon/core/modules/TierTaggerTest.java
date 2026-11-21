/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TierTaggerTest {
    @Test
    void readsRankings() {
        var r = TierTagger.parse("{\"sword\":{\"tier\":3,\"pos\":0,\"retired\":false},\"axe\":{\"tier\":1,\"pos\":1,\"retired\":true},\"bad\":{\"tier\":9,\"pos\":0}}");
        assertEquals(new TierTagger.Ranking(3, true, false), r.get("sword"));
        assertEquals(new TierTagger.Ranking(1, false, true), r.get("axe"));
        assertNull(r.get("bad"), "tiers outside 1-5 are ignored");
        assertTrue(TierTagger.parse("[]").isEmpty());
    }

    @Test
    void labelsAndBest() {
        assertEquals("HT3", TierTagger.label(new TierTagger.Ranking(3, true, false)));
        assertEquals("LT1", TierTagger.label(new TierTagger.Ranking(1, false, false)));
        var rk = Map.of("sword", new TierTagger.Ranking(3, true, false), "axe", new TierTagger.Ranking(1, false, true),
                "pot", new TierTagger.Ranking(2, true, false));
        assertEquals("axe", TierTagger.pick(rk, "highest", true).getKey());
        assertEquals("pot", TierTagger.pick(rk, "highest", false).getKey(), "retired skipped when asked");
        assertEquals("sword", TierTagger.pick(rk, "SWORD", true).getKey());
        assertNull(TierTagger.pick(rk, "uhc", true), "never guessed");
        assertEquals(10, TierTagger.labels().length);
    }
}
