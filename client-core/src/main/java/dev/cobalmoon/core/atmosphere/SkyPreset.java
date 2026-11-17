/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import java.util.Locale;

/**
 * The built-in skies. All of them (look, colours, textures, animation) are Cobalmoon's own designs; the
 * textures are generated in code ({@link SkyTextures}).
 */
public enum SkyPreset {
    /** Featured moon with a cobalt halo, cobalt sky and a deep star field. */
    COBALMOON("cobalmoon", 0x1C3FA8, 0x5B86FF, true, true, true, false, true, false, 0.9f, 0.6f),
    /** Animated curtains of light over a night sky. */
    AURORA("aurora", 0x08122E, 0x0F4C5C, true, true, true, true, false, false, 1f, 0.3f),
    /** Cosmic clouds in blues and violets. */
    NEBULA("nebula", 0x120B2E, 0x3A2470, true, false, true, false, true, false, 1f, 0.42f),
    /** The sun hidden behind a dark disc with a glowing corona. */
    ECLIPSE("eclipse", 0x05060D, 0x5A2A12, true, false, false, false, false, true, 1f, 0.18f),
    /** Golden horizon under a violet sky. */
    ASTRAL_SUNSET("astral_sunset", 0x3A1E6E, 0xF2A65A, true, true, true, false, false, false, 0.8f, 0.55f),
    /** Minecraft's own sky, untouched. */
    VANILLA("vanilla", 0x78A7FF, 0xC0D8FF, true, true, true, false, false, false, 1f, 1f);

    public final String id;
    final int sky, horizon;
    final boolean stars, moon, clouds, aurora, nebula, corona;
    final float intensity;
    /** How bright the world is lit under this sky (0..1; Vanilla keeps the game's day and night). */
    final float skyLight;

    SkyPreset(String id, int sky, int horizon, boolean stars, boolean moon, boolean clouds, boolean aurora,
              boolean nebula, boolean corona, float intensity, float skyLight) {
        this.id = id;
        this.sky = sky;
        this.horizon = horizon;
        this.stars = stars;
        this.moon = moon;
        this.clouds = clouds;
        this.aurora = aurora;
        this.nebula = nebula;
        this.corona = corona;
        this.intensity = intensity;
        this.skyLight = skyLight;
    }

    public String nameKey() { return "cobalmoon.sky.preset." + id; }

    public String descKey() { return "cobalmoon.sky.preset." + id + ".desc"; }

    /** Cobalmoon draws its own large moon in this preset (the vanilla one is hidden). */
    public boolean featuredMoon() { return this == COBALMOON; }

    /** Every sky but Vanilla hides the vanilla sun (each sky has its own light instead). */
    public boolean hidesSun() { return this != VANILLA; }

    /** Keeps the sunrise/sunset glow at the horizon. */
    public boolean keepsSunrise() { return this == ASTRAL_SUNSET || this == VANILLA; }

    public static SkyPreset byId(String id) {
        if (id != null) {
            String s = id.toLowerCase(Locale.ROOT);
            for (SkyPreset p : values()) if (p.id.equals(s)) return p;
        }
        return null;
    }

    /** Sets {@code c}'s sky part to this preset's defaults (world colours untouched). */
    public void applyTo(SkyConfig c) {
        c.preset = id;
        c.skyColor = sky;
        c.horizonColor = horizon;
        c.stars = stars;
        c.moon = moon;
        c.clouds = clouds;
        c.aurora = aurora;
        c.nebula = nebula;
        c.corona = corona;
        c.fog = true;
        c.intensity = intensity;
        c.animationSpeed = 1f;
        c.depth = 0.6f;
        c.fogDensity = 1f;
        c.skyLight = skyLight;
    }
}
