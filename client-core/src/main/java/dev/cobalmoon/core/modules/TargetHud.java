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
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.combat.HealthWatch;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Target HUD: while your crosshair is on a player or mob you can see, a small glass card shows what the client really
 * knows about them: head (a player's skin from the client's cache, a mob's spawn egg), name, health (only when
 * the server sends it), the armour you can see them wear, distance, and a player's ping (from the tab list).
 * Nothing is looked up elsewhere or guessed, and nothing about targeting or the server changes.
 */
public final class TargetHud extends Module {
    public enum Targets { PLAYERS, MOBS, BOTH }

    final EnumSetting<Targets> targets = setting(new EnumSetting<>("targets", "cobalmoon.ring.targets", Targets.BOTH,
            t -> "cobalmoon.ring.targets." + t.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting showHead = setting(new BooleanSetting("show_head", "cobalmoon.thud.show_head", true));
    final BooleanSetting showName = setting(new BooleanSetting("show_name", "cobalmoon.thud.show_name", true));
    final BooleanSetting showHealth = setting(new BooleanSetting("show_health", "cobalmoon.thud.show_health", true));
    final BooleanSetting showArmor = setting(new BooleanSetting("show_armor", "cobalmoon.thud.show_armor", true));
    final BooleanSetting showDistance = setting(new BooleanSetting("show_distance", "cobalmoon.thud.show_distance", true));
    final BooleanSetting showPing = setting(new BooleanSetting("show_ping", "cobalmoon.thud.show_ping", true));
    final NumberSetting bgOpacity = setting(new NumberSetting("bg_opacity", "cobalmoon.thud.bg_opacity", 0.7, 0, 1, 0.05));
    final BooleanSetting border = setting(new BooleanSetting("border", "cobalmoon.thud.border", true));
    final BooleanSetting accentBar = setting(new BooleanSetting("accent_bar", "cobalmoon.thud.accent_bar", true));
    final NumberSetting radius = setting(new NumberSetting("radius", "cobalmoon.thud.radius", 6, 0, 12, 1));
    final BooleanSetting animate = setting(new BooleanSetting("animate", "cobalmoon.thud.animate", true));
    // Larp Mode: what the preview card shows (the HUD editor and the panel only; in game it is always the real target)
    final BooleanSetting larp = setting(new BooleanSetting("larp", "cobalmoon.larp.thud", false));
    final dev.cobalmoon.api.setting.StringSetting sampleName = setting(new dev.cobalmoon.api.setting.StringSetting("sample_name", "cobalmoon.larp.sample_name", "", 16));
    final NumberSetting sampleHealth = setting(new NumberSetting("sample_health", "cobalmoon.larp.sample_health", 15.5, 0, 40, 0.5));
    final NumberSetting sampleMax = setting(new NumberSetting("sample_max", "cobalmoon.larp.sample_max", 20, 1, 40, 1));
    final BooleanSetting sampleHealthHidden = setting(new BooleanSetting("sample_health_hidden", "cobalmoon.larp.sample_health_hidden", false));
    final BooleanSetting sampleArmor = setting(new BooleanSetting("sample_armor", "cobalmoon.larp.sample_armor", true));
    final NumberSetting sampleDistance = setting(new NumberSetting("sample_distance", "cobalmoon.larp.sample_distance", 3.2, 0, 10, 0.1));
    final NumberSetting samplePing = setting(new NumberSetting("sample_ping", "cobalmoon.larp.sample_ping", 42, 0, 500, 1));

    /**
     * What the card shows. {@code health} is NaN when it is not available; {@code ping} is -1 when unknown (and for
     * mobs, which have none). {@code icon} is a mob's spawn egg (empty for players, who get their skin).
     */
    public record Snapshot(UUID id, String name, boolean player, ItemStack icon, float health, float maxHealth,
                           List<ItemStack> armor, double distance, int ping) {}

    private static volatile TargetHud instance;
    private Snapshot shown;
    private long changedAt;
    private boolean visible;

    public TargetHud() {
        super("target_hud", "cobalmoon.module.target_hud", "cobalmoon.module.target_hud.desc", Category.HUD);
        setting(new InfoSetting("data", () -> Tr.of("cobalmoon.thud.data")));
        for (var s : java.util.List.of(sampleName, sampleHealth, sampleMax, sampleHealthHidden, sampleArmor, sampleDistance, samplePing)) {
            s.setHidden(!larp.get());
            larp.onChange(v -> s.setHidden(!v));
        }
        HudLayout l = new HudLayout(Anchor.CENTER, 74, 22);
        l.background = false;
        hud(new Card(l));
        instance = this;
    }

    public static TargetHud module() { return instance; }

    /** Whether the card is showing a real target now. */
    public static boolean showing() {
        TargetHud m = instance;
        return m != null && m.isEnabled() && m.visible;
    }

    // ---- what is targeted ------------------------------------------------------------------------------

    /** Every client tick: keeps the health watch informed and refreshes the card from the targeted player. */
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (!isEnabled() || me == null || mc.level == null) {
            visible = false;
            return;
        }
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e != me && e instanceof LivingEntity le && e.distanceToSqr(me) < 32 * 32) HealthWatch.see(le);
        }
        LivingEntity target = target(mc, me);
        long now = System.currentTimeMillis();
        if (target != null) {
            Snapshot s = snapshot(target, me);
            if (!visible) changedAt = now;
            shown = s;
            visible = true;
        } else if (visible) {
            visible = false;
            changedAt = now;
        }
    }

    /** The player or mob under the crosshair (the game's own pick, so never through walls), if you can see it. */
    LivingEntity target(Minecraft mc, LocalPlayer me) {
        if (!(mc.hitResult instanceof EntityHitResult hit)) return null;
        Entity e = hit.getEntity();
        if (!(e instanceof LivingEntity le) || e instanceof ArmorStand || !le.isAlive() || le.isInvisibleTo(me)) return null;
        return accepts(e instanceof Player) ? le : null;
    }

    boolean accepts(boolean player) {
        return switch (targets.get()) {
            case PLAYERS -> player;
            case MOBS -> !player;
            case BOTH -> true;
        };
    }

    private Snapshot snapshot(LivingEntity p, LocalPlayer me) {
        float health = HealthWatch.reliable(p) ? p.getHealth() : Float.NaN;
        List<ItemStack> armor = new ArrayList<>();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack st = p.getItemBySlot(slot); // what is visibly worn
            if (!st.isEmpty()) armor.add(st.copy());
        }
        boolean player = p instanceof Player;
        int ping = -1;
        if (player) {
            var conn = Minecraft.getInstance().getConnection();
            PlayerInfo info = conn == null ? null : conn.getPlayerInfo(p.getUUID());
            if (info != null && info.getLatency() > 0) ping = info.getLatency();
        }
        ItemStack icon = player ? ItemStack.EMPTY : dev.cobalmoon.core.compat.Platform.spawnEgg(p.getType());
        // a mob's custom name if it has one, otherwise its kind ("Zombie")
        return new Snapshot(p.getUUID(), p.getDisplayName().getString(), player, icon, health, p.getMaxHealth(), armor, me.distanceTo(p), ping);
    }

    /**
     * Sample data for the HUD editor and the panel (never for a real target): your own head and name, or, with
     * Larp Mode, the sample you set up to shape the card without aiming at anyone.
     */
    Snapshot sample() {
        Minecraft mc = Minecraft.getInstance();
        UUID id = mc.player != null ? mc.player.getUUID() : new UUID(0, 0);
        String name = mc.player != null ? mc.player.getName().getString() : "Steve";
        if (!larp.get()) return new Snapshot(id, name, true, ItemStack.EMPTY, 15.5f, 20f, List.of(), 3.2, 42);
        if (!sampleName.get().isBlank()) name = sampleName.get().trim();
        float max = sampleMax.get().floatValue();
        float health = sampleHealthHidden.get() ? Float.NaN : Math.min(max, sampleHealth.get().floatValue());
        List<ItemStack> armor = !sampleArmor.get() ? List.of() : List.of(
                new ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET), new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE),
                new ItemStack(net.minecraft.world.item.Items.DIAMOND_LEGGINGS), new ItemStack(net.minecraft.world.item.Items.DIAMOND_BOOTS));
        return new Snapshot(id, name, true, ItemStack.EMPTY, health, max, armor, sampleDistance.get(), samplePing.intValue());
    }

    /** 0..1: how far the card has appeared (quick fade and grow in, fade out). */
    float appear(long now) {
        if (!animate.get()) return visible ? 1f : 0f;
        float t = Math.min(1f, (now - changedAt) / 160f);
        return visible ? t : 1f - t;
    }

    // ---- drawing ------------------------------------------------------------------------------------

    private static final int W = 150;

    int heightUnits() {
        int h = 8;
        if (showName.get()) h += 11;
        if (showHealth.get()) h += 13;
        if (showArmor.get() || showDistance.get() || showPing.get()) h += 13;
        h = Math.max(h, showHead.get() ? 40 : 22);
        return h;
    }

    /**
     * Draws the card with its top-left at (x, y), {@code k} physical pixels per unit, in real pixels. Shared by
     * the HUD and the menu preview.
     */
    public void draw(GuiCanvas c, int x, int y, float k, Snapshot s, HudLayout l, float alpha) {
        if (s == null || alpha <= 0.01f) return;
        float prevAlpha = c.setAlpha(c.alpha() * alpha);
        try {
            int w = px(W, k), h = px(heightUnits(), k), r = px(radius.intValue(), k);
            int bg = (Math.round(bgOpacity.get().floatValue() * 255) << 24) | (l.backgroundColor & 0xFFFFFF);
            if ((bg >>> 24) > 0) RoundRect.fill(c, x, y, w, h, r, bg);
            if (border.get()) RoundRect.ring(c, x, y, w, h, r, (0x66 << 24) | (l.accentColor & 0xFFFFFF));
            int pad = px(5, k), cx = x + pad;
            if (accentBar.get()) {
                int bw = Math.max(2, px(2.5f, k));
                RoundRect.fill(c, x + px(3, k), y + px(5, k), bw, h - px(10, k), bw / 2, 0xFF000000 | l.accentColor);
                cx += px(4, k);
            }
            if (showHead.get()) {
                int hs = px(30, k), hy = y + (h - hs) / 2;
                if (!s.player() && !s.icon().isEmpty()) {
                    // a mob: its spawn egg on a soft tile
                    RoundRect.fill(c, cx, hy, hs, hs, px(3, k), 0x403A4A72);
                    int is = Math.round(hs * 0.8f);
                    c.push(cx + (hs - is) / 2f, hy + (hs - is) / 2f, is / 16f);
                    try {
                        c.item(s.icon(), 0, 0);
                    } finally {
                        c.pop();
                    }
                } else if (!s.player() || !c.playerHead(s.id(), cx, hy, hs)) {
                    // not in the client's skin cache: a neutral placeholder, never a guessed skin
                    RoundRect.fill(c, cx, hy, hs, hs, px(3, k), 0x803A4A72);
                    text(c, l, "?", cx + hs / 2 - c.uiWidth("?", px(14, k), true) / 2, hy + (hs - px(14, k)) / 2, px(14, k), true, l.textColor);
                }
                cx += hs + px(6, k);
            }
            int right = x + w - pad, ty = y + px(5, k);
            int fs = px(10, k), small = px(8.5f, k);
            if (showName.get()) {
                text(c, l, ellipsize(c, s.name(), right - cx, fs, true), cx, ty, fs, true, l.textColor);
                ty += px(11, k);
            }
            if (showHealth.get()) {
                int bh = Math.max(3, px(4, k)), bw = right - cx;
                boolean known = Float.isFinite(s.health());
                String value = known ? String.format(Locale.ROOT, "%.1f", s.health()) + " / " + String.format(Locale.ROOT, "%.0f", s.maxHealth())
                        : Tr.of("cobalmoon.thud.health_unknown");
                int vw = c.uiWidth(value, small, false);
                int barW = Math.max(px(20, k), bw - vw - px(5, k));
                int by = ty + (small - bh) / 2;
                RoundRect.fill(c, cx, by, barW, bh, bh / 2, 0x55000000);
                if (known) {
                    float f = Math.max(0f, Math.min(1f, s.health() / Math.max(1f, s.maxHealth())));
                    int fw = Math.round(barW * f);
                    if (fw > 0) RoundRect.fill(c, cx, by, Math.max(bh, fw), bh, bh / 2, 0xFF000000 | l.accentColor);
                } else {
                    // striped: not available, not empty
                    for (int sx = cx; sx < cx + barW; sx += Math.max(3, bh * 2)) c.fill(sx, by, Math.min(cx + barW, sx + bh), by + bh, 0x40FFFFFF);
                }
                text(c, l, value, right - vw, ty, small, false, known ? l.textColor : (0xB0 << 24) | (l.textColor & 0xFFFFFF));
                ty += px(13, k);
            }
            if (showArmor.get() || showDistance.get() || showPing.get()) {
                int ix = cx;
                if (showArmor.get()) {
                    int is = px(10, k);
                    float itemScale = is / 16f;
                    for (ItemStack st : s.armor()) {
                        c.push(ix, ty - px(1, k), itemScale);
                        try {
                            c.item(st, 0, 0);
                        } finally {
                            c.pop();
                        }
                        ix += is + px(1, k);
                    }
                    if (s.armor().isEmpty()) {
                        String none = Tr.of("cobalmoon.thud.no_armor");
                        text(c, l, none, ix, ty, small, false, (0xB0 << 24) | (l.textColor & 0xFFFFFF));
                        ix += c.uiWidth(none, small, false);
                    }
                    ix += px(5, k);
                }
                StringBuilder info = new StringBuilder();
                if (showDistance.get()) info.append(String.format(Locale.ROOT, "%.1f m", s.distance()));
                if (showPing.get() && s.player()) { // mobs have no ping
                    if (!info.isEmpty()) info.append("  ·  ");
                    info.append(s.ping() >= 0 ? s.ping() + " ms" : Tr.of("cobalmoon.thud.ping_unknown"));
                }
                if (!info.isEmpty()) {
                    String t = info.toString();
                    int tw = c.uiWidth(t, small, false);
                    text(c, l, t, Math.max(ix, right - tw), ty, small, false, (0xD0 << 24) | (l.textColor & 0xFFFFFF));
                }
            }
        } finally {
            c.setAlpha(prevAlpha);
        }
    }

    private static void text(GuiCanvas c, HudLayout l, String s, int x, int y, int size, boolean bold, int argb) {
        if (l.shadow) c.uiText(s, x + Math.max(1, size / 12), y + Math.max(1, size / 12), size, bold, ((argb >>> 24) * 2 / 3 << 24) | 0x05080F);
        c.uiText(s, x, y, size, bold, argb);
    }

    private static String ellipsize(GuiCanvas c, String s, int w, int size, boolean bold) {
        if (c.uiWidth(s, size, bold) <= w) return s;
        String t = s;
        while (t.length() > 1 && c.uiWidth(t + "…", size, bold) > w) t = t.substring(0, t.length() - 1);
        return t + "…";
    }

    private static int px(float units, float k) { return Math.round(units * k); }

    private final class Card extends HudElement {
        Card(HudLayout l) {
            super("target_hud", "cobalmoon.module.target_hud", l);
        }

        @Override public boolean supportsBackground() { return false; }

        @Override public int width(HudCanvas c, boolean preview) { return W; }

        @Override public int height(HudCanvas c, boolean preview) { return heightUnits(); }

        @Override
        protected boolean shouldRender() { return shown != null && appear(System.currentTimeMillis()) > 0.01f; }

        @Override
        public void render(HudCanvas c, boolean preview) {
            if (!(c instanceof GuiCanvas g)) return;
            Snapshot s = preview ? sample() : shown;
            float a = preview ? 1f : appear(System.currentTimeMillis());
            float k = Math.max(0.5f, (float) Minecraft.getInstance().getWindow().getGuiScale() * g.poseScale());
            float grow = 0.94f + 0.06f * a; // a small grow-in with the fade
            g.push(0, 0, 1f / k);
            try {
                int w = px(W, k), h = px(heightUnits(), k);
                g.push(w * (1 - grow) / 2f, h * (1 - grow) / 2f, grow);
                try {
                    draw(g, 0, 0, k, s, layout(), a);
                } finally {
                    g.pop();
                }
            } finally {
                g.pop();
            }
        }
    }
}
