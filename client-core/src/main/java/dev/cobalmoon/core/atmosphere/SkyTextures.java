/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.Random;

/**
 * The sky textures, painted in code (no image files): white-ish colour with the strength in the alpha
 * channel, so they work both added onto the sky (the celestial pipeline blends additively) and as normal
 * see-through images in the menu previews. Tileable where they cover the dome. Made once, on first use.
 */
public final class SkyTextures {
    public static final String STARS = "sky/stars", NEBULA = "sky/nebula", AURORA = "sky/aurora",
            GLOW = "sky/glow", MOON = "sky/moon", CORONA = "sky/corona";
    /** The newer images ({@link SkyArt}), made in the background the first time a sky needs them. */
    public static final String WEB_A = "sky/web_a", WEB_A_GLOW = "sky/web_a_glow", WEB_B = "sky/web_b", WEB_B_GLOW = "sky/web_b_glow",
            PLASMA_A = "sky/plasma_a", PLASMA_A_GLOW = "sky/plasma_a_glow", PLASMA_B = "sky/plasma_b", PLASMA_B_GLOW = "sky/plasma_b_glow",
            SPARK = "sky/spark", STREAK = "sky/streak", RING = "sky/ring", CRESCENT = "sky/crescent", HAZE = "sky/haze",
            STARS_SPARSE = "sky/stars_sparse";
    private static boolean made;

    /** A finished image waiting to be handed to the GPU. */
    private record Painted(String path, int w, int h, int[] argb) {}

    private static final java.util.Set<String> requested = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Queue<Painted> painted = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** When each background image became available (nanoTime), for its fade-in. */
    private static final java.util.Map<String, Long> readySince = new java.util.concurrent.ConcurrentHashMap<>();
    private static java.util.concurrent.ExecutorService painter;

    /**
     * Whether a background image can be drawn; the first call starts painting it. Never touches the GPU, so it is
     * safe inside a render pass.
     */
    public static boolean want(String path) {
        if (readySince.containsKey(path)) return true;
        if (requested.add(path)) {
            if (painter == null) {
                painter = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                    Thread th = new Thread(r, "Cobalmoon sky painter");
                    th.setDaemon(true);
                    th.setPriority(Thread.MIN_PRIORITY);
                    return th;
                });
            }
            painter.execute(() -> {
                try {
                    painted.add(paint(path));
                } catch (RuntimeException e) {
                    dev.cobalmoon.core.CobalmoonClient.LOG.warn("Custom Skies: could not paint {}", path, e);
                }
            });
        }
        return false;
    }

    /** 0..1 over the first 0.6 s after an image became available: new layers fade in instead of popping. */
    public static float fadeIn(String path) {
        Long since = readySince.get(path);
        if (since == null) return 0f;
        return Math.min(1f, (System.nanoTime() - since) / 600_000_000f);
    }

    private static Painted paint(String path) {
        return switch (path) {
            case WEB_A -> new Painted(path, 512, 256, SkyArt.web(512, 256, 101, true));
            case WEB_A_GLOW -> new Painted(path, 512, 256, SkyArt.web(512, 256, 101, false));
            case WEB_B -> new Painted(path, 512, 256, SkyArt.web(512, 256, 202, true));
            case WEB_B_GLOW -> new Painted(path, 512, 256, SkyArt.web(512, 256, 202, false));
            case PLASMA_A -> new Painted(path, 512, 256, SkyArt.plasma(512, 256, 303, true));
            case PLASMA_A_GLOW -> new Painted(path, 512, 256, SkyArt.plasma(512, 256, 303, false));
            case PLASMA_B -> new Painted(path, 512, 256, SkyArt.plasma(512, 256, 404, true));
            case PLASMA_B_GLOW -> new Painted(path, 512, 256, SkyArt.plasma(512, 256, 404, false));
            case SPARK -> new Painted(path, 64, 64, SkyArt.spark(64));
            case STREAK -> new Painted(path, 128, 32, SkyArt.streak(128, 32));
            case RING -> new Painted(path, 256, 256, SkyArt.ring(256));
            case CRESCENT -> new Painted(path, 128, 128, SkyArt.crescent(128));
            case HAZE -> new Painted(path, 16, 64, SkyArt.haze(16, 64));
            case STARS_SPARSE -> new Painted(path, 256, 256, SkyArt.sparseStars(256, 17));
            default -> throw new IllegalArgumentException(path);
        };
    }

    /**
     * Frees every sky image (Custom Skies turned off): they are made again the next time a sky needs them, so
     * nothing of it stays in memory meanwhile. Runs on the render thread.
     */
    public static void release() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            var tm = mc.getTextureManager();
            for (String p : java.util.List.of(STARS, NEBULA, AURORA, GLOW, MOON, CORONA)) tm.release(id(p));
            for (String p : readySince.keySet()) tm.release(id(p));
            readySince.clear();
            requested.clear();
            painted.clear();
            made = false;
        });
    }

    private SkyTextures() {}

    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath("cobalmoon", path); }

    /** Creates the textures if needed and uploads finished background images. Render thread, outside a render pass. */
    public static void ensure() {
        for (Painted pt; (pt = painted.poll()) != null; ) {
            NativeImage img = new NativeImage(pt.w(), pt.h(), true);
            for (int y = 0; y < pt.h(); y++) for (int x = 0; x < pt.w(); x++) img.setPixel(x, y, pt.argb()[y * pt.w() + x]);
            register(pt.path(), img);
            readySince.put(pt.path(), System.nanoTime());
        }
        if (made) return;
        made = true;
        register(STARS, stars(256, 7));
        register(NEBULA, nebula(256, 11));
        register(AURORA, aurora(256, 64, 3));
        register(GLOW, glow(128));
        register(MOON, moon(128, 5));
        register(CORONA, corona(256, 9));
    }

    private static void register(String path, NativeImage img) {
        Minecraft.getInstance().getTextureManager().register(id(path), new DynamicTexture(() -> "Cobalmoon " + path, img));
    }

    // ---- painting -------------------------------------------------------------------------------

    private static int argb(float a, float r, float g, float b) {
        return (clamp255(a) << 24) | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }

    private static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** Tileable value noise on a {@code cells}-wide grid, 0..1. */
    private static final class Noise {
        private final float[] grid;
        private final int cells;

        Noise(int cells, long seed) {
            this.cells = cells;
            grid = new float[cells * cells];
            Random r = new Random(seed);
            for (int i = 0; i < grid.length; i++) grid[i] = r.nextFloat();
        }

        float at(float x, float y) { // x, y in cells, wrapping
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            float fx = x - x0, fy = y - y0;
            fx = fx * fx * (3 - 2 * fx);
            fy = fy * fy * (3 - 2 * fy);
            float a = g(x0, y0), b = g(x0 + 1, y0), c = g(x0, y0 + 1), d = g(x0 + 1, y0 + 1);
            return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
        }

        private float g(int x, int y) {
            return grid[Math.floorMod(y, cells) * cells + Math.floorMod(x, cells)];
        }
    }

    /** Fractal noise, tileable over (0..1, 0..1). */
    private static float fbm(Noise[] octaves, float u, float v) {
        float sum = 0, amp = 0.5f, norm = 0;
        for (Noise n : octaves) {
            sum += n.at(u * n.cells, v * n.cells) * amp;
            norm += amp;
            amp *= 0.5f;
        }
        return sum / norm;
    }

    private static Noise[] octaves(long seed, int... cells) {
        Noise[] n = new Noise[cells.length];
        for (int i = 0; i < cells.length; i++) n[i] = new Noise(cells[i], seed * 31 + i);
        return n;
    }

    static NativeImage stars(int size, long seed) {
        NativeImage img = new NativeImage(size, size, true);
        float[] a = new float[size * size], r = new float[size * size], g = new float[size * size], b = new float[size * size];
        Random rnd = new Random(seed);
        int count = size * size / 360;
        for (int i = 0; i < count; i++) {
            float cx = rnd.nextFloat() * size, cy = rnd.nextFloat() * size;
            float bright = 0.35f + rnd.nextFloat() * rnd.nextFloat() * 0.65f;
            float radius = 0.6f + rnd.nextFloat() * rnd.nextFloat() * 1.1f;
            float tint = rnd.nextFloat();
            float sr = tint < 0.2f ? 0.75f : tint > 0.88f ? 1f : 0.95f, sg = tint < 0.2f ? 0.84f : tint > 0.88f ? 0.9f : 0.96f, sb = tint > 0.88f ? 0.78f : 1f;
            int reach = (int) Math.ceil(radius * 2.5f);
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    int x = Math.floorMod((int) cx + dx, size), y = Math.floorMod((int) cy + dy, size);
                    float d = (float) Math.hypot(dx + 0.5f - (cx - (int) cx), dy + 0.5f - (cy - (int) cy));
                    float v = bright * (float) Math.exp(-(d * d) / (radius * radius));
                    int k = y * size + x;
                    if (v > a[k]) {
                        a[k] = v;
                        r[k] = sr;
                        g[k] = sg;
                        b[k] = sb;
                    }
                }
            }
        }
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int k = y * size + x;
            img.setPixel(x, y, argb(a[k], r[k], g[k], b[k]));
        }
        return img;
    }

    static NativeImage nebula(int size, long seed) {
        NativeImage img = new NativeImage(size, size, true);
        Noise[] shape = octaves(seed, 4, 8, 16, 32), hue = octaves(seed + 7, 3, 6);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            float u = x / (float) size, v = y / (float) size;
            float n = fbm(shape, u, v), h = fbm(hue, u, v);
            float density = (float) Math.pow(smooth(0.42f, 0.86f, n), 1.4);
            float core = smooth(0.7f, 0.95f, n);
            // blue (0x4A6BFF) to violet (0xA35CFF), brighter in the cores
            float t = smooth(0.3f, 0.7f, h);
            float cr = 0.29f + (0.64f - 0.29f) * t, cg = 0.42f + (0.36f - 0.42f) * t, cb = 1f;
            cr += (1 - cr) * core * 0.6f;
            cg += (1 - cg) * core * 0.6f;
            img.setPixel(x, y, argb(density * 0.95f, cr, cg, cb));
        }
        return img;
    }

    static NativeImage aurora(int w, int h, long seed) {
        NativeImage img = new NativeImage(w, h, true);
        Noise rays = new Noise(48, seed), sway = new Noise(6, seed + 1);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float u = x / (float) w, v = y / (float) h;
            float edge = 0.78f + (sway.at(u * 6, 0.5f) - 0.5f) * 0.25f; // the bright lower edge waves
            float profile = smooth(0f, edge, v) * smooth(0f, edge, v) * (1 - smooth(edge, Math.min(1f, edge + 0.12f), v));
            float streak = 0.35f + 0.65f * rays.at(u * 48, 0.3f);
            float a = profile * streak;
            img.setPixel(x, y, argb(a, 1f, 1f, 1f));
        }
        return img;
    }

    static NativeImage glow(int size) {
        NativeImage img = new NativeImage(size, size, true);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            float dx = (x + 0.5f) / size * 2 - 1, dy = (y + 0.5f) / size * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy);
            float a = (float) Math.pow(Math.max(0, 1 - r), 2.4);
            img.setPixel(x, y, argb(a, 1f, 1f, 1f));
        }
        return img;
    }

    static NativeImage moon(int size, long seed) {
        NativeImage img = new NativeImage(size, size, true);
        Random rnd = new Random(seed);
        float[][] craters = new float[9][3];
        for (float[] c : craters) {
            c[0] = (rnd.nextFloat() * 2 - 1) * 0.6f;
            c[1] = (rnd.nextFloat() * 2 - 1) * 0.6f;
            c[2] = 0.06f + rnd.nextFloat() * 0.14f;
        }
        Noise mare = new Noise(6, seed + 3);
        float radius = 0.86f;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            float dx = (x + 0.5f) / size * 2 - 1, dy = (y + 0.5f) / size * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy);
            float alpha = 1 - smooth(radius - 0.02f, radius + 0.01f, r);
            float shade = 1 - 0.28f * (r / radius) * (r / radius);
            float tone = 0.88f - 0.18f * smooth(0.45f, 0.75f, mare.at((dx + 1) * 3, (dy + 1) * 3));
            for (float[] c : craters) {
                float d = (float) Math.hypot(dx - c[0], dy - c[1]);
                if (d < c[2]) tone -= 0.12f * (1 - d / c[2]);
                else if (d < c[2] * 1.15f) tone += 0.05f;
            }
            float l = tone * shade;
            img.setPixel(x, y, argb(alpha, l * 0.93f, l * 0.96f, l));
        }
        return img;
    }

    static NativeImage corona(int size, long seed) {
        NativeImage img = new NativeImage(size, size, true);
        Noise rays = new Noise(24, seed);
        float ring = 0.3f;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            float dx = (x + 0.5f) / size * 2 - 1, dy = (y + 0.5f) / size * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy);
            float ang = (float) ((Math.atan2(dy, dx) / (2 * Math.PI)) + 0.5);
            float a;
            if (r < ring) a = smooth(ring - 0.012f, ring, r) * 0.9f; // dark disc, bright rim
            else {
                float fall = (float) Math.exp(-(r - ring) * 7.5f);
                float streaks = 0.55f + 0.9f * rays.at(ang * 24, r * 2f) * (float) Math.exp(-(r - ring) * 2.5f);
                a = fall * streaks;
            }
            a *= 1 - smooth(0.9f, 1f, r);
            img.setPixel(x, y, argb(Math.min(1f, a), 1f, 0.93f, 0.82f));
        }
        return img;
    }
}
