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
    // ---- sky ----
    public String preset = SkyPreset.VANILLA.id;
    /** Name of the saved preset this sky came from ("" for the built-in ones). */
    public String custom = "";
    public int skyColor = 0x78A7FF;
    public int horizonColor = 0xC0D8FF;
    public boolean stars = true, moon = true, clouds = true, aurora, nebula, corona, fog = true;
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
        m.put("brightness", brightness);
        m.put("contrast", contrast);
        m.put("saturation", saturation);
        m.put("temperature", temperature);
        return m;
    }

    public static SkyConfig fromJson(Map<?, ?> m) {
        SkyConfig c = new SkyConfig();
        if (m == null) return c;
        if (m.get("preset") instanceof String s && SkyPreset.byId(s) != null) c.preset = s;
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
