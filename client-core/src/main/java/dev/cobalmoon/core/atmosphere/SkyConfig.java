/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The atmosphere of one dimension: the chosen sky (preset plus your tweaks) and the world colour grade.
 * Plain mutable fields; {@link AtmosphereState} saves them as JSON.
 */
public final class SkyConfig {
    /** When the custom sky shows: always, at night only (fading in at dusk), or between two hours of the world clock. */
    public enum When { ALWAYS, NIGHT, HOURS }

    // ---- sky ----
    public String preset = SkyPreset.VANILLA.id;
    /** Name of the saved preset this sky came from ("" for the built-in ones). */
    public String custom = "";
    public int skyColor = 0x78A7FF;
    public int horizonColor = 0xC0D8FF;
    public boolean stars = true, moon = true, clouds = true, aurora, nebula, corona, fog = true;
    /** The newer elements: drifting sparks, halo around the moon, energy filaments, meteors, the vanilla-sky haze. */
    public boolean particles, halo, filaments, meteors, haze;
    /** The effect colours (filaments, aurora, sparks, halo…); the second one is used for gradients. */
    public int primary = 0xFFFFFF, secondary = 0xFFFFFF;
    public boolean gradient = true;
    /** 0..2: how bright the effects are (towards white in their cores). */
    public float glow = 1f;
    /** 0.1..1: how opaque the custom layers are. */
    public float opacity = 1f;
    /** 0..3: how fast the layers turn and drift. */
    public float rotation = 1f;
    /** 0..2: sparks and dust. */
    public float particleDensity = 1f;
    /** 0..2 how many stars, 0.5..2 how big, 0..2 how bright. */
    public float starCount = 1f, starSize = 1f, starBrightness = 1f;
    public SkyPreset.MoonStyle moonStyle = SkyPreset.MoonStyle.CLASSIC;
    /** 0.5..2.5 times the preset's size; azimuth -180..180 and elevation 8..85 degrees; its tint. */
    public float moonSize = 1f, moonAzimuth = 30f, moonElevation = 40f;
    public int moonColor = 0xDCE2F0;
    /** 0.5..2: size of the halo around the moon or the sun. */
    public float haloSize = 1f;
    /** Electric Web and Amber Plasma: 0.4..2 how many filaments, 0..2 how bright. */
    public float filamentDensity = 1f, filamentBrightness = 1f;
    public When when = When.ALWAYS;
    /** HOURS: shown from this hour to that one (0..24, may wrap past midnight). */
    public float fromHour = 19f, toHour = 6f;
    /** 0..1.5: strength of the preset's own layers (aurora, nebula, stars, corona). */
    public float intensity = 1f;
    /** 0..3: speed of the animated layers. */
    public float animationSpeed = 1f;
    /** 0..1: how much the layers shift against each other as you move (the 3D feel). */
    public float depth = 0.6f;
    /** 0.05..1: how bright the world is lit under this sky (1 = full daylight). */
    public float skyLight = 1f;
    /** 0.25..2.5: fog thickness (1 = vanilla). */
    public float fogDensity = 1f;

    // ---- world colours (independent of the sky) ----
    /** -0.5..0.5 exposure in stops. */
    public float brightness;
    /** 0.6..1.4 */
    public float contrast = 1f;
    /** 0..2 */
    public float saturation = 1f;
    /** -1 (cool) .. 1 (warm) */
    public float temperature;

    public boolean isVanilla() { return SkyPreset.VANILLA.id.equals(preset); }

    /** The built-in preset this sky is based on. */
    public SkyPreset base() {
        SkyPreset p = SkyPreset.byId(preset);
        return p != null ? p : SkyPreset.VANILLA;
    }

    public boolean gradeActive() {
        return Math.abs(brightness) > 0.005f || Math.abs(contrast - 1f) > 0.005f
                || Math.abs(saturation - 1f) > 0.005f || Math.abs(temperature) > 0.005f;
    }

    public void resetGrade() {
        brightness = 0f;
        contrast = 1f;
        saturation = 1f;
        temperature = 0f;
    }

    /** Copies the sky part (not the world colours) from {@code o}. */
    public void copySky(SkyConfig o) {
        particles = o.particles;
        halo = o.halo;
        filaments = o.filaments;
        meteors = o.meteors;
        haze = o.haze;
        primary = o.primary;
        secondary = o.secondary;
        gradient = o.gradient;
        glow = o.glow;
        opacity = o.opacity;
        rotation = o.rotation;
        particleDensity = o.particleDensity;
        starCount = o.starCount;
        starSize = o.starSize;
        starBrightness = o.starBrightness;
        moonStyle = o.moonStyle;
        moonSize = o.moonSize;
        moonAzimuth = o.moonAzimuth;
        moonElevation = o.moonElevation;
        moonColor = o.moonColor;
        haloSize = o.haloSize;
        filamentDensity = o.filamentDensity;
        filamentBrightness = o.filamentBrightness;
        when = o.when;
        fromHour = o.fromHour;
        toHour = o.toHour;
        preset = o.preset;
        custom = o.custom;
        skyColor = o.skyColor;
        horizonColor = o.horizonColor;
        stars = o.stars;
        moon = o.moon;
        clouds = o.clouds;
        aurora = o.aurora;
        nebula = o.nebula;
        corona = o.corona;
        fog = o.fog;
        intensity = o.intensity;
        animationSpeed = o.animationSpeed;
        depth = o.depth;
        fogDensity = o.fogDensity;
        skyLight = o.skyLight;
    }

    public SkyConfig copy() {
        SkyConfig c = new SkyConfig();
        c.copySky(this);
        c.brightness = brightness;
        c.contrast = contrast;
        c.saturation = saturation;
        c.temperature = temperature;
        return c;
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("preset", preset);
        m.put("custom", custom);
        m.put("sky", String.format("#%06X", skyColor & 0xFFFFFF));
        m.put("horizon", String.format("#%06X", horizonColor & 0xFFFFFF));
        m.put("stars", stars);
        m.put("moon", moon);
        m.put("clouds", clouds);
        m.put("aurora", aurora);
        m.put("nebula", nebula);
        m.put("corona", corona);
        m.put("fog", fog);
        m.put("intensity", intensity);
        m.put("speed", animationSpeed);
        m.put("depth", depth);
        m.put("fogDensity", fogDensity);
        m.put("skyLight", skyLight);
        m.put("particles", particles);
        m.put("halo", halo);
        m.put("filaments", filaments);
        m.put("meteors", meteors);
        m.put("haze", haze);
        m.put("primary", String.format("#%06X", primary & 0xFFFFFF));
        m.put("secondary", String.format("#%06X", secondary & 0xFFFFFF));
        m.put("gradient", gradient);
        m.put("glow", glow);
        m.put("opacity", opacity);
        m.put("rotation", rotation);
        m.put("particleDensity", particleDensity);
        m.put("starCount", starCount);
        m.put("starSize", starSize);
        m.put("starBrightness", starBrightness);
        m.put("moonStyle", moonStyle.name());
        m.put("moonSize", moonSize);
        m.put("moonAzimuth", moonAzimuth);
        m.put("moonElevation", moonElevation);
        m.put("moonColor", String.format("#%06X", moonColor & 0xFFFFFF));
        m.put("haloSize", haloSize);
        m.put("filamentDensity", filamentDensity);
        m.put("filamentBrightness", filamentBrightness);
        m.put("when", when.name());
        m.put("fromHour", fromHour);
        m.put("toHour", toHour);
        m.put("brightness", brightness);
        m.put("contrast", contrast);
        m.put("saturation", saturation);
        m.put("temperature", temperature);
        return m;
    }

    public static SkyConfig fromJson(Map<?, ?> m) {
        SkyConfig c = new SkyConfig();
        if (m == null) return c;
        // a sky saved before an option existed gets that option from its preset, not a generic default
        if (m.get("preset") instanceof String s && SkyPreset.byId(s) != null) SkyPreset.byId(s).applyTo(c);
        if (m.get("custom") instanceof String s) c.custom = s;
        c.skyColor = color(m.get("sky"), c.skyColor);
        c.horizonColor = color(m.get("horizon"), c.horizonColor);
        c.stars = bool(m.get("stars"), c.stars);
        c.moon = bool(m.get("moon"), c.moon);
        c.clouds = bool(m.get("clouds"), c.clouds);
        c.aurora = bool(m.get("aurora"), c.aurora);
        c.nebula = bool(m.get("nebula"), c.nebula);
        c.corona = bool(m.get("corona"), c.corona);
        c.fog = bool(m.get("fog"), c.fog);
        c.intensity = num(m.get("intensity"), c.intensity, 0f, 1.5f);
        c.animationSpeed = num(m.get("speed"), c.animationSpeed, 0f, 3f);
        c.depth = num(m.get("depth"), c.depth, 0f, 1f);
        c.fogDensity = num(m.get("fogDensity"), c.fogDensity, 0.25f, 2.5f);
        c.skyLight = num(m.get("skyLight"), c.skyLight, 0.05f, 1f);
        c.particles = bool(m.get("particles"), c.particles);
        c.halo = bool(m.get("halo"), c.halo);
        c.filaments = bool(m.get("filaments"), c.filaments);
        c.meteors = bool(m.get("meteors"), c.meteors);
        c.haze = bool(m.get("haze"), c.haze);
        c.primary = color(m.get("primary"), c.primary);
        c.secondary = color(m.get("secondary"), c.secondary);
        c.gradient = bool(m.get("gradient"), c.gradient);
        c.glow = num(m.get("glow"), c.glow, 0f, 2f);
        c.opacity = num(m.get("opacity"), c.opacity, 0.1f, 1f);
        c.rotation = num(m.get("rotation"), c.rotation, 0f, 3f);
        c.particleDensity = num(m.get("particleDensity"), c.particleDensity, 0f, 2f);
        c.starCount = num(m.get("starCount"), c.starCount, 0f, 2f);
        c.starSize = num(m.get("starSize"), c.starSize, 0.5f, 2f);
        c.starBrightness = num(m.get("starBrightness"), c.starBrightness, 0f, 2f);
        c.moonStyle = SkyPreset.MoonStyle.byName(m.get("moonStyle"), c.moonStyle);
        c.moonSize = num(m.get("moonSize"), c.moonSize, 0.5f, 2.5f);
        c.moonAzimuth = num(m.get("moonAzimuth"), c.moonAzimuth, -180f, 180f);
        c.moonElevation = num(m.get("moonElevation"), c.moonElevation, 8f, 85f);
        c.moonColor = color(m.get("moonColor"), c.moonColor);
        c.haloSize = num(m.get("haloSize"), c.haloSize, 0.5f, 2f);
        c.filamentDensity = num(m.get("filamentDensity"), c.filamentDensity, 0.4f, 2f);
        c.filamentBrightness = num(m.get("filamentBrightness"), c.filamentBrightness, 0f, 2f);
        if (m.get("when") instanceof String w) for (When v : When.values()) if (v.name().equals(w)) c.when = v;
        c.fromHour = num(m.get("fromHour"), c.fromHour, 0f, 24f);
        c.toHour = num(m.get("toHour"), c.toHour, 0f, 24f);
        c.brightness = num(m.get("brightness"), c.brightness, -0.5f, 0.5f);
        c.contrast = num(m.get("contrast"), c.contrast, 0.6f, 1.4f);
        c.saturation = num(m.get("saturation"), c.saturation, 0f, 2f);
        c.temperature = num(m.get("temperature"), c.temperature, -1f, 1f);
        return c;
    }

    private static int color(Object o, int def) {
        if (!(o instanceof String s)) return def;
        try {
            return Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean bool(Object o, boolean def) {
        return o instanceof Boolean b ? b : def;
    }

    private static float num(Object o, float def, float min, float max) {
        return o instanceof Number n ? Math.max(min, Math.min(max, n.floatValue())) : def;
    }
}
