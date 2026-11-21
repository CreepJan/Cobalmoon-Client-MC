package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TotemFeaturesTest {
    @Test
    void lifetimeRangeIsAlwaysValid() {
        assertArrayEquals(new int[]{60, 72}, TotemFeatures.lifeRange(60, 72));
        assertArrayEquals(new int[]{40, 90}, TotemFeatures.lifeRange(90, 40), "reversed values are used in order");
    }

    @Test
    void defaultsLookLikeMinecraft() {
        TotemFeatures t = new TotemFeatures();
        assertFalse(t.isEnabled());
        assertEquals(1, t.size.get());
        assertEquals(60, t.minLife.intValue());
        assertEquals(72, t.maxLife.intValue());
        assertTrue(t.animation.get());
        assertTrue(t.colorA.isHidden(), "colours only with custom colours on");
        assertFalse(t.lifeSwapped());
    }

    @Test
    void topPlayersSkipsYouAndSortsByCount() {
        var a = java.util.UUID.randomUUID();
        var b = java.util.UUID.randomUUID();
        var me = java.util.UUID.randomUUID();
        var counts = java.util.Map.of(a, 1, b, 3, me, 5);
        var names = java.util.Map.of(a, "Alex", b, "Steve", me, "Yo");
        var rows = TotemFeatures.topPlayers(counts, names, me, 5);
        assertEquals(2, rows.size());
        assertEquals("Steve", rows.get(0).getKey());
        assertEquals(1, TotemFeatures.topPlayers(counts, names, me, 1).size());
    }

    @Test
    void recordCountsOncePerActivation() {
        TotemFeatures t = new TotemFeatures();
        var id = java.util.UUID.randomUUID();
        t.record(id, "Steve", false);
        t.record(id, "Steve", false);
        t.record(null, null, true);
        assertEquals(2, t.countFor(id));
        assertEquals(3, t.seen());
        assertEquals(1, t.own());
        t.resetCounts();
        assertEquals(0, t.countFor(id));
        assertEquals(0, t.seen());
    }
}
