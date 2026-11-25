package dev.cobalmoon.core.atmosphere;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AtmosphereStateTest {
    @Test
    void everythingSurvivesSaveAndLoad() {
        AtmosphereState s = new AtmosphereState();
        s.quality = AtmosphereState.Quality.HIGH;
        s.depth3d = false;
        SkyConfig ow = s.of(AtmosphereState.Dim.OVERWORLD);
        SkyPreset.AURORA.applyTo(ow);
        ow.intensity = 1.25f;
        ow.saturation = 0.4f;
        ow.temperature = -0.5f;
        SkyPreset.ECLIPSE.applyTo(s.of(AtmosphereState.Dim.END));
        s.of(AtmosphereState.Dim.NETHER).fogDensity = 2f;
        s.saveCustom(ow, "Mi cielo");

        AtmosphereState back = AtmosphereState.fromJson(s.toJson());
        assertEquals(AtmosphereState.Quality.HIGH, back.quality);
        assertFalse(back.depth3d);
        SkyConfig b = back.of(AtmosphereState.Dim.OVERWORLD);
        assertEquals("aurora", b.preset);
        assertTrue(b.aurora);
        assertEquals(1.25f, b.intensity, 1e-6);
        assertEquals(0.4f, b.saturation, 1e-6);
        assertEquals(-0.5f, b.temperature, 1e-6);
        assertEquals("Mi cielo 1", b.custom);
        assertEquals("eclipse", back.of(AtmosphereState.Dim.END).preset);
        assertEquals(2f, back.of(AtmosphereState.Dim.NETHER).fogDensity, 1e-6);
        assertEquals(1, back.customs.size());
        assertEquals(SkyPreset.AURORA, back.customs.get(0).sky().base());
    }

    @Test
    void savedPresetsGetFreeNames() {
        AtmosphereState s = new AtmosphereState();
        SkyConfig c = s.of(AtmosphereState.Dim.OVERWORLD);
        assertEquals("Mi cielo 1", s.saveCustom(c, "Mi cielo").name());
        assertEquals("Mi cielo 2", s.saveCustom(c, "Mi cielo").name());
    }

    @Test
    void brokenOrMissingDataGivesDefaults() {
        AtmosphereState s = AtmosphereState.fromJson("{not json");
        assertTrue(s.of(AtmosphereState.Dim.OVERWORLD).isVanilla());
        assertEquals(AtmosphereState.Quality.BALANCED, s.quality);
        SkyConfig c = SkyConfig.fromJson(java.util.Map.of("preset", "does-not-exist", "intensity", 99));
        assertTrue(c.isVanilla());
        assertEquals(1.5f, c.intensity, 1e-6); // clamped
    }

    @Test
    void neutralColoursNeedNoPostPass() {
        SkyConfig c = new SkyConfig();
        assertFalse(c.gradeActive());
        c.contrast = 1.2f;
        assertTrue(c.gradeActive());
        c.resetGrade();
        assertFalse(c.gradeActive());
    }

    @Test
    void colourValuesPackIntoOnePixel() {
        int neutral = ColorGrade.encode(0f, 1f, 1f, 0f);
        assertEquals(128, (neutral >> 16) & 0xFF, 1); // brightness 0 -> middle (±1 from rounding)
        assertEquals(128, (neutral >> 8) & 0xFF, 1);  // contrast 1 -> middle
        assertEquals(128, neutral & 0xFF, 1);         // saturation 1 -> middle
        assertEquals(128, neutral >>> 24, 1);         // temperature 0 -> middle
        int extreme = ColorGrade.encode(0.5f, 1.4f, 2f, 1f);
        assertEquals(0xFFFFFFFF, extreme);
    }

    @Test
    void eachSkyHasItsOwnBrightness() {
        java.util.Set<Float> levels = new java.util.HashSet<>();
        int own = 0;
        for (SkyPreset p : SkyPreset.values()) {
            if (p.keepsVanillaSky()) continue; // the game's own day and night light
            own++;
            SkyConfig c = new SkyConfig();
            p.applyTo(c);
            assertTrue(c.skyLight > 0f && c.skyLight <= 1f, p.id);
            levels.add(c.skyLight);
            assertEquals(c.skyLight, SkyConfig.fromJson(c.toJson()).skyLight, 1e-6);
        }
        assertEquals(own, levels.size(), "no two skies share a brightness");
        SkyConfig eclipse = new SkyConfig(), sunset = new SkyConfig();
        SkyPreset.ECLIPSE.applyTo(eclipse);
        SkyPreset.ASTRAL_SUNSET.applyTo(sunset);
        assertTrue(eclipse.skyLight < sunset.skyLight, "the eclipse is darker than the sunset");
    }

    @Test
    void presetsOnlyHideWhatTheyReplace() {
        for (SkyPreset p : SkyPreset.values()) assertEquals(!p.keepsVanillaSky(), p.hidesSun(), p.id + " sun");
        assertTrue(SkyPreset.COBALMOON.featuredMoon());
        assertTrue(SkyPreset.VANILLA.keepsSunrise());
        for (SkyPreset p : SkyPreset.values()) assertSame(p, SkyPreset.byId(p.id));
    }
}
