/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;

import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The menu's sky pictures ({@link SkyThumbnail}), made in the background at the size they are shown, with rounded
 * corners. Each place in the menu (a gallery card, the panel) keeps showing its last picture until the new one is
 * ready, so moving a slider never makes it flicker; a picture is only made again when that sky's look changed.
 */
public final class SkyThumbnails {
    private record Job(String slot, String key, int w, int h, int[] argb) {}

    private static final class Slot {
        String key;        // what is shown
        String pending;    // what is being made
        String texture;    // its texture path, null before the first one
        int serial;
    }

    private static final Map<String, Slot> SLOTS = new HashMap<>();
    private static final Queue<Job> DONE = new ConcurrentLinkedQueue<>();
    private static ExecutorService painter;
    /** The moment pictured: a little into the animation, so the layers have moved into a pleasing place. */
    private static final float MOMENT = 24f;

    private SkyThumbnails() {}

    /**
     * The texture path of the picture of {@code sky} for this place, or null while the first one is being made.
     * Render thread (the menu).
     */
    public static String get(String slotName, SkyConfig sky, int w, int h, int radius) {
        w = Math.max(16, Math.min(520, w));
        h = Math.max(16, Math.min(300, h));
        upload();
        Slot slot = SLOTS.computeIfAbsent(slotName, k -> new Slot());
        String key = sky.toJson().toString() + "|" + w + "x" + h + "r" + radius;
        if (!key.equals(slot.key) && !key.equals(slot.pending) && slot.pending == null) {
            slot.pending = key;
            SkyConfig copy = sky.copy();
            int fw = w, fh = h;
            pool().execute(() -> {
                float[] v = SkyThumbnail.view(copy);
                int[] px = SkyThumbnail.render(copy, fw, fh, MOMENT, v[0], v[1], 62f);
                round(px, fw, fh, radius);
                DONE.add(new Job(slotName, key, fw, fh, px));
            });
        }
        return slot.texture;
    }

    /** Clears the corners outside a rounded rectangle (smooth edge), so the picture sits in its card. Tested. */
    static void round(int[] px, int w, int h, int r) {
        if (r <= 0) return;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float cx = x < r ? r - x - 0.5f : x >= w - r ? x - (w - r) + 0.5f : 0;
            float cy = y < r ? r - y - 0.5f : y >= h - r ? y - (h - r) + 0.5f : 0;
            if (cx <= 0 || cy <= 0) continue;
            float d = (float) Math.sqrt(cx * cx + cy * cy) - r;
            float a = Math.max(0f, Math.min(1f, 0.5f - d));
            int i = y * w + x;
            px[i] = (Math.round(((px[i] >>> 24) & 0xFF) * a) << 24) | (px[i] & 0xFFFFFF);
        }
    }

    private static ExecutorService pool() {
        if (painter == null) {
            painter = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Cobalmoon sky pictures");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        return painter;
    }

    /** Hands finished pictures to the GPU; the one a place showed before is freed. */
    private static void upload() {
        for (Job j; (j = DONE.poll()) != null; ) {
            Slot slot = SLOTS.get(j.slot());
            if (slot == null) continue;
            NativeImage img = new NativeImage(j.w(), j.h(), true);
            for (int y = 0; y < j.h(); y++) for (int x = 0; x < j.w(); x++) img.setPixel(x, y, j.argb()[y * j.w() + x]);
            var tm = Minecraft.getInstance().getTextureManager();
            String path = "sky/thumb/" + Integer.toHexString(j.slot().hashCode()) + "_" + (++slot.serial);
            tm.register(SkyTextures.id(path), new DynamicTexture(() -> "Cobalmoon sky picture", img));
            if (slot.texture != null) tm.release(SkyTextures.id(slot.texture));
            slot.texture = path;
            slot.key = j.key();
            slot.pending = null;
            slotSize.put(path, new int[]{j.w(), j.h()});
        }
    }

    private static final Map<String, int[]> slotSize = new HashMap<>();

    /** The pixel size a picture was made at (to draw it 1:1). */
    public static int[] size(String texture) { return slotSize.getOrDefault(texture, new int[]{1, 1}); }
}
