package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GammaUtilsTest {
    private static GammaUtils quiet() {
        GammaUtils g = new GammaUtils();
        g.message.set(false); // no overlay message outside the game
        return g;
    }

    @Test
    void defaultsMatchMinecraftUntilTurnedOn() {
        GammaUtils g = quiet();
        assertFalse(g.isEnabled());
        assertEquals(100, g.normal.get());
        assertEquals(1500, g.alternate.get());
        assertEquals(0.5, GammaUtils.gamma(0.5), "off: Minecraft's own value is used");
    }

    @Test
    void switchesAndAdjustsWithinLimits() {
        GammaUtils g = quiet();
        g.setEnabled(true);
        assertEquals(1.0, (double) GammaUtils.gamma(0.5), 1e-9, "100% is factor 1");
        g.switchValue();
        assertTrue(g.toggled());
        assertEquals(15.0, (double) GammaUtils.gamma(0.5), 1e-9);
        g.adjust(1);
        assertEquals(1500, g.target(), "the maximum holds");
        g.switchValue();
        assertFalse(g.toggled());
        g.max.set(300.0);
        g.switchValue();
        assertEquals(300, g.target(), "the alternate value is limited too");
        g.limit.set(false);
        g.switchValue();
        g.switchValue();
        assertEquals(1500, g.target(), "without limits the full range is used");
    }

    @Test
    void limitsAreAlwaysValid() {
        assertArrayEquals(new double[]{0, 1500}, GammaUtils.range(false, 400, 200));
        assertArrayEquals(new double[]{200, 400}, GammaUtils.range(true, 400, 200), "swapped limits are used in order");
        assertArrayEquals(new double[]{50, 900}, GammaUtils.range(true, 50, 900));
    }

    @Test
    void smoothTransition() {
        assertEquals(550, GammaUtils.approach(100, 1500, 4500, 0.1), 1e-9);
        assertEquals(1500, GammaUtils.approach(1400, 1500, 4500, 0.1), "never past the target");
        assertEquals(1000, GammaUtils.approach(1500, 100, 5000, 0.1), 1e-9, "downwards too");
    }
}
