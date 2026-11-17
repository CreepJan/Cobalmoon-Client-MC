/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.StringSetting;
import net.minecraft.client.renderer.fog.FogData;

/**
 * The Atmosphere section's sky and world colours. Owns the {@link AtmosphereState} (saved as one hidden
 * JSON setting) and answers the questions the version mixins ask while the world is drawn: which sky and
 * horizon colour, whether stars, clouds, the sun and the moon show, how thick the fog is.
 *
 * <p>Everything here is cheap: when the module is off or the dimension uses the Vanilla sky, every answer
 * is "unchanged" after one field read, and no layer, texture or post pass runs.
 */
public final class Atmosphere extends Module {
    private static volatile Atmosphere instance;

    private final StringSetting data = setting(new StringSetting("state", "cobalmoon.module.sky", "", 200_000));
    private AtmosphereState state = new AtmosphereState();
    private boolean saving;

    public Atmosphere() {
        super("sky", "cobalmoon.module.sky", "cobalmoon.module.sky.desc", Category.ATMOSPHERE);
        data.setHidden(true);
        data.onChange(json -> {
            if (!saving) {
                state = AtmosphereState.fromJson(json);
                ColorGrade.markDirty();
            }
        });
        instance = this;
    }

    @Override public boolean enabledByDefault() { return true; }

    @Override protected void onEnable() { ColorGrade.markDirty(); }

    @Override protected void onDisable() { ColorGrade.markDirty(); }

    public static Atmosphere get() { return instance; }

    public AtmosphereState state() { return state; }

    /** Stores the state after a change from the menu (applies at once; saved to disk with the config). */
    public void save() {
        saving = true;
        try {
            data.set(state.toJson());
        } finally {
            saving = false;
        }
        ColorGrade.markDirty();
    }

    /** Settings of the dimension you are in, or null when the module is off. */
    public static SkyConfig active() {
        Atmosphere a = instance;
        if (a == null || !a.isEnabled()) return null;
        return a.state.of(AtmosphereState.current());
    }

    /** Active settings with a non-vanilla sky, in a dimension that has a sky (Overworld). */
    private static SkyConfig overworldSky() {
        SkyConfig c = active();
        return c != null && !c.isVanilla() && AtmosphereState.current() == AtmosphereState.Dim.OVERWORLD ? c : null;
    }

    public static AtmosphereState.Quality quality() {
        Atmosphere a = instance;
        return a == null ? AtmosphereState.Quality.BALANCED : a.state.quality;
    }

    // ---- answers for the mixins -------------------------------------------------------------

    /** Sky colour (RGB). */
    public static int skyColor(int rgb) {
        SkyConfig c = overworldSky();
        return c == null ? rgb : c.skyColor & 0xFFFFFF;
    }

    /** Fog / horizon colour (RGB), in open air. */
    public static int fogColor(int rgb) {
        SkyConfig c = active();
        if (c == null || c.isVanilla() || AtmosphereState.current() == AtmosphereState.Dim.NETHER) return rgb;
        return c.horizonColor & 0xFFFFFF;
    }

    /** Brightness of vanilla's stars (0..1). */
    public static float starBrightness(float v) {
        SkyConfig c = active();
        if (c == null || AtmosphereState.current() != AtmosphereState.Dim.OVERWORLD) return v;
        if (!c.stars) return 0f;
        return c.isVanilla() ? v : Math.max(v, Math.min(1f, 0.75f * c.intensity));
    }

    /** Cloud colour (ARGB): transparent when clouds are off, tinted towards the horizon in custom skies. */
    public static int cloudColor(int argb) {
        SkyConfig c = active();
        if (c == null) return argb;
        if (!c.clouds) return argb & 0x00FFFFFF;
        if (c.isVanilla() || AtmosphereState.current() != AtmosphereState.Dim.OVERWORLD) return argb;
        return (argb & 0xFF000000) | mix(argb & 0xFFFFFF, c.horizonColor, 0.35f);
    }

    /** Sunrise/sunset glow (ARGB): kept only by the skies that want it. */
    public static int sunriseColor(int argb) {
        SkyConfig c = overworldSky();
        return c == null || c.base().keepsSunrise() ? argb : argb & 0x00FFFFFF;
    }

    /** Any custom sky hides the vanilla sun. */
    public static boolean hideSun() {
        SkyConfig c = overworldSky();
        return c != null && c.base().hidesSun();
    }

    /** How brightly the sky lights the world (0..1): each custom sky has its own level. */
    public static float skyLightFactor(float v) {
        SkyConfig c = overworldSky();
        return c == null ? v : c.skyLight;
    }

    public static boolean hideVanillaMoon() {
        SkyConfig c = active();
        if (c == null || AtmosphereState.current() != AtmosphereState.Dim.OVERWORLD) return false;
        return !c.moon || (!c.isVanilla() && c.base().featuredMoon());
    }

    /** Fog thickness and the fog switch, applied to the fog right before it is uploaded. */
    public static void applyFog(FogData fog) {
        SkyConfig c = active();
        if (c == null) return;
        if (!c.fog) {
            fog.renderDistanceStart = 100_000f;
            fog.renderDistanceEnd = 100_001f;
            return;
        }
        float d = c.fogDensity;
        if (Math.abs(d - 1f) < 0.01f) return;
        fog.renderDistanceStart /= d;
        fog.renderDistanceEnd = Math.max(fog.renderDistanceStart + 1f, fog.renderDistanceEnd / d);
        fog.environmentalStart /= d;
        fog.environmentalEnd = Math.max(fog.environmentalStart + 1f, fog.environmentalEnd / d);
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t));
        int g = Math.round(((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t));
        int bl = Math.round((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * t));
        return (r << 16) | (g << 8) | bl;
    }
}
