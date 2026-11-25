/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * The built-in skies of Custom Skies. All of them (look, colours, textures, animation) are Cobalmoon's own designs;
 * the textures are generated in code ({@link SkyTextures}). Each preset lists the elements it is made of, so the panel
 * only offers the controls that change it. Ids of the first skies are kept, so saved profiles still load.
 */
public enum SkyPreset {
    /** Cobalmoon's own sky: a cobalt moon in eclipse with a halo and a tilted ring, stars and light-blue sparks. */
    COBALMOON("cobalmoon", 0x0B1A4A, 0x2E4FB8, 0x5B86FF, 0xA9C1FF, MoonStyle.ECLIPSED, -35, 34, 1.15f, 0.9f, 0.6f,
            Element.STARS, Element.MOON, Element.HALO, Element.PARTICLES, Element.NEBULA, Element.CLOUDS),
    /** Branched filaments of white-blue energy over a dark sky. */
    ELECTRIC_WEB("electric_web", 0x050B18, 0x0E3A44, 0x8FF3FF, 0x3D6BFF, MoonStyle.CLASSIC, 30, 40, 1f, 1f, 0.32f,
            Element.FILAMENTS, Element.STARS, Element.PARTICLES),
    /** Warm veins of amber and orange plasma. */
    AMBER_PLASMA("amber_plasma", 0x1A0A03, 0x5A2508, 0xFFB347, 0xFF5E1A, MoonStyle.CLASSIC, 30, 40, 1f, 1f, 0.38f,
            Element.FILAMENTS, Element.PARTICLES, Element.STARS),
    /** Soft curtains of light over a night sky. */
    AURORA("aurora", 0x08122E, 0x0F4C5C, 0x4DFFB8, 0x9B73FF, MoonStyle.CLASSIC, 30, 40, 1f, 1f, 0.3f,
            Element.AURORA, Element.STARS, Element.MOON, Element.CLOUDS),
    /** Cosmic clouds and star dust, drifting slowly. */
    NEBULA("nebula", 0x120B2E, 0x3A2470, 0x4A6BFF, 0xA35CFF, MoonStyle.CLASSIC, 30, 40, 1f, 1f, 0.42f,
            Element.NEBULA, Element.STARS, Element.PARTICLES, Element.CLOUDS),
    /** A deep night with twinkling stars and an occasional meteor. */
    STARFALL("starfall", 0x040815, 0x14223F, 0xFFFFFF, 0x9DB6FF, MoonStyle.CRESCENT, 140, 30, 0.8f, 1f, 0.26f,
            Element.STARS, Element.METEORS, Element.MOON, Element.CLOUDS),
    /** Near black, with one bright moon and quiet dust. */
    VOID_MOON("void_moon", 0x020308, 0x0B0F1E, 0xDDE6FF, 0x5B6B9A, MoonStyle.VOID, -20, 42, 1.6f, 1f, 0.2f,
            Element.MOON, Element.HALO, Element.STARS, Element.NEBULA),
    /** Minecraft's own sky with a warmer horizon haze, a glow around the sun and moon and brighter stars at night. */
    VANILLA_ENHANCED("vanilla_enhanced", 0x78A7FF, 0xC0D8FF, 0xFFE7B0, 0xA9C1FF, MoonStyle.CLASSIC, 0, 0, 1f, 0.8f, 1f,
            Element.HAZE, Element.HALO, Element.STARS, Element.MOON, Element.CLOUDS),
    /** The sun hidden behind a dark disc with a glowing corona. */
    ECLIPSE("eclipse", 0x05060D, 0x5A2A12, 0xFFB870, 0xFF7A3D, MoonStyle.CLASSIC, 15, 36, 1f, 1f, 0.18f,
            Element.CORONA, Element.STARS),
    /** Golden horizon under a violet sky. */
    ASTRAL_SUNSET("astral_sunset", 0x3A1E6E, 0xF2A65A, 0xFFC066, 0x9B73FF, MoonStyle.CLASSIC, 30, 40, 1f, 0.8f, 0.55f,
            Element.STARS, Element.MOON, Element.CLOUDS),
    /** Minecraft's own sky, untouched. */
    VANILLA("vanilla", 0x78A7FF, 0xC0D8FF, 0xFFFFFF, 0xFFFFFF, MoonStyle.CLASSIC, 0, 0, 1f, 1f, 1f,
            Element.STARS, Element.MOON, Element.CLOUDS);

    /** The parts a sky can be made of; each one can be switched off on its own. */
    public enum Element {
        STARS, MOON, CLOUDS, AURORA, NEBULA, CORONA, PARTICLES, HALO, FILAMENTS, METEORS, HAZE;

        public String key() { return "cobalmoon.sky.layer." + name().toLowerCase(Locale.ROOT); }
    }

    /** The look of Custom Skies' own moon. */
    public enum MoonStyle {
        /** The cobalt moon of Cobalmoon. */
        COBALT,
        /** A pale, cratered full moon. */
        CLASSIC,
        /** A thin crescent. */
        CRESCENT,
        /** In eclipse: a dark disc with a bright rim. */
        ECLIPSED,
        /** Very bright and white, for dark skies. */
        VOID;

        public String key() { return "cobalmoon.sky.moon_style." + name().toLowerCase(Locale.ROOT); }

        static MoonStyle byName(Object o, MoonStyle def) {
            if (o instanceof String s) for (MoonStyle m : values()) if (m.name().equalsIgnoreCase(s)) return m;
            return def;
        }
    }

    public final String id;
    final int sky, horizon, primary, secondary;
    final MoonStyle moonStyle;
    final float moonAzimuth, moonElevation, moonSize;
    final float intensity;
    /** How bright the world is lit under this sky (0..1; the vanilla skies keep the game's day and night). */
    final float skyLight;
    private final Set<Element> elements;

    SkyPreset(String id, int sky, int horizon, int primary, int secondary, MoonStyle moonStyle, float moonAzimuth,
              float moonElevation, float moonSize, float intensity, float skyLight, Element... elements) {
        this.id = id;
        this.sky = sky;
        this.horizon = horizon;
        this.primary = primary;
        this.secondary = secondary;
        this.moonStyle = moonStyle;
        this.moonAzimuth = moonAzimuth;
        this.moonElevation = moonElevation;
        this.moonSize = moonSize;
        this.intensity = intensity;
        this.skyLight = skyLight;
        this.elements = elements.length == 0 ? EnumSet.noneOf(Element.class) : EnumSet.of(elements[0], elements);
    }

    public String nameKey() { return "cobalmoon.sky.preset." + id; }

    public String descKey() { return "cobalmoon.sky.preset." + id + ".desc"; }

    /** Whether this sky is made with that element (only then its switch and its controls are shown). */
    public boolean uses(Element e) { return elements.contains(e); }

    /** Cobalmoon draws its own moon in this preset (the vanilla one is hidden). */
    public boolean featuredMoon() { return uses(Element.MOON) && !keepsVanillaSky() && this != AURORA && this != ASTRAL_SUNSET; }

    /** The sky keeps Minecraft's own colours, sun, moon and day/night light (Vanilla and Vanilla Enhanced). */
    public boolean keepsVanillaSky() { return this == VANILLA || this == VANILLA_ENHANCED; }

    /** Every sky but the vanilla ones hides the vanilla sun (each sky has its own light instead). */
    public boolean hidesSun() { return !keepsVanillaSky(); }

    /** Keeps the sunrise/sunset glow at the horizon. */
    public boolean keepsSunrise() { return this == ASTRAL_SUNSET || keepsVanillaSky(); }

    /** Whether the primary and secondary colours change this sky. */
    public boolean usesEffectColors() { return this != VANILLA && this != ECLIPSE && this != ASTRAL_SUNSET; }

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
        c.primary = primary;
        c.secondary = secondary;
        c.gradient = true;
        c.stars = uses(Element.STARS);
        c.moon = uses(Element.MOON);
        c.clouds = uses(Element.CLOUDS);
        c.aurora = uses(Element.AURORA);
        c.nebula = uses(Element.NEBULA);
        c.corona = uses(Element.CORONA);
        c.particles = uses(Element.PARTICLES);
        c.halo = uses(Element.HALO);
        c.filaments = uses(Element.FILAMENTS);
        c.meteors = uses(Element.METEORS);
        c.haze = uses(Element.HAZE);
        c.fog = true;
        c.intensity = intensity;
        c.glow = 1f;
        c.opacity = 1f;
        c.animationSpeed = 1f;
        c.rotation = 1f;
        c.depth = 0.6f;
        c.particleDensity = 1f;
        c.starCount = this == STARFALL ? 1.4f : 1f;
        c.starSize = 1f;
        c.starBrightness = 1f;
        c.moonStyle = moonStyle;
        c.moonSize = moonSize;
        c.moonAzimuth = moonAzimuth;
        c.moonElevation = moonElevation;
        c.moonColor = this == COBALMOON ? 0x7396FF : moonStyle == MoonStyle.VOID ? 0xE8EEFF : 0xDCE2F0;
        c.haloSize = 1f;
        c.filamentDensity = 1f;
        c.filamentBrightness = 1f;
        c.fogDensity = 1f;
        c.skyLight = skyLight;
        c.when = SkyConfig.When.ALWAYS;
        c.fromHour = 19;
        c.toHour = 6;
    }
}
