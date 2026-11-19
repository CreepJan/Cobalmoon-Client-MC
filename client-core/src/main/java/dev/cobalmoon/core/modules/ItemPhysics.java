/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

/**
 * Item Physics: dropped items lie flat on the ground and tumble while they fall, settling smoothly when they
 * land. Drawing only: the item entity itself (gravity, path, collisions, pick-up, stack merging, what the
 * server knows) is untouched; only the pose its model is drawn with changes.
 *
 * <p>The pose is a turn about the model's X axis through its centre, then a lift that puts the lowest point of
 * the (turned) model exactly on the ground for any angle, so an item never sinks into the floor or hovers.
 */
public final class ItemPhysics extends Module {
    final BooleanSetting layFlat = setting(new BooleanSetting("lay_flat", "cobalmoon.itemphys.lay_flat", true));
    final BooleanSetting spinInAir = setting(new BooleanSetting("spin_in_air", "cobalmoon.itemphys.spin", true));
    final NumberSetting spinSpeed = setting(new NumberSetting("spin_speed", "cobalmoon.itemphys.spin_speed", 1, 0.1, 4, 0.05));
    final BooleanSetting smooth = setting(new BooleanSetting("smooth", "cobalmoon.itemphys.smooth", true));
    final NumberSetting settleTime = setting(new NumberSetting("settle_time", "cobalmoon.itemphys.settle_time", 0.25, 0.05, 1, 0.05));

    /** Degrees per tick at speed 1. */
    static final float SPIN = 18f;

    /** Carried on the item's render state (a mixin), filled when the state is extracted. */
    public interface State {
        boolean cobalmoon$physics();

        float cobalmoon$angle();

        float cobalmoon$yaw();

        void cobalmoon$setPhysics(boolean on, float angleRad, float yawRad);
    }

    private static volatile ItemPhysics instance;

    public ItemPhysics() {
        super("item_physics", "cobalmoon.module.item_physics", "cobalmoon.module.item_physics.desc", Category.VISUAL);
        spinInAir.onChange(v -> spinSpeed.setHidden(!v));
        smooth.onChange(v -> settleTime.setHidden(!v));
        spinSpeed.setHidden(!spinInAir.get());
        settleTime.setHidden(!smooth.get());
        instance = this;
    }

    public static ItemPhysics module() { return instance; }

    // ---- per item: in the air, landing, resting ---------------------------------------------------------

    private static final class Track {
        boolean wasGround, seen;
        float landedFrom;
        long landedAt, lastSeen;
    }

    private final Int2ObjectOpenHashMap<Track> tracks = new Int2ObjectOpenHashMap<>();
    private long frame;

    /** Called while the item's render state is extracted (render thread). Sets what {@link State} carries. */
    public static void extract(ItemEntity e, State state, float ageInTicks, float bobOffset) {
        ItemPhysics m = instance;
        if (m == null || !m.isEnabled() || e.isInWater() || (!m.layFlat.get() && !m.spinInAir.get())) {
            state.cobalmoon$setPhysics(false, 0f, 0f);
            return;
        }
        m.update(e, state, ageInTicks, bobOffset);
    }

    private void update(ItemEntity e, State state, float age, float bobOffset) {
        long now = System.nanoTime();
        if ((++frame & 255) == 0) tracks.values().removeIf(t -> now - t.lastSeen > 5_000_000_000L); // items long gone
        Track t = tracks.computeIfAbsent(e.getId(), id -> new Track());
        t.lastSeen = now;
        boolean ground = e.onGround();
        float yaw = (float) Math.toRadians(bobOffset * 57.29578f % 360f); // a fixed, per-item heading
        float air = spinInAir.get() ? (float) Math.toRadians(age * SPIN * spinSpeed.get()) : 0f;
        if (!t.seen) { // first sight: already resting or already falling, no transition
            t.seen = true;
            t.wasGround = ground;
            t.landedAt = 0;
        } else if (ground && !t.wasGround) { // just landed: settle from the angle it had in the air
            t.landedFrom = air;
            t.landedAt = now;
        }
        t.wasGround = ground;
        if (ground && !layFlat.get()) { // not lying down: on the ground it is vanilla's item
            state.cobalmoon$setPhysics(false, 0f, 0f);
            return;
        }
        float angle;
        if (!ground) {
            angle = air;
        } else {
            float rest = restAngle(t.landedAt == 0 ? 0f : t.landedFrom);
            angle = rest;
            if (smooth.get() && t.landedAt != 0) {
                float k = (now - t.landedAt) / (float) (settleTime.get() * 1e9);
                if (k < 1f) angle = lerpAngle(t.landedFrom, rest, ease(k));
            }
        }
        state.cobalmoon$setPhysics(true, angle, yaw);
    }

    /** The resting angle nearest to {@code from}: lying on either face (-90° or +90°, turn for turn). Tested. */
    static float restAngle(float from) {
        double base = -Math.PI / 2;
        return (float) (base + Math.round((from - base) / Math.PI) * Math.PI);
    }

    static float ease(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3 - 2 * t);
    }

    static float lerpAngle(float from, float to, float t) {
        double d = to - from;
        d = Math.IEEEremainder(d, Math.PI * 2);
        return (float) (from + d * t);
    }

    // ---- menu preview ------------------------------------------------------------------------------------

    /** The preview pose: how far it has dropped (0..1) and its turn (radians). */
    public record PreviewPose(float drop, float angle) {}

    /** A 3.2 s loop: a 1 s fall (spinning), the landing (settling), then a rest. Same curves as in game. */
    public PreviewPose previewPose(long nowMs) {
        long t = nowMs % 3200;
        float fallS = 1f;
        float air = spinInAir.get() ? (float) Math.toRadians(t / 50f * SPIN * spinSpeed.get()) : 0f;
        if (t < fallS * 1000) {
            float f = t / (fallS * 1000);
            return new PreviewPose(f * f, isEnabled() ? air : 0f); // falling speeds up, like gravity
        }
        if (!isEnabled() || !layFlat.get()) return new PreviewPose(1f, 0f);
        float landedFrom = spinInAir.get() ? (float) Math.toRadians(fallS * 20 * SPIN * spinSpeed.get()) : 0f;
        float rest = restAngle(landedFrom);
        if (!smooth.get()) return new PreviewPose(1f, rest);
        float k = (t - fallS * 1000) / (float) (settleTime.get() * 1000);
        return new PreviewPose(1f, k >= 1f ? rest : lerpAngle(landedFrom, rest, ease(k)));
    }

    // ---- the pose (called from the renderer) --------------------------------------------------------

    /** Whether a model is flat (an item sprite) rather than a 3D shape (a block). */
    public static boolean isFlat(AABB box) { return box.getZsize() < 0.15; }

    /**
     * How far to raise the model so its lowest point, after turning by {@code angle} about X through the centre
     * of {@code box}, sits on the ground. {@code copies} adds room for the extra copies of a stack (flat stacks
     * fan out along the model's depth, 3D ones are scattered up to 0.15 each way). Exact over the corners. Tested.
     */
    public static float lift(AABB box, float angle, int copies) {
        double cy = (box.minY + box.maxY) / 2, cz = (box.minZ + box.maxZ) / 2;
        double maxZ = box.maxZ;
        if (isFlat(box) && copies > 1) maxZ = box.minZ + box.getZsize() * (1 + 1.5 * (copies - 1));
        double c = Math.cos(angle), s = Math.sin(angle), lowest = Double.MAX_VALUE;
        for (double y : new double[]{box.minY, box.maxY}) {
            for (double z : new double[]{box.minZ, maxZ}) {
                lowest = Math.min(lowest, cy + (y - cy) * c - (z - cz) * s);
            }
        }
        double spread = !isFlat(box) && copies > 1 ? 0.15 : 0;
        return (float) (-lowest + spread + 0.005); // a hair above the floor: no flicker against it
    }
}
