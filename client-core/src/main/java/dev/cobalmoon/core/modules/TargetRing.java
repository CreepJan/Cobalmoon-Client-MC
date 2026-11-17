/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.render.Rainbow;
import dev.cobalmoon.core.targetring.RingShapes;
import dev.cobalmoon.core.targetring.RingShapes.Geometry;
import dev.cobalmoon.core.targetring.RingShapes.Quad;
import dev.cobalmoon.core.targetring.RingShapes.Shape;
import dev.cobalmoon.core.targetring.ShapeEditor;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Target Ring: while your crosshair is on a player or mob you can see, a shape spins around its feet (a
 * preset or your own drawing), with an optional inside fill and plasma pillars. Drawing only: what you target,
 * reach, hits and what is sent to the server never change; it is drawn with the depth test on, so walls hide
 * it like any other geometry. The version hooks call {@link #draw} from the world render.
 */
public final class TargetRing extends Module {
    public enum Targets { PLAYERS, MOBS, BOTH }

    public enum Spin { CLOCKWISE, COUNTER_CLOCKWISE }

    /** Where the symbol goes: flat on the ground at the feet, or standing on the body facing you. */
    public enum Placement { GROUND, BODY }

    // General
    final EnumSetting<Targets> targets;
    final EnumSetting<Shape> shape;
    final EnumSetting<Placement> placement;
    // Look
    final ColorSetting color;
    final BooleanSetting rainbow;
    final NumberSetting rainbowSpeed, opacity, radius, thickness, repetitions, spinSpeed;
    final BooleanSetting smooth;
    final EnumSetting<Spin> spin;
    // Fill
    final BooleanSetting fill;
    final ColorSetting fillColor;
    final NumberSetting fillOpacity;
    // Plasma pillars
    final BooleanSetting pillars;
    final ColorSetting pillarColor;
    final NumberSetting pillarCount, pillarHeight, pillarWidth, pillarOpacity, pillarPulse;
    // Stored as text
    final StringSetting customShape, presets;

    private final ShapeEditor editor = new ShapeEditor();
    private Geometry geometry;
    private static volatile TargetRing instance;
    private static long drawn;

    public TargetRing() {
        super("target_ring", "cobalmoon.module.target_ring", "cobalmoon.module.target_ring.desc", Category.VISUAL);
        setting(new InfoSetting("general_title", () -> Tr.of("cobalmoon.attack.general")));
        targets = setting(new EnumSetting<>("targets", "cobalmoon.ring.targets", Targets.BOTH,
                t -> "cobalmoon.ring.targets." + t.name().toLowerCase(Locale.ROOT)));
        shape = setting(new EnumSetting<>("shape", "cobalmoon.ring.shape", Shape.CIRCLE,
                s -> "cobalmoon.ring.shape." + s.name().toLowerCase(Locale.ROOT)));
        placement = setting(new EnumSetting<>("placement", "cobalmoon.ring.placement", Placement.GROUND,
                p -> "cobalmoon.ring.placement." + p.name().toLowerCase(Locale.ROOT)));
        setting(new InfoSetting("look_title", () -> Tr.of("cobalmoon.attack.appearance")));
        color = setting(new ColorSetting("color", "cobalmoon.ring.color", DefaultTokens.ACCENT));
        rainbow = setting(new BooleanSetting("rainbow", "cobalmoon.setting.rgb", false));
        rainbowSpeed = setting(new NumberSetting("rainbow_speed", "cobalmoon.setting.rgb_speed", 6, 1, 20, 0.5));
        opacity = setting(new NumberSetting("opacity", "cobalmoon.glint.opacity", 0.9, 0.05, 1, 0.05));
        radius = setting(new NumberSetting("radius", "cobalmoon.ring.radius", 0.75, 0.3, 2.5, 0.05));
        thickness = setting(new NumberSetting("thickness", "cobalmoon.ring.thickness", 0.1, 0.02, 0.35, 0.01));
        smooth = setting(new BooleanSetting("smooth", "cobalmoon.ring.smooth", true));
        repetitions = setting(new NumberSetting("repetitions", "cobalmoon.ring.repetitions", 1, 1, 5, 1));
        spinSpeed = setting(new NumberSetting("spin_speed", "cobalmoon.ring.spin_speed", 60, 0, 360, 5));
        spin = setting(new EnumSetting<>("spin", "cobalmoon.ring.spin", Spin.CLOCKWISE,
                s -> "cobalmoon.ring.spin." + s.name().toLowerCase(Locale.ROOT)));
        setting(new InfoSetting("fill_title", () -> Tr.of("cobalmoon.ring.fill_title")));
        fill = setting(new BooleanSetting("fill", "cobalmoon.ring.fill", false));
        fillColor = setting(new ColorSetting("fill_color", "cobalmoon.ring.fill_color", DefaultTokens.ACCENT));
        fillOpacity = setting(new NumberSetting("fill_opacity", "cobalmoon.ring.fill_opacity", 0.25, 0.05, 1, 0.05));
        setting(new InfoSetting("pillars_title", () -> Tr.of("cobalmoon.ring.pillars_title")));
        pillars = setting(new BooleanSetting("pillars", "cobalmoon.ring.pillars", false));
        pillarColor = setting(new ColorSetting("pillar_color", "cobalmoon.ring.pillar_color", 0xFF9DB6FF));
        pillarCount = setting(new NumberSetting("pillar_count", "cobalmoon.ring.pillar_count", 4, 2, 12, 1));
        pillarHeight = setting(new NumberSetting("pillar_height", "cobalmoon.ring.pillar_height", 1, 0.2, 1.5, 0.05));
        pillarWidth = setting(new NumberSetting("pillar_width", "cobalmoon.ring.pillar_width", 0.08, 0.02, 0.3, 0.01));
        pillarOpacity = setting(new NumberSetting("pillar_opacity", "cobalmoon.ring.pillar_opacity", 0.55, 0.05, 1, 0.05));
        pillarPulse = setting(new NumberSetting("pillar_pulse", "cobalmoon.ring.pillar_pulse", 1, 0, 3, 0.1));
        customShape = setting(new StringSetting("custom_shape", "cobalmoon.ring.shape.custom", editor.encode(), 4_000));
        presets = setting(new StringSetting("presets", "cobalmoon.ring.presets", "[]", 50_000));
        customShape.setHidden(true);
        smooth.setHidden(true); // shown with the shape editor, as "Rounded"
        presets.setHidden(true);

        // the geometry is rebuilt only when something it depends on changes
        shape.onChange(v -> geometry = null);
        thickness.onChange(v -> geometry = null);
        smooth.onChange(v -> geometry = null);
        customShape.onChange(v -> {
            if (!v.equals(editor.encode())) editor.decode(v);
            geometry = null;
        });
        rainbow.onChange(v -> refreshHidden());
        fill.onChange(v -> refreshHidden());
        pillars.onChange(v -> refreshHidden());
        shape.onChange(v -> refreshHidden());
        refreshHidden();
        instance = this;
    }

    private void refreshHidden() {
        rainbowSpeed.setHidden(!rainbow.get());
        color.setHidden(rainbow.get());
        thickness.setHidden(shape.get() == Shape.CUSTOM); // the drawing has its own brush sizes
        fillColor.setHidden(!fill.get() || rainbow.get());
        fillOpacity.setHidden(!fill.get());
        for (Setting<?> s : List.of(pillarColor, pillarCount, pillarHeight, pillarWidth, pillarOpacity, pillarPulse)) {
            s.setHidden(!pillars.get());
        }
        pillarColor.setHidden(!pillars.get() || rainbow.get());
    }

    public static TargetRing module() { return instance; }

    public static long drawn() { return drawn; }

    public Shape shape() { return shape.get(); }

    public ColorSetting colorSetting() { return color; }

    public BooleanSetting smoothSetting() { return smooth; }

    public ShapeEditor editor() { return editor; }

    /** After a stroke, undo, redo or clear in the editor: store the drawing (saved with the profile). */
    public void editorChanged() {
        customShape.set(editor.encode());
        geometry = null;
    }

    /** The current shape as quads (cached). */
    public Geometry geometry() {
        Geometry g = geometry;
        if (g == null) {
            g = shape.get() == Shape.CUSTOM ? RingShapes.custom(editor.grid(), smooth.get())
                    : RingShapes.preset(shape.get(), thickness.get().floatValue(), smooth.get());
            geometry = g;
        }
        return g;
    }

    // ---- what to draw around --------------------------------------------------------------------------

    /** The entity under the crosshair, if it is one we ring: alive, visible to you, and of the chosen kind. */
    public Entity target() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !(mc.hitResult instanceof EntityHitResult hit)) return null;
        Entity e = hit.getEntity();
        return accepts(e, p) ? e : null;
    }

    boolean accepts(Entity e, Player viewer) {
        if (!(e instanceof LivingEntity living) || e instanceof ArmorStand || !living.isAlive()) return false;
        if (e.isInvisibleTo(viewer)) return false;
        boolean player = e instanceof Player;
        return switch (targets.get()) {
            case PLAYERS -> player;
            case MOBS -> !player;
            case BOTH -> true;
        };
    }

    // ---- drawing ----------------------------------------------------------------------------------------

    private Entity last;
    private float fade;
    private long lastFrame;

    /**
     * Draws around the target (fading in and out over a fifth of a second). {@code cam} is the camera
     * position; the vertices are relative to it. Uses a position+colour quad buffer (debug quads).
     */
    public void draw(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        Entity target = target();
        if (target != null) last = target;
        fade = Math.max(0f, Math.min(1f, fade + (target != null ? dt : -dt) * 5f));
        Entity e = last;
        if (e == null || fade <= 0f || e.isRemoved()) {
            if (fade <= 0f) last = null;
            return;
        }
        float pt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 pos = e.getPosition(pt);
        float r = (float) (radius.get() * Math.max(0.6, e.getBbWidth()) / 0.6);
        float angle = angle(now);
        float h = e.getBbHeight();
        int reps = repetitions.intValue();
        Geometry g = geometry();
        float a = opacity.get().floatValue() * fade;
        float ox = (float) (pos.x - cam.x), oy = (float) (pos.y - cam.y), oz = (float) (pos.z - cam.z);
        if (placement.get() == Placement.BODY) {
            // standing on the body's centre, turned to the camera (around the vertical axis only, so it stays
            // upright), a little in front of the model so the body does not swallow it
            float cy = oy + h * 0.5f;
            float tx = -ox, tz = -oz, len = (float) Math.sqrt(tx * tx + tz * tz);
            if (len < 1e-4f) { tx = 0; tz = 1; len = 1; }
            tx /= len;
            tz /= len;
            float push = e.getBbWidth() * 0.55f + 0.02f;
            float[] o = {ox + tx * push, cy, oz + tz * push};
            float[] right = {tz, 0, -tx}, down = {0, -1, 0}; // the viewer's right, and down the screen
            float rb = r * 0.8f;
            for (int i = 0; i < reps; i++) {
                float rot = angle + (float) (Math.PI * i / Math.max(1, reps));
                float[] oi = {o[0] + tx * 0.01f * i, o[1], o[2] + tz * 0.01f * i}; // copies just in front of each other
                if (fill.get()) quads(pose, vc, g.fill(), oi, right, down, rb, rot, fillColor.get(), fillOpacity.get().floatValue() * fade, now);
                quads(pose, vc, g.stroke(), oi, right, down, rb, rot, color.get(), a, now);
            }
        } else {
            float[] ax = {1, 0, 0}, az = {0, 0, 1};
            for (int i = 0; i < reps; i++) {
                float[] oi = {ox, oy + 0.03f + (reps == 1 ? 0f : h * 0.85f * i / (reps - 1)), oz};
                float rot = angle + (float) (Math.PI * i / Math.max(1, reps)); // each copy a little turned
                if (fill.get()) quads(pose, vc, g.fill(), oi, ax, az, r, rot, fillColor.get(), fillOpacity.get().floatValue() * fade, now);
                quads(pose, vc, g.stroke(), oi, ax, az, r, rot, color.get(), a, now);
            }
        }
        if (pillars.get()) pillars(pose, vc, ox, oy, oz, r, h, angle, now);
        drawn++;
    }

    /** The spin angle now (radians). */
    float angle(long nanos) {
        double turn = spinSpeed.get() * (nanos / 1e9) % 360.0;
        return (float) Math.toRadians(spin.get() == Spin.CLOCKWISE ? turn : -turn);
    }

    /**
     * Emits the shape's quads: unit point (u, v), turned by {@code rot}, lands at origin + A·x·r + B·y·r. The
     * axes are the ground plane (feet) or the camera-facing plane (body).
     */
    private void quads(PoseStack.Pose pose, VertexConsumer vc, List<Quad> quads, float[] o, float[] ax, float[] bx,
                       float r, float rot, int base, float alpha, long now) {
        float cos = (float) Math.cos(rot), sin = (float) Math.sin(rot);
        for (Quad q : quads) {
            int argb = colour(base, (q.x0() + q.x1()) / 2, (q.y0() + q.y1()) / 2, now, alpha * q.alpha());
            if ((argb >>> 24) == 0) continue;
            vertex(pose, vc, q.x0(), q.y0(), o, ax, bx, r, cos, sin, argb);
            vertex(pose, vc, q.x0(), q.y1(), o, ax, bx, r, cos, sin, argb);
            vertex(pose, vc, q.x1(), q.y1(), o, ax, bx, r, cos, sin, argb);
            vertex(pose, vc, q.x1(), q.y0(), o, ax, bx, r, cos, sin, argb);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vc, float u, float v, float[] o, float[] ax, float[] bx,
                               float r, float cos, float sin, int argb) {
        float x = (u * cos - v * sin) * r, y = (u * sin + v * cos) * r;
        vc.addVertex(pose, o[0] + ax[0] * x + bx[0] * y, o[1] + ax[1] * x + bx[1] * y, o[2] + ax[2] * x + bx[2] * y).setColor(argb);
    }

    /** The colour of a point of the ring: the chosen one, or the rainbow flowing around the ring. */
    int colour(int base, float u, float v, long now, float alpha) {
        int rgb = base & 0xFFFFFF;
        if (rainbow.get()) {
            float around = (float) ((Math.atan2(v, u) / (Math.PI * 2)) + 0.5);
            float hue = Rainbow.hue(now, rainbowSpeed.get().floatValue(), around);
            rgb = Rainbow.rgb(hue, 0.75f, 1f) & 0xFFFFFF;
        }
        float a = Math.max(0f, Math.min(1f, alpha)) * ((base >>> 24) / 255f);
        return (Math.round(a * 255) << 24) | rgb;
    }

    /** Glowing pillars standing on the ring, fading upwards and pulsing. */
    private void pillars(PoseStack.Pose pose, VertexConsumer vc, float ox, float oy, float oz, float r, float h, float angle, long now) {
        int n = pillarCount.intValue();
        float w = pillarWidth.get().floatValue() / 2f;
        float pulse = (float) (0.75 + 0.25 * Math.sin(now / 1e9 * Math.PI * 2 * pillarPulse.get()));
        float top = h * pillarHeight.get().floatValue() * (pillarPulse.get() > 0 ? pulse : 1f);
        float a = pillarOpacity.get().floatValue() * fade;
        for (int i = 0; i < n; i++) {
            double t = angle + Math.PI * 2 * i / n;
            float cx = ox + (float) Math.cos(t) * r * 0.88f, cz = oz + (float) Math.sin(t) * r * 0.88f;
            int bottom = colour(pillarColor.get(), (float) Math.cos(t), (float) Math.sin(t), now, a);
            int tip = bottom & 0x00FFFFFF; // fades out at the top
            // two crossed planes, so it looks solid from every side
            for (int k = 0; k < 2; k++) {
                float dx = k == 0 ? w : 0, dz = k == 0 ? 0 : w;
                vc.addVertex(pose, cx - dx, oy, cz - dz).setColor(bottom);
                vc.addVertex(pose, cx - dx, oy + top, cz - dz).setColor(tip);
                vc.addVertex(pose, cx + dx, oy + top, cz + dz).setColor(tip);
                vc.addVertex(pose, cx + dx, oy, cz + dz).setColor(bottom);
            }
        }
    }

    // ---- menu preview ----------------------------------------------------------------------------------

    /** A quad of the preview with its final colour. */
    public record PreviewQuad(float x0, float y0, float x1, float y1, int argb) {}

    /** One ring copy: its height on the body (0 = feet, 1 = head), its rotation and quads. */
    public record PreviewLayer(float height, float cos, float sin, List<PreviewQuad> quads) {}

    /** A pillar: position on the unit ring, width (unit), height (body heights) and colour at its foot. */
    public record PreviewPillar(float x, float z, float width, float height, int argb) {}

    public record Preview(List<PreviewLayer> layers, List<PreviewPillar> pillars, boolean body) {}

    /** What the menu preview draws, with the same shape, colours, spin and effects as in game. */
    public Preview preview(long now) {
        Geometry g = geometry();
        float angle = angle(now);
        int reps = Math.min(3, repetitions.intValue()); // the preview stays light
        List<PreviewLayer> layers = new ArrayList<>();
        for (int i = 0; i < reps; i++) {
            float rot = angle + (float) (Math.PI * i / Math.max(1, repetitions.intValue()));
            float height = reps == 1 ? 0f : 0.85f * i / (reps - 1);
            List<PreviewQuad> qs = new ArrayList<>();
            if (fill.get()) addPreview(qs, g.fill(), fillColor.get(), fillOpacity.get().floatValue(), now);
            addPreview(qs, g.stroke(), color.get(), opacity.get().floatValue(), now);
            layers.add(new PreviewLayer(height, (float) Math.cos(rot), (float) Math.sin(rot), qs));
        }
        List<PreviewPillar> ps = new ArrayList<>();
        if (pillars.get()) {
            int n = pillarCount.intValue();
            float pulse = (float) (0.75 + 0.25 * Math.sin(now / 1e9 * Math.PI * 2 * pillarPulse.get()));
            float top = pillarHeight.get().floatValue() * (pillarPulse.get() > 0 ? pulse : 1f);
            for (int i = 0; i < n; i++) {
                double t = angle + Math.PI * 2 * i / n;
                float x = (float) Math.cos(t) * 0.88f, z = (float) Math.sin(t) * 0.88f;
                ps.add(new PreviewPillar(x, z, pillarWidth.get().floatValue(), top,
                        colour(pillarColor.get(), x, z, now, pillarOpacity.get().floatValue())));
            }
        }
        return new Preview(layers, ps, placement.get() == Placement.BODY);
    }

    private void addPreview(List<PreviewQuad> out, List<Quad> quads, int base, float alpha, long now) {
        for (Quad q : quads) {
            int argb = colour(base, (q.x0() + q.x1()) / 2, (q.y0() + q.y1()) / 2, now, alpha * q.alpha());
            if ((argb >>> 24) != 0) out.add(new PreviewQuad(q.x0(), q.y0(), q.x1(), q.y1(), argb));
        }
    }

    // ---- presets ----------------------------------------------------------------------------------------

    /** The saved presets' names, in order. */
    public List<String> presetNames() {
        List<String> out = new ArrayList<>();
        for (JsonElement e : presetArray()) out.add(e.getAsJsonObject().get("name").getAsString());
        return out;
    }

    /** Saves every setting (except the preset list itself) under a new name; returns the name. */
    public String savePreset() {
        JsonArray all = presetArray();
        String name = Tr.of("cobalmoon.ring.preset_name", all.size() + 1);
        JsonObject values = new JsonObject();
        for (Setting<?> s : settings()) {
            if (s == presets || s instanceof InfoSetting) continue;
            Object v = s.toJson();
            if (v instanceof Boolean b) values.add(s.key(), new JsonPrimitive(b));
            else if (v instanceof Number n) values.add(s.key(), new JsonPrimitive(n));
            else if (v != null) values.add(s.key(), new JsonPrimitive(v.toString()));
        }
        JsonObject p = new JsonObject();
        p.addProperty("name", name);
        p.add("values", values);
        all.add(p);
        presets.set(all.toString());
        return name;
    }

    public void applyPreset(int index) {
        JsonArray all = presetArray();
        if (index < 0 || index >= all.size()) return;
        JsonObject values = all.get(index).getAsJsonObject().getAsJsonObject("values");
        for (Setting<?> s : settings()) {
            if (s == presets || !values.has(s.key())) continue;
            JsonPrimitive v = values.getAsJsonPrimitive(s.key());
            s.fromJson(v.isBoolean() ? v.getAsBoolean() : v.isNumber() ? v.getAsNumber() : v.getAsString());
        }
    }

    public void deletePreset(int index) {
        JsonArray all = presetArray();
        if (index < 0 || index >= all.size()) return;
        all.remove(index);
        presets.set(all.toString());
    }

    private JsonArray presetArray() {
        try {
            JsonElement e = JsonParser.parseString(presets.get());
            return e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
        } catch (RuntimeException ex) {
            return new JsonArray();
        }
    }
}
