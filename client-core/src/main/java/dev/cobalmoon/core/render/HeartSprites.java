/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Minecraft's own heart sprites ({@code textures/gui/sprites/hud/heart/*.png}, the ones above the hotbar), read from
 * the resource packs in use and handed to the GUI as small textures. The same files exist in 1.21.11 and 26.3.
 *
 * <p>Normal hearts can take a colour: each pixel keeps its shading (how dark it is) and its highlight (how close to
 * white it is), only the red becomes the chosen colour, so the outline, the shine and the half heart look exactly like
 * vanilla's. Other hearts (absorption, frozen, poisoned, withered) and the dark container are always drawn as they are.
 */
public final class HeartSprites {
    public enum Kind {
        CONTAINER, FULL, HALF, ABSORBING_FULL, ABSORBING_HALF, FROZEN_FULL, FROZEN_HALF,
        POISONED_FULL, POISONED_HALF, WITHERED_FULL, WITHERED_HALF;

        final String file = name().toLowerCase(Locale.ROOT);

        boolean tintable() { return this == FULL || this == HALF; }
    }

    private record Source(int w, int h, int[] argb) {}

    private static final Map<Kind, Source> SOURCES = new EnumMap<>(Kind.class);
    private static final Map<Kind, Integer> TINT = new EnumMap<>(Kind.class);

    private HeartSprites() {}

    /** Forgets the loaded sprites (e.g. after resource packs changed); they are read again on next use. */
    public static void reload() {
        SOURCES.clear();
        TINT.clear();
    }

    /**
     * The texture path (in Cobalmoon's namespace) for a heart, tinted with {@code tint} (0 = vanilla colours), and its
     * size; null when the sprite cannot be read. Render thread only.
     */
    public static Sprite sprite(Kind kind, int tint) {
        Source src = SOURCES.computeIfAbsent(kind, HeartSprites::load);
        if (src == null || src.argb.length == 0) return null;
        int t = kind.tintable() ? tint : 0;
        String path = "dynamic/heart_" + kind.file;
        Integer done = TINT.get(kind);
        if (done == null || done != t) {
            NativeImage img = new NativeImage(src.w, src.h, false);
            for (int y = 0; y < src.h; y++) {
                for (int x = 0; x < src.w; x++) {
                    int p = src.argb[y * src.w + x];
                    img.setPixel(x, y, t == 0 ? p : recolor(p, t));
                }
            }
            Identifier id = Identifier.fromNamespaceAndPath("cobalmoon", path);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Cobalmoon heart " + kind.file, img));
            TINT.put(kind, t);
        }
        return new Sprite(path, src.w, src.h);
    }

    public record Sprite(String path, int w, int h) {}

    private static Source load(Kind kind) {
        try {
            var res = Minecraft.getInstance().getResourceManager()
                    .getResource(Identifier.withDefaultNamespace("textures/gui/sprites/hud/heart/" + kind.file + ".png"));
            if (res.isEmpty()) return new Source(0, 0, new int[0]);
            try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                int w = img.getWidth(), h = img.getHeight();
                int[] px = new int[w * h];
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * w + x] = img.getPixel(x, y);
                return new Source(w, h, px);
            }
        } catch (Exception e) {
            return new Source(0, 0, new int[0]);
        }
    }

    /**
     * One pixel of a red heart in another colour: its brightness (max channel) scales the colour, and how white it is
     * (min channel) blends towards white, so dark edges stay dark and the shine stays white. Alpha is kept. Tested.
     */
    public static int recolor(int argb, int tint) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        float shade = Math.max(r, Math.max(g, b)) / 255f;
        float white = Math.max(0f, (Math.min(r, Math.min(g, b)) / 255f - 0.1f) / 0.9f);
        int tr = (tint >> 16) & 0xFF, tg = (tint >> 8) & 0xFF, tb = tint & 0xFF;
        int nr = Math.round(tr * shade + (255 - tr * shade) * white);
        int ng = Math.round(tg * shade + (255 - tg * shade) * white);
        int nb = Math.round(tb * shade + (255 - tb * shade) * white);
        return (a << 24) | (clamp(nr) << 16) | (clamp(ng) << 8) | clamp(nb);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
