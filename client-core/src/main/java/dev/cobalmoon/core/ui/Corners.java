/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.ui;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.Set;

/**
 * Anti-aliased circle textures, one per radius, used for the corners of rounded rectangles: a rounded
 * panel becomes 4 corner images and 3 plain fills instead of one fill per pixel row (thousands of GUI
 * elements per frame in the menu otherwise). Each texture is 2r x 2r: a white disc (or a 1 px ring) whose
 * alpha is its coverage, so drawing it tinted gives the exact colour. Created on first use, kept for the
 * session (a few small textures).
 */
public final class Corners {
    public static final int MAX_RADIUS = 96;
    private static final Set<String> made = new HashSet<>();

    private Corners() {}

    /** Texture path (namespace cobalmoon) of the disc or ring for radius {@code r}, creating it if needed. */
    public static String path(int r, boolean ring) {
        String path = "ui/" + (ring ? "ring_" : "disc_") + r;
        if (made.add(path)) {
            NativeImage img = new NativeImage(2 * r, 2 * r, true);
            for (int y = 0; y < 2 * r; y++) {
                for (int x = 0; x < 2 * r; x++) {
                    float a = ring ? ringCoverage(x, y, r) : discCoverage(x, y, r);
                    img.setPixel(x, y, (Math.round(a * 255) << 24) | 0xFFFFFF);
                }
            }
            Minecraft.getInstance().getTextureManager().register(Identifier.fromNamespaceAndPath("cobalmoon", path),
                    new DynamicTexture(() -> "Cobalmoon rounded corner " + path, img));
        }
        return path;
    }

    private static final int SS = 4; // 4x4 samples per pixel

    /** Fraction of pixel (x, y) inside the circle of radius r centred at (r, r). */
    static float discCoverage(int x, int y, int r) {
        int in = 0;
        for (int sy = 0; sy < SS; sy++) {
            for (int sx = 0; sx < SS; sx++) {
                double dx = x + (sx + 0.5) / SS - r, dy = y + (sy + 0.5) / SS - r;
                if (dx * dx + dy * dy <= (double) r * r) in++;
            }
        }
        return in / (float) (SS * SS);
    }

    /** Fraction of pixel (x, y) in the 1 px band just inside the circle's edge. */
    static float ringCoverage(int x, int y, int r) {
        int in = 0;
        double outer = (double) r * r, inner = (double) (r - 1) * (r - 1);
        for (int sy = 0; sy < SS; sy++) {
            for (int sx = 0; sx < SS; sx++) {
                double dx = x + (sx + 0.5) / SS - r, dy = y + (sy + 0.5) / SS - r;
                double d = dx * dx + dy * dy;
                if (d <= outer && d >= inner) in++;
            }
        }
        return in / (float) (SS * SS);
    }
}
