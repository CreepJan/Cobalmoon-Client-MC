/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.joml.Matrix4f;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Random;

/**
 * First-person swing animations. Purely visual: the version mixins only (a) hide vanilla's swing for a hand
 * whose last swing a custom animation took over and (b) transform the item's pose right before it is drawn.
 * Attacks, item use, timings and everything sent to the server stay exactly as in vanilla.
 *
 * <p>Two actions are configured separately: attack (left click) and use (right click). Each has its own
 * switch, movement, mode (fixed, alternate, random), speed and amplitude; optionally each item category can
 * use its own movement.
 */
public final class SwingAnimations extends Module {
    /** The movements (Cobalmoon's own designs). */
    public enum Anim { VANILLA, SLASH, STAB, CHOP, SWEEP, SPIN, PUNCH, BOUNCE, FLICK }

    /** For per-category settings: DEFAULT uses the action's movement. */
    public enum Choice { DEFAULT, VANILLA, SLASH, STAB, CHOP, SWEEP, SPIN, PUNCH, BOUNCE, FLICK }

    public enum Mode { FIXED, ALTERNATE, RANDOM }

    public enum Action { ATTACK, USE }

    public enum ItemKind { WEAPONS, TOOLS, BLOCKS, FOOD, BOWS, SHIELDS, OTHER }

    /** Settings of one action (attack or use). */
    public final class ActionSettings {
        final BooleanSetting enabled;
        final EnumSetting<Anim> anim, animB;
        final EnumSetting<Mode> mode;
        final NumberSetting speed, amplitude;
        final EnumMap<ItemKind, EnumSetting<Choice>> perKind = new EnumMap<>(ItemKind.class);

        ActionSettings(String p, Anim a, Anim b, double speedTicks, double amp) {
            setting(new InfoSetting(p + "_title", () -> Tr.of("cobalmoon.swing." + p + ".title")));
            enabled = setting(new BooleanSetting(p + "_enabled", "cobalmoon.swing.enabled", true));
            anim = setting(new EnumSetting<>(p + "_anim", "cobalmoon.swing.anim", a, SwingAnimations::animKey));
            mode = setting(new EnumSetting<>(p + "_mode", "cobalmoon.swing.mode", Mode.FIXED,
                    m -> "cobalmoon.swing.mode." + m.name().toLowerCase(Locale.ROOT)));
            animB = setting(new EnumSetting<>(p + "_anim_b", "cobalmoon.swing.anim_b", b, SwingAnimations::animKey));
            speed = setting(new NumberSetting(p + "_speed", "cobalmoon.swing.speed", speedTicks, 2, 20, 1));
            amplitude = setting(new NumberSetting(p + "_amplitude", "cobalmoon.swing.amplitude", amp, 0.2, 2, 0.1));
            animB.setHidden(mode.get() != Mode.ALTERNATE);
            mode.onChange(m -> animB.setHidden(m != Mode.ALTERNATE));
        }

        void addPerKind(String p) {
            for (ItemKind k : ItemKind.values()) {
                if (k == ItemKind.OTHER) continue;
                EnumSetting<Choice> s = setting(new EnumSetting<>(p + "_" + k.name().toLowerCase(Locale.ROOT),
                        "cobalmoon.swing.kind." + k.name().toLowerCase(Locale.ROOT), Choice.DEFAULT,
                        c -> c == Choice.DEFAULT ? "cobalmoon.swing.default" : animKey(Anim.valueOf(c.name()))));
                s.setHidden(!perCategory.get());
                perKind.put(k, s);
            }
        }

        /** The movement for this item, before the mode is applied. */
        Anim base(ItemKind kind) {
            if (perCategory.get()) {
                EnumSetting<Choice> s = perKind.get(kind);
                if (s != null && s.get() != Choice.DEFAULT) return Anim.valueOf(s.get().name());
            }
            return anim.get();
        }

        public float durationMs() { return (float) (speed.get() * 50); }

        public boolean enabled() { return enabled.get(); }

        public float amplitude() { return amplitude.get().floatValue(); }
    }

    private final BooleanSetting perCategory;
    public final ActionSettings attack, use;

    /** What one hand is playing. */
    private static final class Playing {
        Anim anim = Anim.VANILLA;
        Action action;
        long start;
        float duration = 1, amplitude = 1;
        /** The last swing of this hand was taken over by a custom animation (vanilla's is hidden then). */
        boolean overridesSwing;
        int alternate;
        Anim lastRandom;
    }

    private final EnumMap<InteractionHand, Playing> playing = new EnumMap<>(InteractionHand.class);
    private final Random random = new Random();
    private static volatile SwingAnimations instance;

    public SwingAnimations() {
        super("swing_animations", "cobalmoon.module.swing_animations", "cobalmoon.module.swing_animations.desc", Category.VISUAL);
        attack = new ActionSettings("attack", Anim.SLASH, Anim.SWEEP, 7, 1.0);
        use = new ActionSettings("use", Anim.PUNCH, Anim.BOUNCE, 6, 0.8);
        setting(new InfoSetting("kinds_title", () -> Tr.of("cobalmoon.swing.kinds.title")));
        perCategory = setting(new BooleanSetting("per_category", "cobalmoon.swing.per_category", false));
        attack.addPerKind("attack");
        use.addPerKind("use");
        perCategory.onChange(v -> {
            for (var s : attack.perKind.values()) s.setHidden(!v);
            for (var s : use.perKind.values()) s.setHidden(!v);
        });
        for (InteractionHand h : InteractionHand.values()) playing.put(h, new Playing());
        instance = this;
    }

    static String animKey(Anim a) { return "cobalmoon.swing.anim." + a.name().toLowerCase(Locale.ROOT); }

    public static SwingAnimations get() {
        SwingAnimations m = instance;
        return m != null && m.isEnabled() ? m : null;
    }

    public ActionSettings settings(Action a) { return a == Action.ATTACK ? attack : use; }

    /**
     * The movement the menu preview shows on its {@code loop}-th repetition for {@code stack}: follows the
     * mode like the real thing (alternate flips each loop, random walks through all movements).
     */
    public Anim previewAnim(Action action, long loop, ItemStack stack) {
        ActionSettings s = settings(action);
        if (!s.enabled.get()) return Anim.VANILLA;
        Anim base = s.base(kindOf(stack));
        return switch (s.mode.get()) {
            case FIXED -> base;
            case ALTERNATE -> loop % 2 == 0 ? base : s.animB.get();
            case RANDOM -> Anim.values()[1 + (int) (loop % (Anim.values().length - 1))];
        };
    }

    // ---- triggers (from the version mixins; observe only) -----------------------------------------

    private static boolean usingItemKey;

    /** Minecraft is handling a right click (use key): swings in between belong to the "use" action. */
    public static void useKeyBegin() { usingItemKey = true; }

    public static void useKeyEnd() { usingItemKey = false; }

    /** The local player swung {@code hand} (attack, mining, placing a block…). */
    public static void onSwing(InteractionHand hand) {
        SwingAnimations m = get();
        if (m != null) m.trigger(usingItemKey ? Action.USE : Action.ATTACK, hand);
    }

    /** The local player started using the item in {@code hand} (eating, drawing a bow, raising a shield). */
    public static void onStartUsing(InteractionHand hand) {
        SwingAnimations m = get();
        if (m != null) m.trigger(Action.USE, hand);
    }

    void trigger(Action action, InteractionHand hand) {
        Playing p = playing.get(hand);
        long now = System.nanoTime();
        // Holding the button (placing blocks, mining) must not restart an animation that is still in its first half.
        if (p.action != null && progress(p, now) < 0.5f) return;
        ActionSettings s = settings(action);
        var player = Minecraft.getInstance().player;
        ItemStack stack = player == null ? ItemStack.EMPTY : player.getItemInHand(hand);
        Anim a = s.enabled.get() && !stack.isEmpty() ? pick(s, kindOf(stack), p) : Anim.VANILLA;
        p.anim = a;
        p.action = action;
        p.start = now;
        p.duration = s.durationMs();
        p.amplitude = s.amplitude();
        p.overridesSwing = a != Anim.VANILLA;
    }

    /** Applies the mode: fixed, alternate between the two movements, or random without repeating. */
    Anim pick(ActionSettings s, ItemKind kind, Playing p) {
        Anim base = s.base(kind);
        return switch (s.mode.get()) {
            case FIXED -> base;
            case ALTERNATE -> (p.alternate++ % 2 == 0) ? base : s.animB.get();
            case RANDOM -> {
                Anim next = randomExcept(p.lastRandom, random);
                p.lastRandom = next;
                yield next;
            }
        };
    }

    /** A random custom movement different from {@code last} (when there is another one to pick). */
    public static Anim randomExcept(Anim last, Random random) {
        Anim[] pool = Anim.values(); // index 0 is VANILLA: never picked at random
        Anim next;
        do {
            next = pool[1 + random.nextInt(pool.length - 1)];
        } while (next == last && pool.length > 2);
        return next;
    }

    private static float progress(Playing p, long now) {
        return Math.min(1f, (now - p.start) / 1e6f / Math.max(1f, p.duration));
    }

    // ---- what the renderer asks -------------------------------------------------------------------

    /** True when vanilla's swing should be hidden for this hand (its last swing is ours). */
    public static boolean hidesVanillaSwing(InteractionHand hand) {
        SwingAnimations m = get();
        return m != null && m.playing.get(hand).overridesSwing;
    }

    /** Transforms the item pose of {@code hand} for the current frame (no-op when nothing custom plays). */
    public static void apply(PoseStack pose, InteractionHand hand, boolean rightArm) {
        SwingAnimations m = get();
        if (m == null) return;
        Playing p = m.playing.get(hand);
        if (p.anim == Anim.VANILLA || p.action == null) return;
        float t = progress(p, System.nanoTime());
        if (t >= 1f) return;
        Matrix4f mat = new Matrix4f();
        transform(mat, p.anim, t, p.amplitude, rightArm ? 1 : -1);
        pose.mulPose(mat);
        animatedFrames++;
    }

    private static long animatedFrames;

    /** How many hand frames a custom animation has moved so far (lets the game tests see it really ran). */
    public static long animatedFrames() { return animatedFrames; }

    /**
     * The movement {@code a} at time {@code t} (0..1) with amplitude {@code amp}, mirrored for the left arm
     * ({@code side} = -1). Applied in the item's space after vanilla has placed it in the hand. Pure; the menu
     * preview uses it too.
     */
    public static void transform(Matrix4f m, Anim a, float t, float amp, int side) {
        float s = (float) Math.sin(Math.PI * t);                  // out and back
        float e = 1f - (1f - t) * (1f - t);                       // ease-out
        float hit = t < 0.35f ? t / 0.35f : 1f - (t - 0.35f) / 0.65f; // quick strike, slow return
        hit = hit * hit * (3 - 2 * hit);
        switch (a) {
            case SLASH -> {
                m.translate(side * 0.08f * amp * s, 0.06f * amp * s, -0.12f * amp * s);
                m.rotate(Axis.YP.rotationDegrees(side * -40f * amp * hit));
                m.rotate(Axis.ZP.rotationDegrees(side * -35f * amp * hit));
                m.rotate(Axis.XP.rotationDegrees(-55f * amp * hit));
            }
            case STAB -> {
                m.translate(-side * 0.04f * amp * hit, 0.02f * amp * hit, -0.42f * amp * hit);
                m.rotate(Axis.XP.rotationDegrees(-12f * amp * hit));
            }
            case CHOP -> {
                // raise (0..0.3), chop down (0.3..0.6), come back to rest (0.6..1)
                float ang = t < 0.3f ? 25f * smooth(t / 0.3f)
                        : t < 0.6f ? 25f - 95f * smooth((t - 0.3f) / 0.3f)
                        : -70f * (1f - smooth((t - 0.6f) / 0.4f));
                m.translate(0f, 0.1f * amp * s, -0.08f * amp * s);
                m.rotate(Axis.XP.rotationDegrees(ang * amp));
            }
            case SWEEP -> {
                m.translate(side * -0.18f * amp * s, -0.02f * amp * s, -0.1f * amp * s);
                m.rotate(Axis.YP.rotationDegrees(side * 70f * amp * (0.5f - e) * 2f * s)); // from one side to the other
                m.rotate(Axis.ZP.rotationDegrees(side * -20f * amp * s));
            }
            case SPIN -> {
                m.translate(0f, 0.05f * amp * s, -0.05f * amp * s);
                m.rotate(Axis.ZP.rotationDegrees(side * -360f * e)); // always one full turn, so it ends where it started
            }
            case PUNCH -> {
                m.translate(-side * 0.06f * amp * hit, 0.04f * amp * hit, -0.3f * amp * hit);
                m.rotate(Axis.XP.rotationDegrees(-8f * amp * hit));
            }
            case BOUNCE -> {
                float b = (float) Math.abs(Math.sin(2 * Math.PI * t)) * (1f - t);
                m.translate(0f, 0.16f * amp * b, 0f);
                m.rotate(Axis.ZP.rotationDegrees(side * 10f * amp * b));
            }
            case FLICK -> {
                m.rotate(Axis.ZP.rotationDegrees(side * -55f * amp * hit));
                m.rotate(Axis.XP.rotationDegrees(-22f * amp * hit));
                m.translate(side * 0.05f * amp * hit, 0.05f * amp * hit, 0f);
            }
            case VANILLA -> { }
        }
    }

    private static float smooth(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3 - 2 * x);
    }

    // ---- item categories ---------------------------------------------------------------------------

    public static ItemKind kindOf(ItemStack s) {
        if (s.isEmpty()) return ItemKind.OTHER;
        if (s.has(DataComponents.BLOCKS_ATTACKS)) return ItemKind.SHIELDS;
        if (s.getItem() instanceof ProjectileWeaponItem) return ItemKind.BOWS;
        if (s.is(ItemTags.SWORDS) || s.is(ItemTags.SPEARS) || s.has(DataComponents.WEAPON) && !s.has(DataComponents.TOOL)) return ItemKind.WEAPONS;
        if (s.has(DataComponents.TOOL) || s.is(ItemTags.AXES) || s.is(ItemTags.PICKAXES) || s.is(ItemTags.SHOVELS) || s.is(ItemTags.HOES)) return ItemKind.TOOLS;
        if (s.has(DataComponents.FOOD) || s.has(DataComponents.CONSUMABLE)) return ItemKind.FOOD;
        if (s.getItem() instanceof BlockItem) return ItemKind.BLOCKS;
        return ItemKind.OTHER;
    }
}
