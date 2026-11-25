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

    @Override protected void onDisable() {
        ColorGrade.markDirty();
        SkyTextures.release(); // nothing of the custom sky stays in memory while it is off
    }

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

    /**
     * Active settings with a sky of its own colours (not Vanilla or Vanilla Enhanced), in the Overworld, while no
     * shader pack draws the sky.
     */
    private static SkyConfig overworldSky() {
        SkyConfig c = active();
        return c != null && !c.base().keepsVanillaSky() && AtmosphereState.current() == AtmosphereState.Dim.OVERWORLD
                && !pausedByShaders() ? c : null;
    }

    // ---- when the custom sky shows ----------------------------------------------------------------------------

    private static volatile float sunAngle = Float.NaN;

    /** The sky renderer reports the sun's angle each frame (radians, 0 at noon): the clock the sky really shows. */
    public static void observeSun(float radians) { sunAngle = radians; }

    public static float sunAngle() { return sunAngle; }

    /** 1 by day, 0 at night, smooth at dusk and dawn (1 before the first frame). */
    public static float daylight() {
        float a = sunAngle;
        return Float.isNaN(a) ? 1f : daylightAt(a);
    }

    /** Daylight for a sun angle: the sun's height, faded over the last part above and below the horizon. Tested. */
    static float daylightAt(float sunAngle) {
        float height = (float) Math.cos(sunAngle);
        float x = Math.max(0f, Math.min(1f, (height + 0.2f) / 0.45f));
        return x * x * (3 - 2 * x);
    }

    /** The hour of the world clock the sky shows (0..24), from the sun's angle. Tested. */
    static float hourAt(float sunAngle) {
        double turns = sunAngle / (2 * Math.PI);
        return (float) (((12 + (turns - Math.floor(turns)) * 24) % 24 + 24) % 24);
    }

    /**
     * How much the custom sky shows, 0..1: always 1, or by night, or inside a window of hours (which may wrap past
     * midnight), each with a soft half-hour fade inside the window so it never switches at once. Tested.
     */
    static float shownAt(SkyConfig.When when, float sunAngle, float from, float to) {
        if (when == SkyConfig.When.ALWAYS || Float.isNaN(sunAngle)) return 1f;
        if (when == SkyConfig.When.NIGHT) return 1f - daylightAt(sunAngle);
        float h = hourAt(sunAngle), fade = 0.5f;
        float len = ((to - from) % 24 + 24) % 24;
        if (len < 0.01f) return 1f; // the same hour twice: the whole day
        float into = ((h - from) % 24 + 24) % 24;
        if (into > len) return 0f;
        // fades in over the first half hour of the window and out over its last half hour
        float x = Math.min(1f, Math.min(into / fade, (len - into) / fade));
        return x * x * (3 - 2 * x);
    }

    /** How much the custom sky shows now (1 when it has no time rule). */
    public static float shown() {
        SkyConfig c = active();
        if (c == null) return 0f;
        return shownAt(c.when, sunAngle, c.fromHour, c.toHour);
    }

    /**
     * A shader pack draws the sky itself, so the custom sky pauses (no layers and no colour changes) and the panel
     * says so; the fog and the world colours still apply.
     */
    public static boolean pausedByShaders() {
        return dev.cobalmoon.core.glint.GlintRender.shaderPackInUse();
    }

    /** Custom Fog is on for open air: it owns the fog distance, so the sky's fog switch and thickness wait. */
    public static boolean fogOwnedByCustomFog() {
        return dev.cobalmoon.core.modules.CustomFog.ownsAirFog();
    }

    public static AtmosphereState.Quality quality() {
        Atmosphere a = instance;
        return a == null ? AtmosphereState.Quality.BALANCED : a.state.quality;
    }

    // ---- answers for the mixins -------------------------------------------------------------

    /** Sky colour (RGB). */
    public static int skyColor(int rgb) {
        SkyConfig c = overworldSky();
        return c == null ? rgb : mix(rgb, c.skyColor & 0xFFFFFF, shown());
    }

    /** Fog / horizon colour (RGB), in open air. */
    public static int fogColor(int rgb) {
        SkyConfig c = active();
        if (c == null || c.base().keepsVanillaSky() || AtmosphereState.current() == AtmosphereState.Dim.NETHER || pausedByShaders()) return rgb;
        return mix(rgb, c.horizonColor & 0xFFFFFF, shown());
    }

    /** Brightness of vanilla's stars (0..1). */
    public static float starBrightness(float v) {
        SkyConfig c = active();
        if (c == null || AtmosphereState.current() != AtmosphereState.Dim.OVERWORLD) return v;
        if (!c.stars) return 0f;
        if (c.isVanilla()) return v;
        if (c.base().keepsVanillaSky()) return Math.min(1f, v * c.starBrightness * (1f + 0.4f * c.intensity));
        return Math.max(v, Math.min(1f, 0.75f * c.intensity * c.starBrightness * shown()));
    }

    /** Cloud colour (ARGB): transparent when clouds are off, tinted towards the horizon in custom skies. */
    public static int cloudColor(int argb) {
        SkyConfig c = active();
        if (c == null) return argb;
        if (!c.clouds) return argb & 0x00FFFFFF;
        if (c.base().keepsVanillaSky() || AtmosphereState.current() != AtmosphereState.Dim.OVERWORLD || pausedByShaders()) return argb;
        return (argb & 0xFF000000) | mix(argb & 0xFFFFFF, c.horizonColor, 0.35f * shown());
    }

    /** Sunrise/sunset glow (ARGB): kept only by the skies that want it. */
    public static int sunriseColor(int argb) {
        SkyConfig c = overworldSky();
        if (c == null || c.base().keepsSunrise()) return argb;
        int a = Math.round(((argb >>> 24) & 0xFF) * (1f - shown()));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    /** Any custom sky hides the vanilla sun. */
    public static boolean hideSun() {
        SkyConfig c = overworldSky();
        return c != null && c.base().hidesSun() && shown() > 0.5f;
    }

    /** How brightly the sky lights the world (0..1): each custom sky has its own level. */
    public static float skyLightFactor(float v) {
        SkyConfig c = overworldSky();
        return c == null ? v : v + (c.skyLight - v) * shown();
    }

    public static boolean hideVanillaMoon() {
        SkyConfig c = active();
        if (c == null || AtmosphereState.current() != AtmosphereState.Dim.OVERWORLD) return false;
        if (!c.moon) return true;
        return c.base().featuredMoon() && !pausedByShaders() && shown() > 0.5f;
    }

    /** Fog thickness and the fog switch, applied to the fog right before it is uploaded. */
    public static void applyFog(FogData fog) {
        SkyConfig c = active();
        // with Custom Fog on for open air, the distance is its job: applying both would scale the fog twice
        if (c == null || (fogOwnedByCustomFog() && AtmosphereState.current() != AtmosphereState.Dim.NETHER)) return;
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
