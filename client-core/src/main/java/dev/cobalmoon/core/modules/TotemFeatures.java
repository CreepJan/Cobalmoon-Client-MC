/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.SimpleAnimatedParticle;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Totem Features: a counter of totem activations seen this session, the look of the totem particles, and the size
 * of the totem in your hand and of its activation animation. All visual and local: when a totem activates, how it
 * works, your items and what the server knows are untouched, and nothing is ever shown without a real activation.
 *
 * <p>Same in 1.21.11 and 26.3: the server tells the client about an activation with entity event 35, which spawns
 * the totem particles ({@code TotemParticle}) and, for you, the item animation ({@code ScreenEffectRenderer}).
 */
public final class TotemFeatures extends Module {
    private static TotemFeatures instance;

    final BooleanSetting counter = setting(new BooleanSetting("counter", "cobalmoon.totem.counter", true));

    final BooleanSetting particles = setting(new BooleanSetting("particles", "cobalmoon.totem.particles", true));
    final BooleanSetting ownParticles = setting(new BooleanSetting("own_particles", "cobalmoon.totem.own_particles", true));
    final NumberSetting size = setting(new NumberSetting("particle_size", "cobalmoon.totem.particle_size", 1, 0.25, 3, 0.05));
    final NumberSetting minLife = setting(new NumberSetting("min_life", "cobalmoon.totem.min_life", 60, 10, 200, 1));
    final NumberSetting maxLife = setting(new NumberSetting("max_life", "cobalmoon.totem.max_life", 72, 10, 200, 1));
    final BooleanSetting customColors = setting(new BooleanSetting("custom_colors", "cobalmoon.totem.custom_colors", false));
    final ColorSetting colorA = setting(new ColorSetting("color_a", "cobalmoon.totem.color_a", 0xFF5B86FF));
    final BooleanSetting gradient = setting(new BooleanSetting("gradient", "cobalmoon.totem.gradient", true));
    final ColorSetting colorB = setting(new ColorSetting("color_b", "cobalmoon.totem.color_b", 0xFF4DD8FF));

    final NumberSetting handScale = setting(new NumberSetting("hand_scale", "cobalmoon.totem.hand_scale", 1, 0.25, 2, 0.05));
    final BooleanSetting animation = setting(new BooleanSetting("animation", "cobalmoon.totem.animation", true));
    final NumberSetting animScale = setting(new NumberSetting("anim_scale", "cobalmoon.totem.anim_scale", 1, 0.25, 2, 0.05));
    final NumberSetting animX = setting(new NumberSetting("anim_x", "cobalmoon.totem.anim_x", 0, -1, 1, 0.05));
    final NumberSetting animY = setting(new NumberSetting("anim_y", "cobalmoon.totem.anim_y", 0, -1, 1, 0.05));

    private int own, seen;

    public TotemFeatures() {
        super("totem_features", "cobalmoon.module.totem_features", "cobalmoon.module.totem_features.desc", Category.VISUAL);
        instance = this;
        on(Events.ServerJoin.class, e -> resetCounts());
        on(Events.ServerLeave.class, e -> resetCounts());
        particles.onChange(v -> refresh());
        customColors.onChange(v -> refresh());
        gradient.onChange(v -> refresh());
        animation.onChange(v -> refresh());
        refresh();
        hud(new TextHudElement("totem_counter", "cobalmoon.totem.counter_hud", Anchor.TOP_LEFT, 4, 90) {
            @Override
            protected boolean shouldRender() {
                return counter.get();
            }

            @Override
            protected List<String> lines(boolean preview) {
                return List.of(labeled(Tr.of("cobalmoon.totem.counter_label"), Tr.of("cobalmoon.totem.counter_value", own, seen)));
            }
        });
    }

    private void refresh() {
        boolean p = particles.get();
        for (var s : new dev.cobalmoon.api.setting.Setting<?>[]{ownParticles, size, minLife, maxLife, customColors}) s.setHidden(!p);
        colorA.setHidden(!p || !customColors.get());
        gradient.setHidden(!p || !customColors.get());
        colorB.setHidden(!p || !customColors.get() || !gradient.get());
        animScale.setHidden(!animation.get());
        animX.setHidden(!animation.get());
        animY.setHidden(!animation.get());
    }

    public static TotemFeatures module() { return instance; }

    /** The panel's sections: counter, particles, appearance. */
    public List<List<dev.cobalmoon.api.setting.Setting<?>>> sections() {
        return List.of(List.of(counter),
                List.of(particles, ownParticles, size, minLife, maxLife, customColors, colorA, gradient, colorB),
                List.of(handScale, animation, animScale, animX, animY));
    }

    public void resetCounts() {
        own = 0;
        seen = 0;
    }

    public int own() { return own; }

    public int seen() { return seen; }

    // ---- rules (tested) -----------------------------------------------------------------------------------

    /** Lifetime range in ticks, in order even when the two values were set the other way round. */
    static int[] lifeRange(int a, int b) {
        return new int[]{Math.min(a, b), Math.max(a, b)};
    }

    public boolean lifeSwapped() {
        return minLife.intValue() > maxLife.intValue();
    }

    // ---- hooks ---------------------------------------------------------------------------------------------

    /**
     * A totem activation the server reported for {@code entity} (counted whether or not the module is on, shown when
     * it is). Returns whether its particles should be drawn.
     */
    public static boolean activation(Entity entity) {
        TotemFeatures m = instance;
        if (m == null) return true;
        boolean self = entity == Minecraft.getInstance().player;
        m.seen++;
        if (self) m.own++;
        if (!m.isEnabled()) return true;
        if (!m.particles.get()) return false;
        return !self || m.ownParticles.get();
    }

    /** Size, duration and colours of a totem particle just created. */
    public static void styleParticle(SimpleAnimatedParticle p) {
        TotemFeatures m = instance;
        if (m == null || !m.isEnabled()) return;
        if (m.size.get() != 1) p.scale(m.size.get().floatValue());
        int[] r = lifeRange(m.minLife.intValue(), m.maxLife.intValue());
        p.setLifetime(r[0] + ThreadLocalRandom.current().nextInt(r[1] - r[0] + 1));
        if (m.customColors.get()) {
            p.setColor(m.colorA.get() & 0xFFFFFF);
            if (m.gradient.get()) p.setFadeColor(m.colorB.get() & 0xFFFFFF);
        }
    }

    /** First-person totem: drawn bigger or smaller (only how it looks in your hand). */
    public static void handScale(PoseStack pose, ItemStack stack) {
        TotemFeatures m = instance;
        if (m == null || !m.isEnabled() || !stack.is(Items.TOTEM_OF_UNDYING)) return;
        float s = m.handScale.get().floatValue();
        if (s != 1f) pose.scale(s, s, s);
    }

    /** False to skip the activation animation (only when you choose so; the activation itself still happens). */
    public static boolean showAnimation() {
        TotemFeatures m = instance;
        return m == null || !m.isEnabled() || m.animation.get();
    }

    /** Moves and resizes the activation animation (applied where Minecraft sizes it). */
    public static void animationPose(PoseStack pose) {
        TotemFeatures m = instance;
        if (m == null || !m.isEnabled()) return;
        float x = m.animX.get().floatValue(), y = m.animY.get().floatValue();
        // same units as Minecraft's own random offset (about 0.3 of the screen per unit): +-1 stays on screen
        if (x != 0 || y != 0) pose.translate(x * 0.6f, y * 0.4f, 0f);
        float s = m.animScale.get().floatValue();
        if (s != 1f) pose.scale(s, s, s);
    }
}
