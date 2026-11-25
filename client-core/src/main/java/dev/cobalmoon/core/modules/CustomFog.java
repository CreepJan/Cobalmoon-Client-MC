/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;

/**
 * Custom Fog: colour and distance of the open-air fog and of the fog under water, within limits.
 *
 * <p>Both versions build fog the same way: a {@code FogData} with start and end distances, then a fog colour from
 * {@code computeFogColor} (1.21.11 hooks it in {@code setupFog}, 26.3 in {@code updateBuffer}). This module scales the
 * distances by at most x2 (never removing fog, so it cannot see through it the way No Fog does) and blends the colour
 * towards yours by an amount you choose, so biome and depth differences stay visible unless you set it to 100%. Lava,
 * powder snow and the fog of Blindness and Darkness are never changed. Only the picture changes.
 */
public final class CustomFog extends Module {
    public static final double MIN_DISTANCE = 0.5, MAX_DISTANCE = 2.0;

    private static CustomFog instance;

    final BooleanSetting air = setting(new BooleanSetting("air", "cobalmoon.fog.air", true));
    final BooleanSetting airColor = setting(new BooleanSetting("air_color", "cobalmoon.fog.air_color", false));
    final ColorSetting airTint = setting(new ColorSetting("air_tint", "cobalmoon.fog.air_tint", 0xB35B86FF));
    final NumberSetting airDistance = setting(new NumberSetting("air_distance", "cobalmoon.fog.air_distance", 1, MIN_DISTANCE, MAX_DISTANCE, 0.05));
    final BooleanSetting water = setting(new BooleanSetting("water", "cobalmoon.fog.water", true));
    final ColorSetting waterTint = setting(new ColorSetting("water_tint", "cobalmoon.fog.water_tint", 0x803D6BFF));
    final NumberSetting waterDistance = setting(new NumberSetting("water_distance", "cobalmoon.fog.water_distance", 1, MIN_DISTANCE, MAX_DISTANCE, 0.05));

    public CustomFog() {
        super("custom_fog", "cobalmoon.module.custom_fog", "cobalmoon.module.custom_fog.desc", Category.VISUAL);
        instance = this;
        air.onChange(v -> refresh());
        airColor.onChange(v -> refresh());
        water.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        airColor.setHidden(!air.get());
        airTint.setHidden(!air.get() || !airColor.get());
        airDistance.setHidden(!air.get());
        waterTint.setHidden(!water.get());
        waterDistance.setHidden(!water.get());
    }

    public static CustomFog module() { return instance; }

    private static FogType fluid() {
        Minecraft mc = Minecraft.getInstance();
        return mc.gameRenderer == null ? FogType.NONE : dev.cobalmoon.core.compat.Platform.mainCamera().getFluidInCamera();
    }

    /** Status effects that make their own fog: left exactly as Minecraft draws them. */
    private static boolean effectFog() {
        var p = Minecraft.getInstance().player;
        return p != null && (p.hasEffect(MobEffects.BLINDNESS) || p.hasEffect(MobEffects.DARKNESS));
    }

    /**
     * Scales fog distances by {@code k} (kept within 0.5-2): the weather/biome fog and where the distance fog starts.
     * The distance fog never ends past where Minecraft ends it, so the edge of loaded chunks stays hidden. Tested.
     */
    static void scale(FogData fog, double k) {
        float f = (float) Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, k));
        fog.environmentalStart *= f;
        fog.environmentalEnd *= f;
        fog.renderDistanceStart = Math.min(fog.renderDistanceStart * f, Math.max(0, fog.renderDistanceEnd - 1));
    }

    /** Distances, just before the fog is sent to the shaders. */
    public static void applyFog(FogData fog) {
        CustomFog m = instance;
        if (m == null || !m.isEnabled() || effectFog()) return;
        FogType t = fluid();
        if (t == FogType.NONE && m.air.get()) scale(fog, m.airDistance.get());
        else if (t == FogType.WATER && m.water.get()) scale(fog, m.waterDistance.get());
    }

    /** Blends {@code rgb} towards the tint by the tint's alpha (0 = unchanged, 255 = only the tint). Tested. */
    static int blend(int rgb, int argbTint) {
        float a = ((argbTint >>> 24) & 0xFF) / 255f;
        int r = Math.round(((rgb >> 16) & 0xFF) * (1 - a) + ((argbTint >> 16) & 0xFF) * a);
        int g = Math.round(((rgb >> 8) & 0xFF) * (1 - a) + ((argbTint >> 8) & 0xFF) * a);
        int b = Math.round((rgb & 0xFF) * (1 - a) + (argbTint & 0xFF) * a);
        return (r << 16) | (g << 8) | b;
    }

    /** Fog colour, after Minecraft (and Atmosphere) computed it. */
    public static void applyColor(Vector4f out) {
        CustomFog m = instance;
        if (m == null || !m.isEnabled() || out == null || effectFog()) return;
        FogType t = fluid();
        int tint;
        if (t == FogType.NONE && m.air.get() && m.airColor.get()) tint = m.airTint.get();
        else if (t == FogType.WATER && m.water.get()) tint = m.waterTint.get();
        else return;
        int rgb = (Math.round(clamp(out.x) * 255) << 16) | (Math.round(clamp(out.y) * 255) << 8) | Math.round(clamp(out.z) * 255);
        int c = blend(rgb, tint);
        out.set((c >> 16 & 0xFF) / 255f, (c >> 8 & 0xFF) / 255f, (c & 0xFF) / 255f, out.w);
    }

    private static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }

    /** True while this module sets the open-air fog distance (Custom Skies then leaves it alone). */
    public static boolean ownsAirFog() {
        CustomFog m = instance;
        return m != null && m.isEnabled() && m.air.get();
    }

    /** Other fog changers that are on, for the panel's notes. */
    public static boolean noFogOn() {
        for (var mod : dev.cobalmoon.api.Cobalmoon.api().modules().all()) {
            if (mod.id().equals("no_fog") && mod.isEnabled()) return true;
        }
        return false;
    }

    public static boolean shaderModLoaded() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")
                || net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("oculus");
    }
}
