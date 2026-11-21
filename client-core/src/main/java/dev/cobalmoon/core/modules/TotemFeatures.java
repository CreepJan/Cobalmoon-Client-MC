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
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.client.particle.SimpleAnimatedParticle;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
    final BooleanSetting others = setting(new BooleanSetting("count_others", "cobalmoon.totem.count_others", true));
    final BooleanSetting hudList = setting(new BooleanSetting("hud_list", "cobalmoon.totem.hud_list", true));
    final NumberSetting listRows = setting(new NumberSetting("list_rows", "cobalmoon.totem.list_rows", 5, 1, 10, 1));
    final BooleanSetting nametag = setting(new BooleanSetting("nametag", "cobalmoon.totem.nametag", true));
    final BooleanSetting nametagSelf = setting(new BooleanSetting("nametag_self", "cobalmoon.totem.nametag_self", true));
    final ColorSetting nametagColor = setting(new ColorSetting("nametag_color", "cobalmoon.totem.nametag_color", 0xFFFFC94D));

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
    /** Activations seen per player this session, and the last name each one had. */
    private final Map<UUID, Integer> perPlayer = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private KeyMapping resetKey;

    public TotemFeatures() {
        super("totem_features", "cobalmoon.module.totem_features", "cobalmoon.module.totem_features.desc", Category.VISUAL);
        instance = this;
        on(Events.ServerJoin.class, e -> resetCounts());
        on(Events.ServerLeave.class, e -> resetCounts());
        on(Events.ClientTick.class, e -> {
            if (resetKey != null) while (resetKey.consumeClick()) if (isEnabled()) {
                resetCounts();
                dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.totem.reset_done")));
            }
        });
        for (var st : List.of(counter, others, hudList, nametag)) st.onChange(v -> refresh());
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
                return counterLines(preview);
            }
        });
    }

    private void refresh() {
        others.setHidden(false);
        hudList.setHidden(!others.get() || !counter.get());
        listRows.setHidden(!others.get() || !counter.get() || !hudList.get());
        nametag.setHidden(!others.get());
        nametagSelf.setHidden(!others.get() || !nametag.get());
        nametagColor.setHidden(!others.get() || !nametag.get());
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
        return List.of(List.of(counter, others, hudList, listRows, nametag, nametagSelf, nametagColor),
                List.of(particles, ownParticles, size, minLife, maxLife, customColors, colorA, gradient, colorB),
                List.of(handScale, animation, animScale, animX, animY));
    }

    public void resetCounts() {
        own = 0;
        seen = 0;
        perPlayer.clear();
        names.clear();
    }

    public void bindKey(KeyMapping k) { resetKey = k; }

    public KeyMapping key() { return resetKey; }

    /** Activations seen for one player this session (0 when none). */
    public int countFor(UUID id) { return perPlayer.getOrDefault(id, 0); }

    /** The HUD lines: your count and what you have seen, then the players with the most activations. */
    List<String> counterLines(boolean preview) {
        List<String> out = new ArrayList<>();
        if (!others.get()) {
            out.add(labelLine(Tr.of("cobalmoon.totem.counter_label"), Tr.of("cobalmoon.totem.counter_own", own)));
            return out;
        }
        out.add(labelLine(Tr.of("cobalmoon.totem.counter_label"), Tr.of("cobalmoon.totem.counter_value", own, seen)));
        if (!hudList.get()) return out;
        List<Map.Entry<String, Integer>> rows = preview && perPlayer.isEmpty()
                ? List.of(Map.entry("Steve", 3), Map.entry("Alex", 1))
                : topPlayers(perPlayer, names, Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID(),
                        listRows.intValue());
        for (var r : rows) out.add(labelLine(r.getKey(), String.valueOf(r.getValue())));
        return out;
    }

    private static String labelLine(String label, String value) {
        return label + TextHudElement.LABEL_SEPARATOR + value;
    }

    /** The other players with the most activations, most first (ties by name), at most {@code max}. Tested. */
    static List<Map.Entry<String, Integer>> topPlayers(Map<UUID, Integer> counts, Map<UUID, String> names, UUID self, int max) {
        List<Map.Entry<String, Integer>> rows = new ArrayList<>();
        for (var e : counts.entrySet()) {
            if (e.getKey().equals(self) || e.getValue() <= 0) continue;
            rows.add(Map.entry(names.getOrDefault(e.getKey(), "?"), e.getValue()));
        }
        rows.sort((a, b) -> a.getValue().equals(b.getValue()) ? a.getKey().compareToIgnoreCase(b.getKey()) : b.getValue() - a.getValue());
        return rows.size() > max ? rows.subList(0, max) : rows;
    }

    /** Records one activation (tested without a game). */
    void record(UUID id, String name, boolean self) {
        seen++;
        if (self) own++;
        if (id != null) {
            perPlayer.merge(id, 1, Integer::sum);
            if (name != null) names.put(id, name);
        }
    }

    /**
     * The name tag of a player with the count added ("Steve ✦2"), when the option is on and that player has used a
     * totem this session. Only an existing name tag gets it: none is made visible that Minecraft would hide.
     */
    public static Component nameTag(Entity entity, Component tag) {
        TotemFeatures m = instance;
        if (tag == null || m == null || !m.isEnabled() || !m.others.get() || !m.nametag.get()) return tag;
        if (!(entity instanceof net.minecraft.world.entity.player.Player p)) return tag;
        if (!m.nametagSelf.get() && p == Minecraft.getInstance().player) return tag;
        int n = m.countFor(p.getUUID());
        if (n <= 0) return tag;
        return tag.copy().append(Component.literal(" \u2726" + n).withColor(m.nametagColor.get() & 0xFFFFFF));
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
     * A totem activation the server reported for {@code entity}. Counted only while the module is on (and, for other
     * players, while "count others" is on). Returns whether its particles should be drawn.
     */
    public static boolean activation(Entity entity) {
        TotemFeatures m = instance;
        if (m == null || !m.isEnabled()) return true;
        boolean self = entity == Minecraft.getInstance().player;
        if (self || m.others.get()) {
            boolean player = entity instanceof net.minecraft.world.entity.player.Player;
            m.record(player ? entity.getUUID() : null, player ? entity.getName().getString() : null, self);
        }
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
