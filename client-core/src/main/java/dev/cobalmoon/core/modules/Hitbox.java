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
 * Hitbox (a "legit ESP"): the real bounding box of nearby players and mobs as an outline, a see-through fill or both,
 * in your colours (players can take their team's colour, mobs their own) or the rainbow, up to a distance you choose,
 * optionally fading out towards it. Drawing only: hitboxes, collisions, reach, targeting and attacks are untouched.
 * Only what you could see anyway: everything is depth-tested, so walls and terrain hide it; entities you could not see
 * (invisible ones) get nothing; no blocks. Optional lines ("tracers") go only to entities that are on screen and in
 * your direct line of sight (a ray from your eyes that blocks stop), so they point at what you already see and never at
 * anything hidden. The version hooks call {@link #drawLines} and {@link #drawFills} from the world render.
 */
public final class Hitbox extends Module {
    public enum Targets { PLAYERS, MOBS, BOTH }

    /** How a box is drawn. */
    public enum Style { OUTLINE, FILLED, BOTH }

    /** Where the lines start on screen. */
    public enum TracerOrigin { CROSSHAIR, BOTTOM }

    final EnumSetting<Targets> targets = setting(new EnumSetting<>("targets", "cobalmoon.ring.targets", Targets.BOTH,
            t -> "cobalmoon.ring.targets." + t.name().toLowerCase(Locale.ROOT)));
    final NumberSetting thickness = setting(new NumberSetting("thickness", "cobalmoon.hitbox.thickness", 2, 1, 10, 0.5));
    final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.ring.color", DefaultTokens.ACCENT));
    final BooleanSetting rainbow = setting(new BooleanSetting("rainbow", "cobalmoon.setting.rgb", false));
    final NumberSetting rainbowSpeed = setting(new NumberSetting("rainbow_speed", "cobalmoon.setting.rgb_speed", 6, 1, 20, 0.5));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.glint.opacity", 1, 0.05, 1, 0.05));
    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.hitbox.style", Style.OUTLINE,
            s -> "cobalmoon.hitbox.style." + s.name().toLowerCase(Locale.ROOT)));
    final ColorSetting fillColor = setting(new ColorSetting("fill_color", "cobalmoon.hitbox.fill_color", (0x40 << 24) | (DefaultTokens.ACCENT & 0xFFFFFF)));
    /** Farther than this nothing is drawn (it also keeps crowded places cheap). */
    final NumberSetting distance = setting(new NumberSetting("max_distance", "cobalmoon.hitbox.max_distance", 64, 8, 128, 4));
    final BooleanSetting fade = setting(new BooleanSetting("fade", "cobalmoon.hitbox.fade", false));
    final BooleanSetting teamColor = setting(new BooleanSetting("team_color", "cobalmoon.hitbox.team_color", false));
    final BooleanSetting separateMobs = setting(new BooleanSetting("separate_mobs", "cobalmoon.hitbox.separate_mobs", false));
    final ColorSetting mobColor = setting(new ColorSetting("mob_color", "cobalmoon.hitbox.mob_color", 0xFFFF8A5B));
    final BooleanSetting tracers = setting(new BooleanSetting("tracers", "cobalmoon.hitbox.tracers", false));
    final EnumSetting<TracerOrigin> tracerOrigin = setting(new EnumSetting<>("tracer_origin", "cobalmoon.hitbox.tracer_origin",
            TracerOrigin.CROSSHAIR, o -> "cobalmoon.hitbox.tracer_origin." + o.name().toLowerCase(Locale.ROOT)));

    /** Line of sight per entity, worked out once per game tick (a ray each), not every frame. */
    private final java.util.HashMap<Integer, Boolean> sight = new java.util.HashMap<>();
    private long sightTick = Long.MIN_VALUE;
    private final double[] axes = new double[6];

    private static volatile Hitbox instance;
    private static long drawn;

    public Hitbox() {
        super("hitbox", "cobalmoon.module.hitbox", "cobalmoon.module.hitbox.desc", Category.VISUAL);
        rainbow.onChange(v -> refreshHidden());
        style.onChange(v -> refreshHidden());
        separateMobs.onChange(v -> refreshHidden());
        targets.onChange(v -> refreshHidden());
        tracers.onChange(v -> refreshHidden());
        refreshHidden();
        instance = this;
    }

    private void refreshHidden() {
        rainbowSpeed.setHidden(!rainbow.get());
        fillColor.setHidden(!drawsFill());
        thickness.setHidden(!drawsOutline() && !tracers.get());
        tracerOrigin.setHidden(!tracers.get());
        teamColor.setHidden(targets.get() == Targets.MOBS);
        separateMobs.setHidden(targets.get() != Targets.BOTH);
        mobColor.setHidden(targets.get() == Targets.PLAYERS || (targets.get() == Targets.BOTH && !separateMobs.get()));
    }

    public boolean drawsOutline() { return style.get() != Style.FILLED; }

    public boolean drawsFill() { return style.get() != Style.OUTLINE; }

    /** Whether anything goes into the line buffer: box outlines or the lines to what you see. */
    public boolean drawsLines() { return drawsOutline() || tracers.get(); }

    /**
     * Whether a point (relative to the camera) is inside the view: in front of it and within the field of view. The
     * camera's forward and up directions are unit vectors, {@code tanV} and {@code tanH} the tangents of half the
     * vertical and horizontal field of view. Tested.
     */
    public static boolean onScreen(double x, double y, double z, double[] axes, double tanV, double tanH) {
        double fx = axes[0], fy = axes[1], fz = axes[2], ux = axes[3], uy = axes[4], uz = axes[5];
        double rx = fy * uz - fz * uy, ry = fz * ux - fx * uz, rz = fx * uy - fy * ux; // right = forward x up
        double depth = x * fx + y * fy + z * fz;
        if (depth <= 0.05) return false;
        double side = x * rx + y * ry + z * rz, height = x * ux + y * uy + z * uz;
        return Math.abs(side) <= depth * tanH && Math.abs(height) <= depth * tanV;
    }

    private boolean inSight(LocalPlayer me, Entity e, long tick) {
        if (tick != sightTick) {
            sight.clear();
            sightTick = tick;
        }
        return sight.computeIfAbsent(e.getId(), id -> me.hasLineOfSight(e));
    }

    public ColorSetting fillColorSetting() { return fillColor; }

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
        return argb(seed, now, color.get(), 1f);
    }

    /** The fill colour (ARGB) for an entity, as {@link #argb(int, long)} does for the outline. */
    public int fillArgb(int seed, long now) {
        return argb(seed, now, fillColor.get(), 1f);
    }

    /**
     * A colour: {@code base} with its alpha, its hue replaced by the rainbow when that is on, then scaled by the opacity
     * and by {@code fadeBy}. Tested.
     */
    int argb(int seed, long now, int base, float fadeBy) {
        int rgb = base & 0xFFFFFF;
        if (rainbow.get()) rgb = Rainbow.rgb(Rainbow.hue(now, rainbowSpeed.get().floatValue(), (seed & 0xFF) / 255.0), 0.75f, 1f) & 0xFFFFFF;
        float a = Math.max(0f, Math.min(1f, opacity.get().floatValue())) * ((base >>> 24) / 255f) * Math.max(0f, Math.min(1f, fadeBy));
        return (Math.round(a * 255) << 24) | rgb;
    }

    /**
     * The colour before opacity: the outline or fill colour, a mob's own colour when chosen, a player's team colour when
     * chosen and the player is in a team (the fill keeps its own alpha). Tested.
     */
    public int baseColor(boolean isPlayer, Integer team, boolean fill) {
        int base = fill ? fillColor.get() : color.get();
        if (!isPlayer) {
            boolean own = targets.get() == Targets.MOBS || separateMobs.get();
            if (own) base = fill ? (base & 0xFF000000) | (mobColor.get() & 0xFFFFFF) : mobColor.get();
        } else if (teamColor.get() && team != null) {
            base = (base & 0xFF000000) | (team & 0xFFFFFF);
        }
        return base;
    }

    private int baseColor(Entity e, boolean fill) {
        return baseColor(e instanceof Player, e.getTeam() != null ? e.getTeamColor() : null, fill);
    }

    /** How visible a box is at {@code dist}: full, then down to a quarter over the last third of the range. Tested. */
    public static float fadeAt(double dist, double max, boolean fade) {
        if (!fade || max <= 0) return 1f;
        double start = max * 2 / 3;
        if (dist <= start) return 1f;
        return (float) Math.max(0.25, 1 - 0.75 * (dist - start) / (max - start));
    }

    public double maxDistance() { return distance.get(); }

    public float thickness() { return thickness.get().floatValue(); }

    /** Draws every outline, relative to the camera at {@code cam}, into a line buffer. */
    public void drawLines(PoseStack.Pose pose, VertexConsumer lines, Vec3 cam, boolean firstPerson) {
        Minecraft mc = Minecraft.getInstance();
        float width = thickness() * Math.max(1f, mc.getWindow().getHeight() / 1080f);
        long now = System.nanoTime();
        boolean outline = drawsOutline(), lineTo = tracers.get() && mc.player != null && mc.level != null;
        // the view, for "on screen", and where the lines start (just in front of the camera)
        double tanV = Math.tan(Math.toRadians(mc.options.fov().get() / 2.0));
        double tanH = tanV * mc.getWindow().getWidth() / Math.max(1.0, mc.getWindow().getHeight());
        double ox = 0, oy = 0, oz = 0;
        if (lineTo) {
            dev.cobalmoon.core.compat.Platform.cameraAxes(axes);
            double ahead = 1.0, down = tracerOrigin.get() == TracerOrigin.BOTTOM ? tanV * 0.9 : 0;
            ox = axes[0] * ahead - axes[3] * down;
            oy = axes[1] * ahead - axes[4] * down;
            oz = axes[2] * ahead - axes[5] * down;
        }
        long tick = lineTo ? mc.level.getGameTime() : 0;
        float sx = (float) ox, sy = (float) oy, sz = (float) oz;
        each(cam, firstPerson, (e, b, dist) -> {
            int argb = argb(e.getId() * 37, now, baseColor(e, false), fadeAt(dist, maxDistance(), fade.get()));
            if (outline) {
                box(pose, lines, b, argb, width);
                drawn++;
            }
            if (!lineTo || e == mc.player) return;
            double cx = (b.minX + b.maxX) / 2, cy = (b.minY + b.maxY) / 2, cz = (b.minZ + b.maxZ) / 2;
            // only to what you see: on screen and nothing solid between your eyes and it
            if (!onScreen(cx, cy, cz, axes, tanV, tanH) || !inSight(mc.player, e, tick)) return;
            edge(pose, lines, sx, sy, sz, (float) cx, (float) cy, (float) cz, argb, width);
            tracersDrawn++;
        });
    }

    private static long tracersDrawn;

    /** Lines drawn so far (lets the game tests see them). */
    public static long tracersDrawn() { return tracersDrawn; }

    /** Draws every see-through fill into a quad buffer (depth-tested like the lines). */
    public void drawFills(PoseStack.Pose pose, VertexConsumer quads, Vec3 cam, boolean firstPerson) {
        long now = System.nanoTime();
        each(cam, firstPerson, (e, b, dist) -> {
            int argb = argb(e.getId() * 37, now, baseColor(e, true), fadeAt(dist, maxDistance(), fade.get()));
            if ((argb >>> 24) < 2) return;
            fill(pose, quads, b, argb);
            drawn++;
        });
    }

    private interface Visit { void at(Entity e, AABB box, double dist); }

    /** Every entity to draw, with its box where it is drawn this frame (between ticks), relative to the camera. */
    private void each(Vec3 cam, boolean firstPerson, Visit visit) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer me = mc.player;
        if (level == null || me == null) return;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double max = maxDistance(), max2 = max * max;
        for (Entity e : level.entitiesForRendering()) {
            double d2 = e.distanceToSqr(cam);
            if (d2 > max2 || !accepts(e, me, firstPerson)) continue;
            Vec3 shift = e.getPosition(pt).subtract(e.position());
            visit.at(e, e.getBoundingBox().move(shift).move(-cam.x, -cam.y, -cam.z), Math.sqrt(d2));
        }
    }

    /** The six faces of a box as quads, a hair larger than it so they never flicker against the entity. */
    static void fill(PoseStack.Pose pose, VertexConsumer q, AABB b, int argb) {
        float e = 0.002f;
        float a = (float) b.minX - e, y0 = (float) b.minY - e, c = (float) b.minZ - e;
        float d = (float) b.maxX + e, f = (float) b.maxY + e, g = (float) b.maxZ + e;
        quad(q, pose, argb, a, y0, c, d, y0, c, d, y0, g, a, y0, g); // bottom
        quad(q, pose, argb, a, f, c, a, f, g, d, f, g, d, f, c); // top
        quad(q, pose, argb, a, y0, c, a, f, c, d, f, c, d, y0, c); // north
        quad(q, pose, argb, a, y0, g, d, y0, g, d, f, g, a, f, g); // south
        quad(q, pose, argb, a, y0, c, a, y0, g, a, f, g, a, f, c); // west
        quad(q, pose, argb, d, y0, c, d, f, c, d, f, g, d, y0, g); // east
    }

    private static void quad(VertexConsumer q, PoseStack.Pose p, int argb, float... v) {
        for (int i = 0; i < 12; i += 3) q.addVertex(p, v[i], v[i + 1], v[i + 2]).setColor(argb);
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
