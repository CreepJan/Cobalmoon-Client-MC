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
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.render.GuiCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * PvP Items: how many of your key items you carry (pearls, gapples, totems, crystals, arrows, blocks… chosen by kind
 * of PvP or by hand) in a HUD counter, and on the hotbar itself: the seconds left on an item's cooldown, a bar or a
 * fill that empties as it comes back, the total you carry on the slot, and a flash when it is ready again. All of it
 * is what your own inventory and Minecraft's cooldowns already know; nothing is used, moved or sent.
 */
public final class PvpItems extends Module {
    /** Item lists for each kind of PvP; "@blocks" counts every placeable block. */
    public enum Kit {
        SWORD("minecraft:ender_pearl,minecraft:golden_apple,minecraft:enchanted_golden_apple,minecraft:totem_of_undying"),
        CRYSTAL("minecraft:end_crystal,minecraft:obsidian,minecraft:respawn_anchor,minecraft:glowstone,minecraft:totem_of_undying,minecraft:experience_bottle,minecraft:ender_pearl"),
        UHC("minecraft:golden_apple,minecraft:arrow,minecraft:water_bucket,minecraft:lava_bucket,minecraft:cobweb"),
        BRIDGE("@blocks,minecraft:golden_apple,minecraft:arrow"),
        BOW("minecraft:arrow,minecraft:spectral_arrow,minecraft:tipped_arrow,minecraft:golden_apple"),
        POTION("minecraft:splash_potion,minecraft:ender_pearl,minecraft:golden_carrot,minecraft:cooked_beef"),
        MACE("minecraft:wind_charge,minecraft:ender_pearl,minecraft:totem_of_undying,minecraft:golden_apple"),
        CUSTOM("");

        final String items;

        Kit(String items) { this.items = items; }

        /** The item list this kind counts (what the "items" setting holds when it is chosen). */
        public String items() { return items; }
    }

    public enum Bar { BAR, FILL, NONE }

    private static PvpItems instance;

    final EnumSetting<Kit> kit = setting(new EnumSetting<>("kit", "cobalmoon.pvpitems.kit", Kit.SWORD,
            k -> "cobalmoon.pvpitems.kit." + k.name().toLowerCase(Locale.ROOT)));
    final StringSetting items = setting(new StringSetting("items", "cobalmoon.pvpitems.items", Kit.SWORD.items, 600));
    // hotbar
    final BooleanSetting hotbarTime = setting(new BooleanSetting("hotbar_time", "cobalmoon.pvpitems.hotbar_time", true));
    final EnumSetting<Bar> hotbarBar = setting(new EnumSetting<>("hotbar_bar", "cobalmoon.pvpitems.hotbar_bar", Bar.BAR,
            b -> "cobalmoon.pvpitems.bar." + b.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting hotbarTotals = setting(new BooleanSetting("hotbar_totals", "cobalmoon.pvpitems.hotbar_totals", true));
    final BooleanSetting readyFlash = setting(new BooleanSetting("ready_flash", "cobalmoon.pvpitems.ready_flash", true));
    final ColorSetting cooldownColor = setting(new ColorSetting("cooldown_color", "cobalmoon.pvpitems.cooldown_color", 0xFFFF8A5B));
    final ColorSetting readyColor = setting(new ColorSetting("ready_color", "cobalmoon.pvpitems.ready_color", 0xFF4ADE9B));
    // counter
    final BooleanSetting horizontal = setting(new BooleanSetting("horizontal", "cobalmoon.pvpitems.horizontal", false));
    final BooleanSetting hideEmpty = setting(new BooleanSetting("hide_empty", "cobalmoon.pvpitems.hide_empty", false));
    final BooleanSetting counterCooldown = setting(new BooleanSetting("counter_cooldown", "cobalmoon.pvpitems.counter_cooldown", true));
    final NumberSetting low = setting(new NumberSetting("low", "cobalmoon.pvpitems.low", 2, 0, 32, 1));
    final ColorSetting lowColor = setting(new ColorSetting("low_color", "cobalmoon.pvpitems.low_color", 0xFFFF6B6B));

    /** The parsed list (rebuilt only when the text changes). */
    private List<Item> tracked = List.of();
    private boolean blocks;
    /** Per item: the cooldown seen last frame and how fast it falls, to tell the seconds left. */
    private final Map<Item, Cd> cooldowns = new IdentityHashMap<>();

    public PvpItems() {
        super("pvp_items", "cobalmoon.module.pvp_items", "cobalmoon.module.pvp_items.desc", Category.HUD);
        instance = this;
        kit.onChange(v -> { if (v != Kit.CUSTOM) items.set(v.items); });
        items.onChange(v -> parse());
        hotbarBar.onChange(v -> refresh());
        parse();
        refresh();
        hud(new Counter(new HudLayout(Anchor.BOTTOM_RIGHT, 6, 6)));
        on(dev.cobalmoon.api.event.Events.ClientTick.class, e -> tickCooldowns());
    }

    private void refresh() {
        lowColor.setHidden(low.intValue() <= 0);
    }

    public static PvpItems module() { return instance; }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(kit, items),
                List.of(hotbarTime, hotbarBar, hotbarTotals, readyFlash, cooldownColor, readyColor),
                List.of(horizontal, hideEmpty, counterCooldown, low, lowColor));
    }

    /** The ids in the list, in order ("@blocks" kept as is). Tested. */
    static List<String> ids(String csv) {
        List<String> out = new ArrayList<>();
        for (String s : csv.split("[,\\s]+")) {
            String id = s.trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty()) continue;
            if (!id.startsWith("@") && !id.contains(":")) id = "minecraft:" + id;
            if (!out.contains(id)) out.add(id);
        }
        return out;
    }

    private void parse() {
        List<Item> out = new ArrayList<>();
        boolean b = false;
        for (String id : ids(items.get())) {
            if (id.equals("@blocks")) {
                b = true;
                continue;
            }
            try {
                Identifier rid = Identifier.tryParse(id);
                if (rid == null) continue;
                BuiltInRegistries.ITEM.getOptional(rid).filter(i -> i != Items.AIR && !out.contains(i)).ifPresent(out::add);
            } catch (Throwable ignored) {
                // no registries (unit tests): the list stays as text
            }
        }
        tracked = out;
        blocks = b;
    }

    private boolean tracks(ItemStack s) {
        if (s.isEmpty()) return false;
        return tracked.contains(s.getItem()) || (blocks && s.getItem() instanceof BlockItem);
    }

    /** How many of {@code item} you carry (for "@blocks": every block). */
    static int count(Player p, Item item, boolean anyBlock) {
        int n = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (anyBlock ? s.getItem() instanceof BlockItem : s.getItem() == item) n += s.getCount();
        }
        return n;
    }

    /**
     * Seconds left from the cooldown share now and a moment ago: how fast it falls tells the length. NaN until known.
     * Tested.
     */
    static float secondsLeft(float pct, float prevPct, float dt) {
        if (pct <= 0f || dt <= 0f || prevPct <= pct) return Float.NaN;
        float rate = (prevPct - pct) / dt;
        return pct / rate;
    }

    /** Per item, updated once a tick: last share, when it was read, seconds left (and when), when it became ready. */
    private static final class Cd {
        float pct, secs = Float.NaN;
        long at, secsAt, readyAt;
    }

    private void tickCooldowns() {
        Player p = Minecraft.getInstance().player;
        if (p == null) return;
        long now = System.nanoTime();
        for (Item item : tracked) {
            float pct = p.getCooldowns().getCooldownPercent(new ItemStack(item), 0f);
            Cd st = cooldowns.computeIfAbsent(item, k -> new Cd());
            if (pct > 0f) {
                float s = secondsLeft(pct, st.pct, (now - st.at) / 1e9f);
                if (!Float.isNaN(s)) {
                    st.secs = s;
                    st.secsAt = now;
                }
            } else {
                if (st.pct > 0f) st.readyAt = now; // just became ready
                st.secs = Float.NaN;
            }
            st.pct = pct;
            st.at = now;
        }
    }

    /** The cooldown of an item now: {share 0..1, seconds left or NaN, seconds since it became ready}. */
    private float[] cooldown(Player p, Item item, long now) {
        float pct = p.getCooldowns().getCooldownPercent(new ItemStack(item), 0f);
        Cd st = cooldowns.get(item);
        if (st == null) return new float[]{pct, Float.NaN, 999f};
        float secs = Float.isNaN(st.secs) ? Float.NaN : Math.max(0f, st.secs - (now - st.secsAt) / 1e9f);
        float since = st.readyAt == 0 ? 999f : (now - st.readyAt) / 1e9f;
        return new float[]{pct, pct > 0f ? secs : Float.NaN, since};
    }

    private static String fmt(float secs) {
        return secs >= 10 ? String.valueOf(Math.round(secs)) : String.format(Locale.ROOT, "%.1f", secs);
    }

    // ---- the hotbar -------------------------------------------------------------------------------------------

    /** Draws on the hotbar slots (called with the HUD, after Minecraft's hotbar). */
    public void drawHotbar(GuiCanvas c) {
        if (!isEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || p.isSpectator() || tracked.isEmpty() && !blocks) return;
        int sw = c.screenWidth(), sh = c.screenHeight();
        int left = sw / 2 - 91;
        long now = System.nanoTime();
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            if (!tracks(s)) continue;
            int x = left + i * 20 + 3, y = sh - 19;
            float[] cd = cooldown(p, s.getItem(), now);
            float pct = cd[0];
            if (pct > 0f) {
                int col = KeystrokesModule.blend(cooldownColor.get(), readyColor.get(), 1f - pct);
                switch (hotbarBar.get()) {
                    case BAR -> {
                        c.fill(x, y + 15, x + 16, y + 17, 0xCC000000);
                        c.fill(x, y + 15, x + Math.round(16 * (1f - pct)), y + 16, 0xFF000000 | col);
                    }
                    case FILL -> c.fill(x, y + Math.round(16 * (1 - pct)), x + 16, y + 16, (0x70 << 24) | (col & 0xFFFFFF));
                    case NONE -> { }
                }
                if (hotbarTime.get()) {
                    // the seconds on a small dark plate in the middle of the slot, readable over any item
                    String t = Float.isNaN(cd[1]) ? Math.round(pct * 100) + "%" : fmt(cd[1]);
                    c.push(x + 8, y + 5, 0.75f);
                    int tw = c.textWidth(t);
                    c.fill(-tw / 2 - 2, -2, tw - tw / 2 + 1, c.fontHeight() + 1, 0xB0050A1C);
                    c.text(t, -tw / 2, 0, 0xFFFFFFFF, true);
                    c.pop();
                }
            } else if (readyFlash.get() && cd[2] < 0.35f) {
                int a = Math.round(255 * (1f - cd[2] / 0.35f));
                c.outline(x - 1, y - 1, 18, 18, (a << 24) | (readyColor.get() & 0xFFFFFF));
            }
            if (hotbarTotals.get()) {
                int total = count(p, s.getItem(), blocks && s.getItem() instanceof BlockItem && !tracked.contains(s.getItem()));
                if (total > s.getCount()) {
                    String t = String.valueOf(total);
                    c.push(x, y, 0.5f);
                    c.text(t, 0, 0, 0xFFE9EDF2, true);
                    c.pop();
                }
            }
        }
    }

    // ---- the counter ------------------------------------------------------------------------------------------

    /** One row of the counter: the item shown, how many, its cooldown. */
    private record Row(ItemStack icon, int count, float pct, float secs) {}

    private List<Row> rows(boolean preview) {
        Player p = Minecraft.getInstance().player;
        List<Row> out = new ArrayList<>();
        long now = System.nanoTime();
        for (Item item : tracked) {
            int n = p == null ? 0 : count(p, item, false);
            float[] cd = p == null ? new float[]{0, Float.NaN, 999} : cooldown(p, item, now);
            if (preview && p == null) n = 8;
            if (n == 0 && hideEmpty.get() && !preview) continue;
            out.add(new Row(new ItemStack(item), n, cd[0], cd[1]));
        }
        if (blocks) {
            int n = p == null ? 0 : count(p, Items.AIR, true);
            if (n > 0 || !hideEmpty.get() || preview) out.add(new Row(new ItemStack(Items.STONE), preview && n == 0 ? 64 : n, 0, Float.NaN));
        }
        return out;
    }

    private final class Counter extends HudElement {
        Counter(HudLayout l) {
            super("pvp_items", "cobalmoon.module.pvp_items", l);
        }

        @Override
        protected boolean shouldRender() { return !rows(false).isEmpty(); }

        private String text(Row r) {
            String s = String.valueOf(r.count());
            if (counterCooldown.get() && r.pct() > 0f) s += " " + (Float.isNaN(r.secs()) ? Math.round(r.pct() * 100) + "%" : fmt(r.secs()) + "s");
            return s;
        }

        private int cell(HudCanvas c, Row r) { return c.style().iconSize() + 2 + c.styledWidth(text(r)); }

        private int rowH(HudCanvas c) { return Math.max(c.style().iconSize(), c.lineHeight()) + 1; }

        @Override
        public int width(HudCanvas c, boolean preview) {
            int w = 0;
            for (Row r : rows(preview)) w = horizontal.get() ? w + cell(c, r) + 6 : Math.max(w, cell(c, r));
            if (horizontal.get() && w > 0) w -= 6;
            return Math.max(20, w) + c.style().padding() * 2;
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            int n = Math.max(1, rows(preview).size());
            return (horizontal.get() ? rowH(c) : n * rowH(c)) + c.style().padding() * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            HudLayout l = layout();
            int pad = c.style().padding(), ic = c.style().iconSize(), rh = rowH(c);
            int x = pad, y = pad;
            for (Row r : rows(preview)) {
                if (c instanceof GuiCanvas g) {
                    g.push(x, y + (rh - ic) / 2f, ic / 16f);
                    try {
                        g.item(r.icon(), 0, 0);
                    } finally {
                        g.pop();
                    }
                }
                int col = low.intValue() > 0 && r.count() <= low.intValue() ? lowColor.get() : r.pct() > 0f ? cooldownColor.get() : l.textColor;
                c.styledText(text(r), x + ic + 2, y + (rh - c.lineHeight()) / 2, col, l.shadow);
                if (horizontal.get()) x += cell(c, r) + 6;
                else y += rh;
            }
        }
    }
}
