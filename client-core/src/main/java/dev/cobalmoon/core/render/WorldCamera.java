/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * This frame's camera (position, view rotation and projection), handed over by the world render so things in the
 * world can be placed on the HUD. Reads only.
 */
public final class WorldCamera {
    private static final Matrix4f VIEW = new Matrix4f(), PROJECTION = new Matrix4f();
    private static volatile Vec3 camera;

    private WorldCamera() {}

    public static void capture(Vec3 pos, Matrix4f viewRotation, Matrix4f projection) {
        if (pos == null || viewRotation == null || projection == null) return;
        synchronized (VIEW) {
            VIEW.set(viewRotation);
            PROJECTION.set(projection);
            camera = pos;
        }
    }

    public static Vec3 position() { return camera; }

    /**
     * A point in view space and on screen: {@code [viewX, viewY, viewZ, screenX, screenY, w]} with the screen in
     * {@code sw × sh} units; {@code w <= 0} means behind the camera. Null before the first frame.
     */
    public static float[] project(double x, double y, double z, float sw, float sh) {
        Vec3 cam = camera;
        if (cam == null) return null;
        Vector4f rel = new Vector4f((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z), 1f);
        Vector4f view, clip;
        synchronized (VIEW) {
            view = VIEW.transform(new Vector4f(rel));
            clip = PROJECTION.transform(new Vector4f(view));
        }
        float w = clip.w;
        float sx = w > 1e-4f ? (clip.x / w * 0.5f + 0.5f) * sw : 0, sy = w > 1e-4f ? (0.5f - clip.y / w * 0.5f) * sh : 0;
        return new float[]{view.x, view.y, view.z, sx, sy, w};
    }

    /**
     * Where an arrow for a point off screen sits on the edge: the direction (dx, dy) from the centre (screen y down)
     * stretched to a rectangle inset by {@code margin}. Returns {x, y, angle}. Tested.
     */
    public static float[] edgePoint(float dx, float dy, float sw, float sh, float margin) {
        if (Math.abs(dx) < 1e-6f && Math.abs(dy) < 1e-6f) dy = 1f; // straight behind: point down
        float hw = Math.max(1f, sw / 2f - margin), hh = Math.max(1f, sh / 2f - margin);
        float t = Math.min(Math.abs(dx) > 1e-6f ? hw / Math.abs(dx) : Float.MAX_VALUE, Math.abs(dy) > 1e-6f ? hh / Math.abs(dy) : Float.MAX_VALUE);
        return new float[]{sw / 2f + dx * t, sh / 2f + dy * t, (float) Math.atan2(dy, dx)};
    }
}
