/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The attack indicator: shows the real progress of your attack cooldown (and, if you want, of drawing a bow,
 * an item's cooldown, breaking a block or eating), in one of four styles. While it is on, vanilla's own
 * indicator is hidden so there are never two. Read-only: it only reads timers the game already keeps; damage,
 * reach, attack speed, cooldowns and what is sent to the server never change.
 */
public final class AttackIndicator extends Module {
    public enum Style { DEFAULT, RING, BAR, MINIMAL }

    /** How the attack cooldown ranks against the other things the indicator can show. */
    public enum Priority { LOW, MEDIUM, HIGH }

    /** What the indicator is showing. */
    public enum Source { ATTACK, BOW, ITEM, BREAKING, EATING }

    /** One reading: progress 0..1, whether something is still charging, and what it is. */
    public record Reading(float progress, boolean charging, Source source) {
        static final Reading READY = new Reading(1f, false, Source.ATTACK);
    }

    // General
    private final EnumSetting<Priority> priority;
    private final BooleanSetting trackBow, itemCooldowns;
    // Extra actions
    private final BooleanSetting breaking, eating;
    // Appearance
    private final EnumSetting<Style> style;
    private final BooleanSetting hideReady;
    private final NumberSetting width;
    private final ColorSetting color, chargeColor, readyColor;
    private final BooleanSetting useChargeColor;

    /** How far (GUI units) the position sliders move it from the centre of the screen. */
    public static final int OFFSET_LIMIT = 120;

    private static volatile AttackIndicator instance;
    private Style lastStyle = Style.DEFAULT;

    /** Where each style sits by default, from the centre of the screen (GUI units). */
    static int[] defaultOffset(Style s) {
        return switch (s) {
            case DEFAULT, BAR -> new int[]{0, 14};
            case RING -> new int[]{0, 0};
            case MINIMAL -> new int[]{11, 0};
        };
    }

    public AttackIndicator() {
        super("cooldown", "cobalmoon.module.cooldown", "cobalmoon.module.cooldown.desc", Category.HUD);
        setting(new InfoSetting("general_title", () -> Tr.of("cobalmoon.attack.general")));
        priority = setting(new EnumSetting<>("priority", "cobalmoon.attack.priority", Priority.MEDIUM,
                p -> "cobalmoon.attack.priority." + p.name().toLowerCase(Locale.ROOT)));
        trackBow = setting(new BooleanSetting("track_bow", "cobalmoon.attack.track_bow", true));
        itemCooldowns = setting(new BooleanSetting("item_cooldowns", "cobalmoon.attack.item_cooldowns", true));
        setting(new InfoSetting("actions_title", () -> Tr.of("cobalmoon.attack.actions")));
        breaking = setting(new BooleanSetting("breaking", "cobalmoon.attack.breaking", false));
        eating = setting(new BooleanSetting("eating", "cobalmoon.attack.eating", false));
        setting(new InfoSetting("look_title", () -> Tr.of("cobalmoon.attack.appearance")));
        style = setting(new EnumSetting<>("style", "cobalmoon.attack.style", Style.DEFAULT,
                s -> "cobalmoon.attack.style." + s.name().toLowerCase(Locale.ROOT)));
        hideReady = setting(new BooleanSetting("hide_ready", "cobalmoon.setting.cooldown.hide_ready", true));
        width = setting(new NumberSetting("width", "cobalmoon.setting.cooldown.width", 40, 16, 120, 2));
        color = setting(new ColorSetting("color", "cobalmoon.attack.color", 0xFFE6ECFF));
        useChargeColor = setting(new BooleanSetting("use_charge_color", "cobalmoon.attack.use_charge_color", true));
        chargeColor = setting(new ColorSetting("charge_color", "cobalmoon.attack.charge_color", 0xFF9DB6FF));
        readyColor = setting(new ColorSetting("ready_color", "cobalmoon.attack.ready_color", 0xFF5B86FF));
        style.onChange(s -> {
            width.setHidden(s != Style.BAR);
            // Each style has its own natural spot (the ring around the crosshair, the mark beside it). Move there
            // only if it still sits where the previous style puts it: a position the player chose is kept.
            HudLayout lay = hudElements().get(0).layout();
            int[] was = defaultOffset(lastStyle), now = defaultOffset(s);
            if (lay.offsetX == was[0] && lay.offsetY == was[1]) {
                lay.offsetX = now[0];
                lay.offsetY = now[1];
            }
            lastStyle = s;
        });
        useChargeColor.onChange(v -> chargeColor.setHidden(!v));
        width.setHidden(style.get() != Style.BAR);
        chargeColor.setHidden(!useChargeColor.get());

        int[] off = defaultOffset(style.get());
        HudLayout l = new HudLayout(Anchor.CENTER, off[0], off[1]);
        l.background = false;
        hud(new Element(l));
        instance = this;
    }

    /** True while ours is drawn: vanilla's indicator is hidden then (the option itself is left alone). */
    public static boolean hidesVanilla() {
        AttackIndicator m = instance;
        return m != null && m.isEnabled() && Minecraft.getInstance().player != null;
    }

    public static AttackIndicator module() { return instance; }

    public Style style() { return style.get(); }

    // ---- what to show ------------------------------------------------------------------------

    /** The current reading for the local player, following the chosen priority. */
    public Reading read() {
        Player p = Minecraft.getInstance().player;
        if (p == null) return Reading.READY;
        List<Reading> actions = new ArrayList<>();
        ItemStack using = p.isUsingItem() ? p.getUseItem() : ItemStack.EMPTY;
        if (!using.isEmpty()) {
            ItemUseAnimation anim = using.getUseAnimation();
            int ticks = p.getTicksUsingItem();
            if (trackBow.get() && anim == ItemUseAnimation.BOW) {
                actions.add(new Reading(BowItem.getPowerForTime(ticks), BowItem.getPowerForTime(ticks) < 1f, Source.BOW));
            } else if (trackBow.get() && anim == ItemUseAnimation.CROSSBOW) {
                float f = Math.min(1f, ticks / (float) Math.max(1, CrossbowItem.getChargeDuration(using, p)));
                actions.add(new Reading(f, f < 1f, Source.BOW));
            } else if (eating.get() && (anim == ItemUseAnimation.EAT || anim == ItemUseAnimation.DRINK)) {
                float f = Math.min(1f, ticks / (float) Math.max(1, using.getUseDuration(p)));
                actions.add(new Reading(f, true, Source.EATING));
            }
        }
        var gm = Minecraft.getInstance().gameMode;
        if (breaking.get() && gm != null && gm.isDestroying()) {
            actions.add(new Reading(Math.max(0f, (gm.getDestroyStage() + 1) / 10f), true, Source.BREAKING));
        }
        float strength = p.getAttackStrengthScale(0f);
        Reading attack = new Reading(strength, strength < 1f, Source.ATTACK);
        Reading item = null;
        if (itemCooldowns.get()) {
            float pct = p.getCooldowns().getCooldownPercent(p.getMainHandItem(), 0f);
            if (pct > 0f) item = new Reading(1f - pct, true, Source.ITEM);
        }
        return choose(priority.get(), actions, attack, item);
    }

    /** Picks what to show: the first one still charging in the priority order, else "ready". Pure; tested. */
    public static Reading choose(Priority priority, List<Reading> actions, Reading attack, Reading item) {
        List<Reading> order = new ArrayList<>();
        switch (priority) {
            case HIGH -> { order.add(attack); order.addAll(actions); if (item != null) order.add(item); }
            case MEDIUM -> { order.addAll(actions); order.add(attack); if (item != null) order.add(item); }
            case LOW -> { order.addAll(actions); if (item != null) order.add(item); order.add(attack); }
        }
        for (Reading r : order) if (r.charging()) return r;
        return Reading.READY;
    }

    /** The fill colour (ARGB) for a reading. */
    public int fillColor(Reading r) {
        if (!r.charging()) return readyColor.get();
        return useChargeColor.get() ? chargeColor.get() : color.get();
    }

    /** A looping demo reading for previews: charges for 0.9 s, then shows "ready" for 0.5 s. */
    public static Reading demo() {
        long ms = System.currentTimeMillis() % 1400;
        return ms < 900 ? new Reading(ms / 900f, true, Source.ATTACK) : Reading.READY;
    }

    // ---- drawing ------------------------------------------------------------------------------------

    /** Size of the element (GUI units) for the current style. */
    int widthUnits() {
        return switch (style.get()) {
            case DEFAULT -> 20;
            case RING -> 20;
            case BAR -> width.intValue() + 4;
            case MINIMAL -> 6;
        };
    }

    int heightUnits() {
        return switch (style.get()) {
            case DEFAULT -> 8;
            case RING -> 20;
            case BAR -> 9;
            case MINIMAL -> 14;
        };
    }

    /**
     * Draws the indicator with its top-left at (x, y), {@code k} physical pixels per GUI unit, in real pixels
     * (the caller has pushed a 1/k transform). Shared by the HUD and the menu preview.
     */
    public void draw(GuiCanvas g, int x, int y, float k, Reading r, int textColor) {
        float p = Math.max(0f, Math.min(1f, r.progress()));
        int fill = fillColor(r);
        switch (style.get()) {
            case DEFAULT -> {
                // Vanilla's 16 x 4 indicator, polished: dark track with a light rim, rounded ends, soft shadow.
                int w = px(16, k), h = Math.max(3, px(4, k)), bx = x + px(2, k), by = y + px(2, k), rr = h / 2;
                RoundRect.fill(g, bx, by + Math.max(1, px(0.6f, k)), w, h, rr, 0x55000000);
                RoundRect.fill(g, bx, by, w, h, rr, 0xB8202634);
                RoundRect.ring(g, bx, by, w, h, rr, 0x40FFFFFF);
                int fw = Math.round(w * p);
                if (fw > 0) RoundRect.fill(g, bx, by, Math.max(h, fw), h, rr, fill);
            }
            case RING -> {
                int d = px(18, k), cx = x + px(10, k), cy = y + px(10, k), radius = d / 2, dot = Math.max(2, px(2.2f, k));
                int segs = 48;
                for (int i = 0; i < segs; i++) {
                    double a = -Math.PI / 2 + 2 * Math.PI * (i + 0.5) / segs;
                    int sx = cx + (int) Math.round(Math.cos(a) * radius) - dot / 2, sy = cy + (int) Math.round(Math.sin(a) * radius) - dot / 2;
                    boolean on = (i + 0.5f) / segs <= p;
                    g.fill(sx, sy, sx + dot, sy + dot, on ? fill : 0x40FFFFFF);
                }
                if (!r.charging()) RoundRect.fill(g, cx - dot, cy - dot, dot * 2, dot * 2, dot, fill); // a dot in the middle: ready
            }
            case BAR -> {
                int w = px(width.intValue(), k), h = Math.max(3, px(5, k)), bx = x + px(2, k), by = y + px(2, k), rr = h / 2;
                if (!r.charging()) RoundRect.glow(g, bx, by, w, h, rr, fill, 0.6f, Math.max(2, px(2, k)));
                RoundRect.fill(g, bx, by, w, h, rr, 0x99101828);
                RoundRect.ring(g, bx, by, w, h, rr, 0x55A9C1FF);
                int fw = Math.round(w * p);
                if (fw > 0) RoundRect.fill(g, bx, by, Math.max(h, fw), h, rr, fill);
            }
            case MINIMAL -> {
                // a thin vertical mark filling upwards, meant to sit next to the crosshair
                int w = Math.max(2, px(2, k)), h = px(12, k), bx = x + px(2, k), by = y + px(1, k);
                g.fill(bx, by, bx + w, by + h, 0x55FFFFFF);
                int fh = Math.round(h * p);
                if (fh > 0) g.fill(bx, by + h - fh, bx + w, by + h, fill);
            }
        }
    }

    private static int px(float units, float k) { return Math.round(units * k); }

    private final class Element extends HudElement {
        Element(HudLayout l) {
            super("cooldown", "cobalmoon.module.cooldown", l);
        }

        @Override public boolean supportsBackground() { return false; }

        @Override public int width(HudCanvas c, boolean preview) { return widthUnits(); }

        @Override public int height(HudCanvas c, boolean preview) { return heightUnits(); }

        @Override
        protected boolean shouldRender() {
            return !hideReady.get() || read().charging();
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            if (!(c instanceof GuiCanvas g)) return;
            Reading r = preview ? demo() : read();
            HudLayout l = layout();
            // physical pixels per unit here: the GUI scale times whatever the HUD or the menu preview pushed
            float k = Math.max(0.5f, (float) Minecraft.getInstance().getWindow().getGuiScale() * g.poseScale());
            g.push(0, 0, 1f / k);
            try {
                draw(g, 0, 0, k, r, l.textColor);
            } finally {
                g.pop();
            }
        }
    }
}
