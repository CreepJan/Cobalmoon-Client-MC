/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.render.Rainbow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Hitbox: outlines the real bounding box of nearby players and mobs, in your colour or the rainbow. Drawing
 * only: hitboxes, collisions, reach, targeting and attacks are untouched. The lines are depth-tested, so walls
 * hide them, and entities you could not see anyway (invisible ones) get no outline. The version hooks call
 * {@link #draw} from the world render.
 */
public final class Hitbox extends Module {
    public enum Targets { PLAYERS, MOBS, BOTH }

    /** Farther than this the outlines are not drawn (keeps crowded places cheap). */
    static final double MAX_DISTANCE = 64;

    final EnumSetting<Targets> targets = setting(new EnumSetting<>("targets", "cobalmoon.ring.targets", Targets.BOTH,
            t -> "cobalmoon.ring.targets." + t.name().toLowerCase(Locale.ROOT)));
    final NumberSetting thickness = setting(new NumberSetting("thickness", "cobalmoon.hitbox.thickness", 2, 1, 10, 0.5));
    final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.ring.color", DefaultTokens.ACCENT));
    final BooleanSetting rainbow = setting(new BooleanSetting("rainbow", "cobalmoon.setting.rgb", false));
    final NumberSetting rainbowSpeed = setting(new NumberSetting("rainbow_speed", "cobalmoon.setting.rgb_speed", 6, 1, 20, 0.5));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.glint.opacity", 1, 0.05, 1, 0.05));

    private static volatile Hitbox instance;
    private static long drawn;

    public Hitbox() {
        super("hitbox", "cobalmoon.module.hitbox", "cobalmoon.module.hitbox.desc", Category.VISUAL);
        rainbow.onChange(v -> refreshHidden());
        refreshHidden();
        instance = this;
    }

    private void refreshHidden() {
        rainbowSpeed.setHidden(!rainbow.get());
    }

    public static Hitbox get() {
        Hitbox m = instance;
        return m != null && m.isEnabled() ? m : null;
    }

    public static Hitbox module() { return instance; }

    /** Outlines drawn so far (lets the game tests see it ran). */
    public static long drawn() { return drawn; }

    public ColorSetting colorSetting() { return color; }

    public boolean translucent() { return opacity.get() < 0.999; }

    /** Whether this entity gets an outline: a player or mob of the chosen kind that you can see, not yourself in first person. */
    boolean accepts(Entity e, Player viewer, boolean firstPerson) {
        if (!(e instanceof LivingEntity) || e instanceof ArmorStand || !e.isAlive()) return false;
        if (e == viewer && firstPerson) return false;
        if (e.isInvisibleTo(viewer)) return false;
        boolean player = e instanceof Player;
        return switch (targets.get()) {
            case PLAYERS -> player;
            case MOBS -> !player;
            case BOTH -> true;
        };
    }

    /** The outline colour (ARGB) for an entity: the chosen colour, or the rainbow (shifted per entity). */
    public int argb(int seed, long now) {
        int rgb = color.get() & 0xFFFFFF;
        if (rainbow.get()) rgb = Rainbow.rgb(Rainbow.hue(now, rainbowSpeed.get().floatValue(), (seed & 0xFF) / 255.0), 0.75f, 1f) & 0xFFFFFF;
        float a = Math.max(0f, Math.min(1f, opacity.get().floatValue())) * ((color.get() >>> 24) / 255f);
        return (Math.round(a * 255) << 24) | rgb;
    }

    public float thickness() { return thickness.get().floatValue(); }

    /** Draws every outline, relative to the camera at {@code cam}, into a line buffer. */
    public void draw(PoseStack.Pose pose, VertexConsumer lines, Vec3 cam, boolean firstPerson) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer me = mc.player;
        if (level == null || me == null) return;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float width = thickness() * Math.max(1f, mc.getWindow().getHeight() / 1080f);
        long now = System.nanoTime();
        double max2 = MAX_DISTANCE * MAX_DISTANCE;
        for (Entity e : level.entitiesForRendering()) {
            if (e.distanceToSqr(cam) > max2 || !accepts(e, me, firstPerson)) continue;
            // the box where the entity is drawn this frame (between ticks), not where it was last tick
            Vec3 shift = e.getPosition(pt).subtract(e.position());
            AABB b = e.getBoundingBox().move(shift).move(-cam.x, -cam.y, -cam.z);
            box(pose, lines, b, argb(e.getId() * 37, now), width);
            drawn++;
        }
    }

    /** The twelve edges of a box as lines. */
    static void box(PoseStack.Pose pose, VertexConsumer vc, AABB b, int argb, float width) {
        float x0 = (float) b.minX, y0 = (float) b.minY, z0 = (float) b.minZ, x1 = (float) b.maxX, y1 = (float) b.maxY, z1 = (float) b.maxZ;
        // bottom, top
        edge(pose, vc, x0, y0, z0, x1, y0, z0, argb, width);
        edge(pose, vc, x1, y0, z0, x1, y0, z1, argb, width);
        edge(pose, vc, x1, y0, z1, x0, y0, z1, argb, width);
        edge(pose, vc, x0, y0, z1, x0, y0, z0, argb, width);
        edge(pose, vc, x0, y1, z0, x1, y1, z0, argb, width);
        edge(pose, vc, x1, y1, z0, x1, y1, z1, argb, width);
        edge(pose, vc, x1, y1, z1, x0, y1, z1, argb, width);
        edge(pose, vc, x0, y1, z1, x0, y1, z0, argb, width);
        // uprights
        edge(pose, vc, x0, y0, z0, x0, y1, z0, argb, width);
        edge(pose, vc, x1, y0, z0, x1, y1, z0, argb, width);
        edge(pose, vc, x1, y0, z1, x1, y1, z1, argb, width);
        edge(pose, vc, x0, y0, z1, x0, y1, z1, argb, width);
    }

    private static void edge(PoseStack.Pose pose, VertexConsumer vc, float ax, float ay, float az, float bx, float by, float bz,
                             int argb, float width) {
        float dx = bx - ax, dy = by - ay, dz = bz - az, len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-6f) return;
        dx /= len;
        dy /= len;
        dz /= len;
        vc.addVertex(pose, ax, ay, az).setColor(argb).setNormal(pose, dx, dy, dz).setLineWidth(width);
        vc.addVertex(pose, bx, by, bz).setColor(argb).setNormal(pose, dx, dy, dz).setLineWidth(width);
    }
}
