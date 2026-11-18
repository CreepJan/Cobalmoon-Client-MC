/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * "World colours" (Atmosphere) and the Saturation module: brightness, contrast, saturation and warm/cool tone, applied by one full-screen post pass
 * ({@code assets/cobalmoon/post_effect/color_grade.json}) only while some value differs from neutral.
 *
 * <p>The values reach the shader through a 1x1 texture registered under the name the post effect asks for
 * ({@code cobalmoon:textures/effect/grade_params.png}), so changing a slider only rewrites four bytes; the
 * effect never needs reloading. A neutral PNG with the same name ships as a fallback.
 */
public final class ColorGrade {
    /** Post effect id (both versions read {@code assets/cobalmoon/post_effect/color_grade.json}). */
    public static final Identifier EFFECT = Identifier.fromNamespaceAndPath("cobalmoon", "color_grade");
    private static final Identifier PARAMS = Identifier.fromNamespaceAndPath("cobalmoon", "textures/effect/grade_params.png");

    private static DynamicTexture params;
    private static volatile boolean dirty = true;
    private static boolean active;
    private static int lastPixel = -1;

    private ColorGrade() {}

    public static void markDirty() { dirty = true; }

    /** Registers the parameter texture; call once at client start, before any world is drawn. */
    public static void init() {
        if (params != null) return;
        NativeImage img = new NativeImage(1, 1, false);
        img.setPixel(0, 0, encode(0f, 1f, 1f, 0f));
        params = new DynamicTexture(() -> "Cobalmoon colour grade", img);
        Minecraft.getInstance().getTextureManager().register(PARAMS, params);
    }

    /** Whether the post pass should run this frame; also refreshes the parameter texture. Render thread. */
    public static boolean update() {
        SkyConfig c = Atmosphere.active();
        boolean atmo = c != null && c.gradeActive();
        float extra = dev.cobalmoon.core.modules.Saturation.factor();
        boolean want = atmo || Math.abs(extra - 1f) > 0.005f;
        if (want && params != null) {
            int px = encode(atmo ? c.brightness : 0f, atmo ? c.contrast : 1f, combinedSaturation(atmo ? c.saturation : 1f, extra),
                    atmo ? c.temperature : 0f);
            if (px != lastPixel || dirty) {
                params.getPixels().setPixel(0, 0, px);
                params.upload();
                lastPixel = px;
            }
        }
        dirty = false;
        active = want;
        return want;
    }

    public static boolean active() { return active; }

    /**
     * Atmosphere's saturation and the Saturation module's, combined: they multiply (so 50 % and 50 % is 25 %,
     * and either at 100 % leaves the other as it is), within the pass's 0..200 % range.
     */
    public static float combinedSaturation(float atmosphere, float module) {
        return Math.max(0f, Math.min(2f, atmosphere * module));
    }

    /**
     * Packs the four values into one ARGB pixel, 0..1 per channel (the shader unpacks them the same way):
     * R brightness (-0.5..0.5), G contrast (0.6..1.4), B saturation (0..2), A temperature (-1..1).
     */
    static int encode(float brightness, float contrast, float saturation, float temperature) {
        int r = byteOf((brightness + 0.5f));
        int g = byteOf((contrast - 0.6f) / 0.8f);
        int b = byteOf(saturation / 2f);
        int a = byteOf((temperature + 1f) / 2f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int byteOf(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }
}
