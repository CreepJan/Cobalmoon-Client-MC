/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.modules.SwingAnimations.ItemKind;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Where and how held items appear in first person: position, rotation, scale, stretch and the object's own
 * perspective, per hand, optionally per item type. Only the local first-person drawing changes (the version
 * mixins call {@link #apply} right before the item is drawn); reach, damage, interactions, other players
 * and the world's field of view are untouched.
 */
public final class ViewModel extends Module {
    /** One hand's transform. Every value is clamped to a safe range when set or loaded. */
    public static final class Transform {
        /** Position on screen axes (blocks): x right, y up, z away from you. */
        public float x, y, z;
        /** Rotation around the item's own axes, degrees (-180..180). */
        public float rotX, rotY, rotZ;
        /** Uniform size, then per-axis size of the item itself. */
        public float scale = 1f, scaleX = 1f, scaleY = 1f, scaleZ = 1f;
        /** Stretch along the screen's axes (changes the proportions as seen). */
        public float stretchX = 1f, stretchY = 1f, stretchZ = 1f;
        /** The object's own field of view (degrees, 70 = vanilla): lower looks flatter and farther, higher closer. */
        public float fov = 70f;
        /** Moves the item along your line of sight to it, keeping its screen position (blocks, + = farther). */
        public float depth;

        public static final float POS = 10f, SCALE_MIN = 0.02f, SCALE_MAX = 10f, FOV_MIN = 10f, FOV_MAX = 160f, DEPTH = 4f;

        public boolean isDefault() { return equals(new Transform()); }

        public Transform copy() {
            Transform t = new Transform();
            t.copyFrom(this);
            return t;
        }

        public void copyFrom(Transform o) {
            x = o.x; y = o.y; z = o.z;
            rotX = o.rotX; rotY = o.rotY; rotZ = o.rotZ;
            scale = o.scale; scaleX = o.scaleX; scaleY = o.scaleY; scaleZ = o.scaleZ;
            stretchX = o.stretchX; stretchY = o.stretchY; stretchZ = o.stretchZ;
            fov = o.fov; depth = o.depth;
        }

        /** The same look for the other hand: positions and turns mirrored left-right. */
        public Transform mirrored() {
            Transform t = copy();
            t.x = -x;
            t.rotY = -rotY;
            t.rotZ = -rotZ;
            return t;
        }

        public void clamp() {
            x = clampF(x, -POS, POS); y = clampF(y, -POS, POS); z = clampF(z, -POS, POS);
            rotX = wrap(rotX); rotY = wrap(rotY); rotZ = wrap(rotZ);
            scale = clampF(scale, SCALE_MIN, SCALE_MAX);
            scaleX = clampF(scaleX, SCALE_MIN, SCALE_MAX); scaleY = clampF(scaleY, SCALE_MIN, SCALE_MAX); scaleZ = clampF(scaleZ, SCALE_MIN, SCALE_MAX);
            stretchX = clampF(stretchX, SCALE_MIN, SCALE_MAX); stretchY = clampF(stretchY, SCALE_MIN, SCALE_MAX); stretchZ = clampF(stretchZ, SCALE_MIN, SCALE_MAX);
            fov = clampF(fov, FOV_MIN, FOV_MAX);
            depth = clampF(depth, -DEPTH, DEPTH);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Transform t && x == t.x && y == t.y && z == t.z && rotX == t.rotX && rotY == t.rotY && rotZ == t.rotZ
                    && scale == t.scale && scaleX == t.scaleX && scaleY == t.scaleY && scaleZ == t.scaleZ
                    && stretchX == t.stretchX && stretchY == t.stretchY && stretchZ == t.stretchZ && fov == t.fov && depth == t.depth;
        }

        @Override public int hashCode() { return Float.hashCode(x + 3 * y + 7 * z + rotX + scale + fov); }

        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("x", x); m.put("y", y); m.put("z", z);
            m.put("rotX", rotX); m.put("rotY", rotY); m.put("rotZ", rotZ);
            m.put("scale", scale); m.put("scaleX", scaleX); m.put("scaleY", scaleY); m.put("scaleZ", scaleZ);
            m.put("stretchX", stretchX); m.put("stretchY", stretchY); m.put("stretchZ", stretchZ);
            m.put("fov", fov); m.put("depth", depth);
            return m;
        }

        static Transform fromJson(Object o) {
            Transform t = new Transform();
            if (!(o instanceof Map<?, ?> m)) return t;
            t.x = num(m, "x", 0); t.y = num(m, "y", 0); t.z = num(m, "z", 0);
            t.rotX = num(m, "rotX", 0); t.rotY = num(m, "rotY", 0); t.rotZ = num(m, "rotZ", 0);
            t.scale = num(m, "scale", 1); t.scaleX = num(m, "scaleX", 1); t.scaleY = num(m, "scaleY", 1); t.scaleZ = num(m, "scaleZ", 1);
            t.stretchX = num(m, "stretchX", 1); t.stretchY = num(m, "stretchY", 1); t.stretchZ = num(m, "stretchZ", 1);
            t.fov = num(m, "fov", 70); t.depth = num(m, "depth", 0);
            t.clamp();
            return t;
        }
    }

    /** How the off hand follows the main hand. */
    public enum Link { INDEPENDENT, MIRROR, SAME }

    /** One set of both hands' transforms (the general one, or an item type's own). */
    public static final class Hands {
        public final Transform main = new Transform(), off = new Transform();
        /** For item types: whether this type uses its own transforms instead of the general ones. */
        public boolean enabled;
    }

    public static final class State {
        public Link link = Link.MIRROR;
        public final Hands general = new Hands();
        public final EnumMap<ItemKind, Hands> kinds = new EnumMap<>(ItemKind.class);

        public State() {
            for (ItemKind k : ItemKind.values()) if (k != ItemKind.OTHER) kinds.put(k, new Hands());
        }

        /** The transforms an item of {@code kind} uses (its type's own if enabled, else the general ones). */
        public Hands handsFor(ItemKind kind) {
            Hands h = kinds.get(kind);
            return h != null && h.enabled ? h : general;
        }

        /** The transform for a hand, after the link (mirror or same as the main hand). */
        public Transform resolve(Hands h, InteractionHand hand) {
            if (hand == InteractionHand.MAIN_HAND) return h.main;
            return switch (link) {
                case INDEPENDENT -> h.off;
                case MIRROR -> h.main.mirrored();
                case SAME -> h.main;
            };
        }

        public String toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("link", link.name());
            m.put("general", hands(general));
            Map<String, Object> k = new LinkedHashMap<>();
            for (var e : kinds.entrySet()) k.put(e.getKey().name().toLowerCase(Locale.ROOT), hands(e.getValue()));
            m.put("kinds", k);
            return GSON.toJson(m);
        }

        private static Map<String, Object> hands(Hands h) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enabled", h.enabled);
            m.put("main", h.main.toJson());
            m.put("off", h.off.toJson());
            return m;
        }

        public static State fromJson(String json) {
            State s = new State();
            if (json == null || json.isBlank()) return s;
            Map<?, ?> m;
            try {
                m = GSON.fromJson(json, Map.class);
            } catch (JsonSyntaxException e) {
                return s;
            }
            if (m == null) return s;
            if (m.get("link") instanceof String l) for (Link v : Link.values()) if (v.name().equals(l)) s.link = v;
            readHands(m.get("general"), s.general);
            if (m.get("kinds") instanceof Map<?, ?> km) {
                for (var e : s.kinds.entrySet()) readHands(km.get(e.getKey().name().toLowerCase(Locale.ROOT)), e.getValue());
            }
            return s;
        }

        private static void readHands(Object o, Hands h) {
            if (!(o instanceof Map<?, ?> m)) return;
            if (m.get("enabled") instanceof Boolean b) h.enabled = b;
            h.main.copyFrom(Transform.fromJson(m.get("main")));
            h.off.copyFrom(Transform.fromJson(m.get("off")));
        }
    }

    private static final Gson GSON = new Gson();
    private static volatile ViewModel instance;

    private final StringSetting data = setting(new StringSetting("state", "cobalmoon.module.viewmodel", "", 50_000));
    private State state = new State();
    private boolean saving;
    private final Deque<String> undo = new ArrayDeque<>();
    private long lastCheckpoint;

    public ViewModel() {
        super("viewmodel", "cobalmoon.module.viewmodel", "cobalmoon.module.viewmodel.desc", Category.VISUAL);
        data.setHidden(true);
        data.onChange(json -> {
            if (!saving) state = State.fromJson(json);
        });
        instance = this;
    }

    public static ViewModel get() {
        ViewModel m = instance;
        return m != null && m.isEnabled() ? m : null;
    }

    public static ViewModel module() { return instance; }

    public State state() { return state; }

    /** Stores the state after an edit (applies at once; saved to disk with the config). */
    public void save() {
        saving = true;
        try {
            data.set(state.toJson());
        } finally {
            saving = false;
        }
    }

    /**
     * Remembers the state before an edit, for Undo. Edits closer than half a second (dragging a slider,
     * typing a number) share one step.
     */
    public void checkpoint() {
        long now = System.currentTimeMillis();
        String json = state.toJson();
        if (now - lastCheckpoint > 500 && (undo.isEmpty() || !undo.peek().equals(json))) {
            undo.push(json);
            while (undo.size() > 60) undo.removeLast();
        }
        lastCheckpoint = now;
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public void undo() {
        if (undo.isEmpty()) return;
        state = State.fromJson(undo.pop());
        lastCheckpoint = 0;
        save();
    }

    public void resetAll() {
        checkpoint();
        state = new State();
        save();
    }

    // ---- live preview with a sample item ------------------------------------------------------

    /** Sample items for the preview (null = the item you hold). */
    public enum Sample {
        HELD(null), SWORD(() -> Items.DIAMOND_SWORD), PICKAXE(() -> Items.DIAMOND_PICKAXE), BLOCK(() -> Items.GRASS_BLOCK),
        FOOD(() -> Items.GOLDEN_APPLE), BOW(() -> Items.BOW), SHIELD(() -> Items.SHIELD), TRIDENT(() -> Items.TRIDENT);

        /** Looked up only when the preview needs it (the item registry is not touched before that). */
        final java.util.function.Supplier<net.minecraft.world.item.Item> item;

        Sample(java.util.function.Supplier<net.minecraft.world.item.Item> item) { this.item = item; }

        public ItemStack stack() { return item == null ? ItemStack.EMPTY : new ItemStack(item.get()); }
    }

    private static volatile boolean previewing;
    private static volatile Sample sample; // null = the item you hold

    /** While the live preview is open, the main hand shows the chosen sample (drawing only). */
    public static void setPreview(boolean on, Sample s) {
        previewing = on;
        sample = s;
    }

    public static Sample sample() { return sample == null ? Sample.HELD : sample; }

    /** The item to draw in the main hand: the sample during the preview, otherwise the real one. */
    public static ItemStack drawnMainHand(ItemStack real) {
        Sample s = sample;
        if (!previewing || s == null || s == Sample.HELD) return real;
        return s.stack();
    }

    // ---- rendering ---------------------------------------------------------------------------------

    /**
     * Applies the transform of {@code hand} to the item pose, right before the item is drawn (after vanilla
     * placed it in the hand, before the swing animation). Positions, stretch, depth and perspective are in
     * screen space; rotation and scale turn and size the item itself.
     */
    public static void apply(PoseStack pose, InteractionHand hand, ItemStack stack) {
        ViewModel m = get();
        if (m == null) return;
        Transform t = m.state.resolve(m.state.handsFor(SwingAnimations.kindOf(stack)), hand);
        if (t.isDefault()) return;
        // Minecraft draws the hands with the inverse camera rotation in this pose and the camera rotation in the
        // global model-view matrix (they cancel out on screen). The screen-space parts must happen in real camera
        // space, so: go to camera space with the model-view, apply the transform there, and come back.
        Matrix4f mat = pose.last().pose();
        Matrix4f modelView = new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewStack());
        Matrix4f inCamera = new Matrix4f(modelView).mul(mat);
        compose(inCamera, t);
        Matrix4f back = modelView.invert(new Matrix4f());
        if (!back.isFinite()) back.identity();
        mat.set(back.mul(inCamera));
        Matrix3f normal = pose.last().normal();
        new Matrix4f(mat).normal(normal);
    }

    /** {@code mat} (item space to view space) with the transform applied. Pure; tested. */
    public static void compose(Matrix4f mat, Transform t) {
        // item's own rotation and size (around where vanilla anchors it in the hand)
        mat.rotate(Axis.XP.rotationDegrees(t.rotX))
                .rotate(Axis.YP.rotationDegrees(t.rotY))
                .rotate(Axis.ZP.rotationDegrees(t.rotZ))
                .scale(t.scale * t.scaleX, t.scale * t.scaleY, t.scale * t.scaleZ);
        // screen-space parts, applied around the item's anchor as seen from the camera
        Vector3f anchor = mat.transformPosition(new Vector3f());
        Matrix4f view = new Matrix4f();
        // perspective: scale everything about the camera so the item keeps its size on screen but is seen
        // from farther (lower fov, flatter) or nearer (higher fov, stronger perspective)
        float k = (float) (Math.tan(Math.toRadians(35)) / Math.tan(Math.toRadians(t.fov / 2)));
        k = Math.max(0.2f, Math.min(8f, k));
        if (Math.abs(t.depth) > 1e-4f && anchor.lengthSquared() > 1e-6f) {
            Vector3f ray = new Vector3f(anchor).normalize(t.depth);
            view.translate(ray);
        }
        view.translate(t.x, t.y, -t.z);
        view.scale(k);
        view.translate(anchor).scale(t.stretchX, t.stretchY, t.stretchZ).translate(-anchor.x, -anchor.y, -anchor.z);
        mat.mulLocal(view);
    }

    /** Clamps into [min, max]; an invalid number (NaN, infinite) becomes the neutral value of the range. */
    static float clampF(float v, float min, float max) {
        if (!Float.isFinite(v)) v = (min <= 0 && max >= 0) ? 0f : (min <= 1 && max >= 1) ? 1f : (min + max) / 2f;
        return Math.max(min, Math.min(max, v));
    }

    static float wrap(float deg) {
        if (Float.isNaN(deg) || Float.isInfinite(deg)) return 0f;
        float d = deg % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private static float num(Map<?, ?> m, String k, float def) {
        return m.get(k) instanceof Number n ? n.floatValue() : def;
    }
}
