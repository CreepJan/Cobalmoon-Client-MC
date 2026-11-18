package dev.cobalmoon.core;

import dev.cobalmoon.core.atmosphere.ColorGrade;
import dev.cobalmoon.core.modules.Saturation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SaturationTest {
    @Test
    void zeroIsGreyAndDoubleIsMoreVivid() {
        int grey = Saturation.apply(0xD04020, 0f);
        assertEquals((grey >> 16) & 0xFF, (grey >> 8) & 0xFF);
        assertEquals((grey >> 8) & 0xFF, grey & 0xFF);
        assertEquals(0xD04020, Saturation.apply(0xD04020, 1f), "100 % changes nothing");
        int vivid = Saturation.apply(0xA06050, 2f);
        assertTrue(((vivid >> 16) & 0xFF) - (vivid & 0xFF) > 0xA0 - 0x50, "the gap between channels grows");
    }

    @Test
    void withAtmosphereTheyMultiplyOnce() {
        assertEquals(0.25f, ColorGrade.combinedSaturation(0.5f, 0.5f), 1e-6);
        assertEquals(1.3f, ColorGrade.combinedSaturation(1f, 1.3f), 1e-6, "Atmosphere neutral: only the module");
        assertEquals(0.7f, ColorGrade.combinedSaturation(0.7f, 1f), 1e-6, "module at 100 %: only Atmosphere");
        assertEquals(2f, ColorGrade.combinedSaturation(1.8f, 2f), 1e-6, "capped at 200 %");
        assertEquals(0f, ColorGrade.combinedSaturation(1.5f, 0f), 1e-6, "0 % is grey whatever Atmosphere says");
    }

    @Test
    void valueRangeAndDefault() {
        Saturation s = new Saturation();
        assertFalse(s.enabledByDefault());
        assertEquals(100, s.percent());
        s.setPercent(250);
        assertEquals(200, s.percent());
        s.setPercent(-5);
        assertEquals(0, s.percent());
        s.setPercent(37.4);
        assertEquals(37, s.percent(), 1e-9, "whole percent");
    }
}
