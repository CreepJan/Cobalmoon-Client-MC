package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.HitColorModule;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HitColorTest {
    @Test
    void fullOpacityIsReallyOpaque() {
        int[] rows = HitColorModule.rows(0x2255FF, 1f);
        // the shader keeps (alpha) of the entity: 0 means the hit colour covers it completely
        assertEquals(0x002255FF, rows[HitColorModule.ROWS - 1]);
        assertEquals(1f, HitColorModule.effectOf(rows[HitColorModule.ROWS - 1]), 1e-6);
    }

    @Test
    void zeroOpacityLeavesTheEntityAlone() {
        for (int p : HitColorModule.rows(0x2255FF, 0f)) assertEquals(0, HitColorModule.effectOf(p), 1e-6);
    }

    @Test
    void sliderValueIsTheDrawnOpacity() {
        int[] rows = HitColorModule.rows(0xFF0000, 0.6f);
        assertEquals(0.6f, HitColorModule.effectOf(rows[HitColorModule.ROWS - 1]), 1f / 255, "60 % on the slider is 60 % drawn");
        assertEquals(0.3f, HitColorModule.effectOf(HitColorModule.VANILLA), 0.01f, "vanilla's red is only about 30 %");
    }

    @Test
    void durationThenFade() {
        assertEquals(1f, HitColorModule.level(0, 0.5, 0.2));
        assertEquals(1f, HitColorModule.level(499, 0.5, 0.2));
        assertEquals(0.5f, HitColorModule.level(600, 0.5, 0.2), 1e-4);
        assertEquals(0f, HitColorModule.level(700, 0.5, 0.2));
        assertEquals(0f, HitColorModule.level(500, 0.5, 0), "no fade: it simply ends");
        assertEquals(HitColorModule.ROWS - 1, HitColorModule.rowFor(1f));
        assertEquals(0, HitColorModule.rowFor(0.05f));
        assertEquals(3, HitColorModule.rowFor(0.5f));
    }
}
