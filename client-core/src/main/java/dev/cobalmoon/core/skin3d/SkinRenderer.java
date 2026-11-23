/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.skin3d;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draws a loaded model where the player is: turned with the body, scaled to the player's height (times your scale), its
 * head following where you look and its arms and legs swinging with your steps when the bones are named like a
 * humanoid's (Head, LeftArm, RightArm, LeftLeg, RightLeg). The quads were built once when the model loaded; each frame
 * only the few bone matrices are worked out.
 */
public final class SkinRenderer {
    private SkinRenderer() {}

    /** What the player is doing this frame (from Minecraft's render state). */
    public record Pose(float bodyRot, float headYaw, float headPitch, float walkPos, float walkSpeed, int light, int overlay) {}

    /** The placement chosen in the module. */
    public record Fit(float scale, float offX, float offY, float offZ, float yaw, boolean pose, boolean walk, boolean look) {}

    /** Player height in blocks the model is fitted to. */
    static final float PLAYER_HEIGHT = 1.8f;

    /** Which humanoid part a bone is, from its name ("LeftArm", "left_arm", "armLeft" …), or null. Tested. */
    static String part(String name) {
        String n = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return switch (n) {
            case "head" -> "head";
            case "leftarm", "armleft", "larm" -> "leftarm";
            case "rightarm", "armright", "rarm" -> "rightarm";
            case "leftleg", "legleft", "lleg" -> "leftleg";
            case "rightleg", "legright", "rleg" -> "rightleg";
            default -> null;
        };
    }

    /** Extra rotation (degrees, X then Y) a humanoid part gets this frame. Tested. */
    static float[] motion(String part, Pose p, Fit f) {
        float swing = (float) Math.toDegrees(Math.cos(p.walkPos() * 0.6662f) * Math.min(1f, p.walkSpeed()));
        return switch (part == null ? "" : part) {
            case "head" -> f.look() ? new float[]{-p.headPitch(), -p.headYaw()} : new float[2];
            case "rightleg" -> f.walk() ? new float[]{swing * 1.4f, 0} : new float[2];
            case "leftleg" -> f.walk() ? new float[]{-swing * 1.4f, 0} : new float[2];
            case "rightarm" -> f.walk() ? new float[]{-swing, 0} : new float[2];
            case "leftarm" -> f.walk() ? new float[]{swing, 0} : new float[2];
            default -> new float[2];
        };
    }

    private record Placed(Matrix4f m, List<BbModel.Quad> quads) {}

    private static void place(BbModel.Bone b, Matrix4f parent, Pose p, Fit f, List<Placed> out) {
        float[] rot = f.pose() ? b.rotation.clone() : new float[3];
        float[] add = motion(part(b.name), p, f);
        rot[0] += add[0];
        rot[1] += add[1];
        Matrix4f m = new Matrix4f(parent);
        if (f.pose()) m.translate(b.offset[0], b.offset[1], b.offset[2]);
        m.translate(b.pivot[0], b.pivot[1], b.pivot[2]).mul(BbModel.rotationZYX(rot)).translate(-b.pivot[0], -b.pivot[1], -b.pivot[2]);
        if (!b.quads.isEmpty()) out.add(new Placed(m, b.quads));
        for (BbModel.Bone c : b.children) place(c, m, p, f, out);
    }

    /** The matrix from Blockbench pixels to the entity's space: on the ground, facing where the body faces. Tested. */
    static Matrix4f base(BbModel model, Pose p, Fit f) {
        float s = PLAYER_HEIGHT / (model.heightPixels() / 16f) * f.scale() / 16f;
        return new Matrix4f()
                .translate(f.offX(), f.offY(), f.offZ())
                .rotateY((float) Math.toRadians(180f - p.bodyRot() + f.yaw()))
                .scale(s)
                .translate(0, -model.minY, 0);
    }

    /** Submits the model's quads, one batch per texture. */
    public static void submit(SkinLibrary.Loaded loaded, PoseStack pose, SubmitNodeCollector collector, Pose p, Fit f) {
        List<Placed> placed = new ArrayList<>();
        place(loaded.model().root, base(loaded.model(), p, f), p, f, placed);
        for (int t = 0; t < loaded.textures().length; t++) {
            int tex = t;
            collector.submitCustomGeometry(pose, dev.cobalmoon.core.compat.Platform.modelRenderType(loaded.textures()[t]), (entry, vc) -> {
                Vector3f v = new Vector3f(), n = new Vector3f();
                for (Placed pl : placed) {
                    Matrix4f m = new Matrix4f(entry.pose()).mul(pl.m());
                    Matrix3f nm = new Matrix3f(entry.normal()).mul(new Matrix3f(pl.m()).invert().transpose());
                    for (BbModel.Quad q : pl.quads()) {
                        if (q.texture() != tex) continue;
                        nm.transform(n.set(q.normal()[0], q.normal()[1], q.normal()[2])).normalize();
                        for (int i = 0; i < 4; i++) {
                            float[] c = q.pos()[i];
                            m.transformPosition(v.set(c[0], c[1], c[2]));
                            vc.addVertex(v.x, v.y, v.z, -1, q.uv()[i][0], q.uv()[i][1], p.overlay(), p.light(), n.x, n.y, n.z);
                        }
                    }
                }
            });
        }
    }
}
