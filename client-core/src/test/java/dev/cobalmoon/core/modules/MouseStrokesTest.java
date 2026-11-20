package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MouseStrokesTest {
    @Test
    void trailFollowsMovementStaysInsideAndFades() {
        MouseStrokes m = new MouseStrokes();
        long t = 1_000_000_000L;
        for (int i = 0; i < 20; i++) m.add(40, 0, t += 16_000_000L);
        float[] x = new float[MouseStrokes.MAX_POINTS], y = new float[MouseStrokes.MAX_POINTS], a = new float[MouseStrokes.MAX_POINTS];
        int n = m.visible(t, x, y, a);
        assertEquals(20, n);
        assertTrue(x[n - 1] > x[0], "moving right moves the trail right");
        assertTrue(x[n - 1] <= 35, "never outside the area (half of 70)");
        assertEquals(0, y[n - 1], 1e-6);
        assertEquals(0, m.visible(t + 2_000_000_000L, x, y, a), "old points fade out");
        m.clear();
        assertEquals(0, m.visible(t, x, y, a));
    }

    @Test
    void boundedMemory() {
        MouseStrokes m = new MouseStrokes();
        long t = 0;
        for (int i = 0; i < 1000; i++) m.add(1, 1, t += 1_000_000L);
        float[] x = new float[MouseStrokes.MAX_POINTS], y = new float[MouseStrokes.MAX_POINTS], a = new float[MouseStrokes.MAX_POINTS];
        assertTrue(m.visible(t, x, y, a) <= MouseStrokes.MAX_POINTS);
    }
}
