package dev.cobalmoon.core.atmosphere;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CustomSkiesTest {
    private static int alpha(int argb) { return argb >>> 24; }

    @Test
    void energyImagesWrapRoundAndKeepTheHorizonClean() {
        for (int[] img : new int[][]{SkyArt.web(128, 64, 1, true), SkyArt.web(128, 64, 1, false),
                SkyArt.plasma(128, 64, 2, true), SkyArt.plasma(128, 64, 2, false)}) {
            long lit = 0, seam = 0;
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 128; x++) if (alpha(img[y * 128 + x]) > 40) lit++;
                seam += Math.abs(alpha(img[y * 128]) - alpha(img[y * 128 + 127]));
            }
            assertTrue(lit > 100, "there is something to see");
            assertTrue(seam / 64.0 < 60, "the left and right edges meet without a seam: " + seam / 64.0);
            for (int x = 0; x < 128; x++) assertEquals(0, alpha(img[63 * 128 + x]), "nothing below the horizon");
        }
        assertEquals(0f, SkyArt.domeFade(1f), 1e-6f);
        assertEquals(1f, SkyArt.domeFade(0.5f), 1e-6f);
        assertTrue(SkyArt.domeFade(0.02f) < 0.2f, "soft at the very top");
    }

    @Test
    void smallImagesHaveTheirShape() {
        int[] crescent = SkyArt.crescent(64);
        assertTrue(alpha(crescent[32 * 64 + 50]) > alpha(crescent[32 * 64 + 14]) + 100, "lit on one side");
        int[] ring = SkyArt.ring(64);
        assertTrue(alpha(ring[32 * 64 + 51]) > alpha(ring[32 * 64 + 32]), "bright rim, darker middle");
        int[] haze = SkyArt.haze(4, 32);
        assertTrue(alpha(haze[31 * 4]) > alpha(haze[0]), "strongest at the bottom");
    }

    @Test
    void theSkyCanShowByNightOrBetweenHours() {
        float noon = 0f, midnight = (float) Math.PI;
        assertEquals(1f, Atmosphere.daylightAt(noon), 1e-6f);
        assertEquals(0f, Atmosphere.daylightAt(midnight), 1e-6f);
        assertEquals(12f, Atmosphere.hourAt(noon), 1e-3f);
        assertEquals(0f, Atmosphere.hourAt(midnight) % 24, 1e-3f);
        assertEquals(1f, Atmosphere.shownAt(SkyConfig.When.ALWAYS, noon, 0, 0), 1e-6f);
        assertEquals(0f, Atmosphere.shownAt(SkyConfig.When.NIGHT, noon, 0, 0), 1e-6f);
        assertEquals(1f, Atmosphere.shownAt(SkyConfig.When.NIGHT, midnight, 0, 0), 1e-6f);
        // 19:00 to 06:00 wraps past midnight: shown at midnight, not at noon, half-way into the first half hour at 19:15
        assertEquals(1f, Atmosphere.shownAt(SkyConfig.When.HOURS, midnight, 19, 6), 1e-6f);
        assertEquals(0f, Atmosphere.shownAt(SkyConfig.When.HOURS, noon, 19, 6), 1e-6f);
        float at1915 = (float) ((19.25 - 12) / 24 * 2 * Math.PI);
        assertEquals(0.5f, Atmosphere.shownAt(SkyConfig.When.HOURS, at1915, 19, 6), 1e-3f);
        for (float a = 0; a < 6.3f; a += 0.01f) {
            float s = Atmosphere.shownAt(SkyConfig.When.HOURS, a, 19, 6);
            assertTrue(s >= 0 && s <= 1);
        }
        assertEquals(1f, Atmosphere.shownAt(SkyConfig.When.NIGHT, Float.NaN, 0, 0), 1e-6f, "before the first frame: shown");
    }

    @Test
    void layersCarryTheirParametersAndStayWithinLimits() {
        float[] p = SkyPainter.params(SkyPainter.WEB, new float[]{0.1f, 0.2f, 0.3f}, 12.5f, 1.4f, 1.7f, 2f, 0.9f, 0.8f);
        assertArrayEquals(new float[]{0.1f, 0.2f, 0.3f, SkyPainter.WEB, 12.5f, 1.4f, 1.7f, 2f, 0.9f, 0.8f, 0, 0, 0, 0, 0, 0}, p, 1e-6f,
                "column-major: secondary colour and mode, then time, brightness, density, detail, then the layer's own values");
        assertEquals(SkyPainter.MAX_SPARKS, SkyPainter.sparkCount(2f, AtmosphereState.Quality.HIGH));
        assertEquals(0, SkyPainter.sparkCount(0f, AtmosphereState.Quality.BALANCED));
        float[] warm = SkyPainter.glowed(new float[]{1f, 0.5f, 0f}, 2f);
        assertTrue(warm[2] > 0.4f, "brightness pushes the core towards white");
    }

    @Test
    void meteorsAreOccasionalAndTheSameEachTime() {
        int frames = 0, with = 0;
        for (float t = 0; t < 600; t += 0.1f) {
            frames++;
            float[] m = SkyPainter.meteor(t, 1f);
            if (m != null) {
                with++;
                assertTrue(m[3] >= 0 && m[3] <= 1);
                assertArrayEquals(m, SkyPainter.meteor(t, 1f), 1e-6f);
            }
        }
        assertTrue(with > 0 && with < frames * 0.4, "now and then: " + with + "/" + frames);
    }

    @Test
    void everySkySavesItsNewOptionsAndOldSavesGetThePresetLook() {
        SkyConfig c = new SkyConfig();
        SkyPreset.ELECTRIC_WEB.applyTo(c);
        c.filamentDensity = 1.7f;
        c.primary = 0x123456;
        c.when = SkyConfig.When.HOURS;
        c.fromHour = 20;
        c.moonStyle = SkyPreset.MoonStyle.CRESCENT;
        SkyConfig back = SkyConfig.fromJson(new com.google.gson.Gson().fromJson(new com.google.gson.Gson().toJson(c.toJson()), Map.class));
        assertEquals(1.7f, back.filamentDensity, 1e-4f);
        assertEquals(0x123456, back.primary);
        assertEquals(SkyConfig.When.HOURS, back.when);
        assertEquals(20f, back.fromHour, 1e-4f);
        assertEquals(SkyPreset.MoonStyle.CRESCENT, back.moonStyle);
        assertTrue(back.filaments);

        // a Cobalmoon sky saved before Custom Skies (no new keys) gets its eclipse moon, halo and sparks
        SkyConfig old = SkyConfig.fromJson(Map.of("preset", "cobalmoon", "intensity", 1.2, "stars", false));
        assertEquals(SkyPreset.MoonStyle.ECLIPSED, old.moonStyle);
        assertTrue(old.halo && old.particles);
        assertFalse(old.stars, "what was saved is kept");
        assertEquals(1.2f, old.intensity, 1e-4f);
    }

    @Test
    void presetsOnlyOfferWhatTheyUse() {
        for (SkyPreset p : SkyPreset.values()) {
            SkyConfig c = new SkyConfig();
            p.applyTo(c);
            assertEquals(p.uses(SkyPreset.Element.FILAMENTS), c.filaments, p + " filaments");
            assertEquals(p.uses(SkyPreset.Element.METEORS), c.meteors, p + " meteors");
            assertNotNull(SkyPreset.byId(p.id));
        }
        assertTrue(SkyPreset.COBALMOON.featuredMoon() && SkyPreset.VOID_MOON.featuredMoon() && SkyPreset.STARFALL.featuredMoon());
        assertFalse(SkyPreset.VANILLA_ENHANCED.featuredMoon(), "keeps Minecraft's moon");
        assertTrue(SkyPreset.VANILLA_ENHANCED.keepsVanillaSky() && !SkyPreset.VANILLA_ENHANCED.hidesSun());
        assertFalse(SkyPreset.ELECTRIC_WEB.uses(SkyPreset.Element.MOON), "no moon controls on a sky without one");
    }

    @Test
    void energyGlowLeavesMostOfTheSkyDark() {
        for (int[] img : new int[][]{SkyArt.plasma(256, 128, 303, false), SkyArt.web(256, 128, 101, false)}) {
            long bright = 0, total = 0;
            double mean = 0;
            for (int y = 20; y < 90; y++) for (int x = 0; x < 256; x++) {
                int a = alpha(img[y * 256 + x]);
                mean += a;
                total++;
                if (a > 90) bright++;
            }
            mean /= total;
            System.out.printf("glow mean %.1f, bright %.1f%%%n", mean, 100.0 * bright / total);
            assertTrue(bright < total * 0.2, "filaments, not a wash of colour: " + 100.0 * bright / total + "%");
            assertTrue(mean < 60, "mean " + mean);
        }
    }

    @Test
    void menuPicturesShowTheSkyAndAreQuickToMake() {
        for (SkyPreset preset : new SkyPreset[]{SkyPreset.ELECTRIC_WEB, SkyPreset.COBALMOON, SkyPreset.AMBER_PLASMA}) {
            SkyConfig c = new SkyConfig();
            preset.applyTo(c);
            float[] v = SkyThumbnail.view(c);
            long t0 = System.nanoTime();
            int[] px = SkyThumbnail.render(c, 300, 130, 24f, v[0], v[1], 62f);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            int bright = 0;
            for (int p : px) if (((p >> 16) & 0xFF) + ((p >> 8) & 0xFF) + (p & 0xFF) > 420) bright++;
            System.out.printf("%s picture: %d ms, %d bright pixels%n", preset.id, ms, bright);
            assertTrue(bright > 30, preset + " shows its light: " + bright);
            assertTrue(ms < 4000, preset + " took " + ms + " ms");
        }
        int[] round = new int[20 * 20];
        java.util.Arrays.fill(round, 0xFFFFFFFF);
        SkyThumbnails.round(round, 20, 20, 6);
        assertEquals(0, round[0] >>> 24, "the corner is cut");
        assertEquals(255, round[10 * 20 + 10] >>> 24, "the middle stays");
    }

    /** Writes every sky's menu picture to build/sky-pictures (for looking at them; checks nothing more). */
    @Test
    void writeMenuPictures() throws Exception {
        java.nio.file.Path dir = java.nio.file.Path.of("build", "sky-pictures");
        java.nio.file.Files.createDirectories(dir);
        for (SkyPreset preset : SkyPreset.values()) {
            SkyConfig c = new SkyConfig();
            preset.applyTo(c);
            float[] v = SkyThumbnail.view(c);
            int w = 320, h = 140;
            int[] px = SkyThumbnail.render(c, w, h, 24f, v[0], v[1], 62f);
            var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            img.setRGB(0, 0, w, h, px, 0, w);
            javax.imageio.ImageIO.write(img, "png", dir.resolve(preset.id + ".png").toFile());
        }
    }
}
