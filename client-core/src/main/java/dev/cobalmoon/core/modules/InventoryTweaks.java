/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Inventory Tweaks: comfort for inventories and the hotbar, without playing for you. Nothing here clicks, sorts or
 * moves items: it only stops your own accidental actions (locked slots, drop protection), marks things (search,
 * enchantment and potion labels, hotbar keys) or changes how screens look (opening animation, cursor position).
 * The inventory on the HUD is "Inventory HUD" and keys for hotbar slots are "Hotbar Binds"; both already exist.
 *
 * <ul>
 *   <li><b>Search</b>: a field above containers; items that do not match its text are dimmed.</li>
 *   <li><b>Slot locking</b>: with the lock key over one of your slots, it is locked or unlocked. A locked slot cannot be
 *   clicked, swapped or dropped from by you until you unlock it (the same key) or clear the locks.</li>
 *   <li><b>Quick display</b>: a short label on enchanted items (first enchantment and level) and potions (effect and
 *   level), from the item's own data.</li>
 *   <li><b>Drop protection</b>: dropping a valuable item (enchanted, renamed or rare) with the drop key needs a second
 *   press within a moment; it never blocks a drop for good.</li>
 *   <li><b>Container animation</b>, <b>keep cursor</b>, <b>hotbar keys</b> and <b>selected slot colour</b>: looks only.</li>
 * </ul>
 */
public final class InventoryTweaks extends Module {
    public enum Protect { VALUABLE, ALL }

    private static InventoryTweaks instance;

    final BooleanSetting search = setting(new BooleanSetting("search", "cobalmoon.inv.search", true));
    final BooleanSetting slotLock = setting(new BooleanSetting("slot_lock", "cobalmoon.inv.slot_lock", true));
    final StringSetting locked = setting(new StringSetting("locked_slots", "cobalmoon.inv.locked_slots", "", 200));
    final BooleanSetting enchants = setting(new BooleanSetting("enchants", "cobalmoon.inv.enchants", false));
    final BooleanSetting potions = setting(new BooleanSetting("potions", "cobalmoon.inv.potions", false));
    final BooleanSetting dropProtect = setting(new BooleanSetting("drop_protect", "cobalmoon.inv.drop_protect", false));
    final EnumSetting<Protect> protect = setting(new EnumSetting<>("protect", "cobalmoon.inv.protect", Protect.VALUABLE,
            v -> "cobalmoon.inv.protect." + v.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting animation = setting(new BooleanSetting("animation", "cobalmoon.inv.animation", false));
    final NumberSetting animationTime = setting(new NumberSetting("animation_time", "cobalmoon.inv.animation_time", 0.15, 0.05, 0.6, 0.05));
    final BooleanSetting keepCursor = setting(new BooleanSetting("keep_cursor", "cobalmoon.inv.keep_cursor", false));
    final BooleanSetting hotbarKeys = setting(new BooleanSetting("hotbar_keys", "cobalmoon.inv.hotbar_keys", false));
    final ColorSetting hotbarKeysColor = setting(new ColorSetting("hotbar_keys_color", "cobalmoon.inv.hotbar_keys_color", 0xFFEAF0FB));
    final BooleanSetting selectedColor = setting(new BooleanSetting("selected_color", "cobalmoon.inv.selected_color", false));
    final ColorSetting selectedColorValue = setting(new ColorSetting("selected_color_value", "cobalmoon.inv.selected_color_value", 0xFF5B86FF));

    private KeyMapping lockKey;
    private static String query = "";
    private long dropArmedAt;
    private int dropArmedSlot = -1;
    private long screenOpenedAt;
    private double savedX = -1, savedY = -1;

    public InventoryTweaks() {
        super("inventory_tweaks", "cobalmoon.module.inventory_tweaks", "cobalmoon.module.inventory_tweaks.desc", Category.GAMEPLAY);
        instance = this;
        locked.setHidden(true);
        for (var s : List.of(dropProtect, animation, hotbarKeys, selectedColor)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        protect.setHidden(!dropProtect.get());
        animationTime.setHidden(!animation.get());
        hotbarKeysColor.setHidden(!hotbarKeys.get());
        selectedColorValue.setHidden(!selectedColor.get());
    }

    public static InventoryTweaks module() { return instance; }

    private static boolean on() {
        InventoryTweaks m = instance;
        return m != null && m.isEnabled();
    }

    public void bindKey(KeyMapping k) { lockKey = k; }

    public KeyMapping key() { return lockKey; }

    /** The panel's sections. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(search, slotLock), List.of(enchants, potions), List.of(dropProtect, protect),
                List.of(animation, animationTime, keepCursor), List.of(hotbarKeys, hotbarKeysColor, selectedColor, selectedColorValue));
    }

    // ---- search ------------------------------------------------------------------------------------------

    private static net.minecraft.client.gui.components.EditBox field;

    /** The search field of the open container, if any (keys go to it while it has focus). */
    public static net.minecraft.client.gui.components.EditBox field() {
        return field != null && field.isFocused() ? field : null;
    }

    /** Adds the search field above containers (not the creative inventory, which has its own) as they open. */
    public static void register() {
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> cs)) return;
            screenOpened();
            field = null;
            if (!searchOn() || screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen) return;
            var a = (dev.cobalmoon.core.mixin.ContainerScreenAccessor) cs;
            var box = new net.minecraft.client.gui.components.EditBox(client.font, a.cobalmoon$left(), a.cobalmoon$top() - 14,
                    Math.min(a.cobalmoon$width(), 120), 12, Component.literal(Tr.of("cobalmoon.inv.search_hint")));
            box.setHint(Component.literal(Tr.of("cobalmoon.inv.search_hint")));
            box.setMaxLength(40);
            box.setValue(query);
            box.setResponder(InventoryTweaks::setQuery);
            dev.cobalmoon.core.compat.Platform.addWidget(screen, box);
            field = box;
        });
    }

    public static boolean searchOn() { return on() && instance.search.get(); }

    public static String query() { return query; }

    public static void setQuery(String q) { query = q == null ? "" : q; }

    /** Whether an item matches the search text (its name, then its lore and enchantments as shown). Tested via {@link #matches(String, String)}. */
    public static boolean matches(ItemStack stack) {
        String q = query.trim();
        if (q.isEmpty() || stack.isEmpty()) return true;
        if (matches(stack.getHoverName().getString(), q)) return true;
        var lore = stack.get(DataComponents.LORE);
        if (lore != null) for (Component l : lore.lines()) if (matches(l.getString(), q)) return true;
        var ench = stack.getEnchantments();
        for (var e : ench.keySet()) if (matches(e.value().description().getString(), q)) return true;
        return false;
    }

    static boolean matches(String text, String query) {
        return text.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    // ---- slot locking -----------------------------------------------------------------------------------

    /** Your own slots (inventory index) that are locked. Tested. */
    static Set<Integer> parse(String s) {
        Set<Integer> out = new TreeSet<>();
        for (String p : s.split(",")) {
            try {
                int i = Integer.parseInt(p.trim());
                if (i >= 0 && i < 41) out.add(i);
            } catch (NumberFormatException ignored) {
                // not a slot
            }
        }
        return out;
    }

    static String join(Set<Integer> set) {
        StringBuilder b = new StringBuilder();
        for (int i : set) b.append(b.isEmpty() ? "" : ",").append(i);
        return b.toString();
    }

    public static boolean isLocked(Slot slot) {
        return slot != null && slot.container instanceof Inventory && isLockedIndex(slot.getContainerSlot());
    }

    public static boolean isLockedIndex(int inventoryIndex) {
        return on() && instance.slotLock.get() && parse(instance.locked.get()).contains(inventoryIndex);
    }

    /** Locks or unlocks one of your slots; says which. */
    public static void toggleLock(Slot slot) {
        if (!on() || !instance.slotLock.get() || slot == null || !(slot.container instanceof Inventory)) return;
        Set<Integer> set = parse(instance.locked.get());
        int i = slot.getContainerSlot();
        boolean now = !set.remove(i);
        if (now) set.add(i);
        instance.locked.set(join(set));
        dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(Tr.of(now ? "cobalmoon.inv.locked" : "cobalmoon.inv.unlocked")));
    }

    public void clearLocks() { locked.set(""); }

    public int lockCount() { return parse(locked.get()).size(); }

    /** Whether a key press in a container is the lock key. */
    public static boolean isLockKey(net.minecraft.client.input.KeyEvent e) {
        return on() && instance.slotLock.get() && instance.lockKey != null && !instance.lockKey.isUnbound() && instance.lockKey.matches(e);
    }

    /** Whether a key press would move or drop what is in a slot (drop, hotbar number, swap with offhand). */
    public static boolean movesSlot(net.minecraft.client.input.KeyEvent e) {
        var o = Minecraft.getInstance().options;
        if (o.keyDrop.matches(e) || o.keySwapOffhand.matches(e)) return true;
        for (KeyMapping k : o.keyHotbarSlots) if (k.matches(e)) return true;
        return false;
    }

    // ---- drop protection -------------------------------------------------------------------------------

    /** Valuable: enchanted, renamed or above common rarity. */
    static boolean valuable(ItemStack s) {
        return s.isEnchanted() || s.has(DataComponents.CUSTOM_NAME) || s.getRarity() != Rarity.COMMON;
    }

    /** Called before the drop key drops the selected item; false to stop it (a second press goes through). */
    public static boolean allowDrop() {
        if (!on()) return true;
        var p = Minecraft.getInstance().player;
        if (p == null) return true;
        int sel = p.getInventory().getSelectedSlot();
        if (isLockedIndex(sel)) {
            dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.inv.locked_drop")));
            return false;
        }
        InventoryTweaks m = instance;
        if (!m.dropProtect.get()) return true;
        ItemStack s = p.getMainHandItem();
        if (s.isEmpty() || (m.protect.get() == Protect.VALUABLE && !valuable(s))) return true;
        long now = System.currentTimeMillis();
        if (m.dropArmedSlot == sel && now - m.dropArmedAt < 1500) {
            m.dropArmedSlot = -1;
            return true;
        }
        m.dropArmedSlot = sel;
        m.dropArmedAt = now;
        dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(Tr.of("cobalmoon.inv.drop_again", s.getHoverName().getString())));
        return false;
    }

    // ---- labels on slots --------------------------------------------------------------------------------

    /** Draws the marks over a slot (called after Minecraft drew it; position is the slot's own). */
    public static void decorateSlot(GuiCanvas c, Slot slot) {
        if (!on()) return;
        InventoryTweaks m = instance;
        ItemStack s = slot.getItem();
        int x = slot.x, y = slot.y;
        if (m.search.get() && !query.isBlank() && !matches(s)) c.fill(x, y, x + 16, y + 16, 0xB0101420);
        if (!s.isEmpty()) {
            String label = null;
            if (m.enchants.get() && s.isEnchanted()) label = enchantLabel(s);
            if (label == null && m.potions.get()) label = potionLabel(s);
            if (label != null) {
                c.push(x, y, 0.5f);
                c.text(label, 1, 1, 0xFFFFD866, true);
                c.pop();
            }
        }
        if (isLocked(slot)) {
            c.outline(x, y, 16, 16, 0xCCFF5A5A);
            c.push(x + 10, y, 0.5f);
            c.text("✖", 0, 0, 0xFFFF5A5A, true);
            c.pop();
        }
    }

    /** "Sh5": the first enchantment's first letters and level. */
    static String enchantLabel(ItemStack s) {
        var ench = s.getEnchantments();
        for (var e : ench.entrySet()) {
            String name = e.getKey().value().description().getString();
            return shortName(name) + e.getIntValue();
        }
        return null;
    }

    static String potionLabel(ItemStack s) {
        var contents = s.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return null;
        for (var eff : contents.getAllEffects()) {
            String name = eff.getEffect().value().getDisplayName().getString();
            return shortName(name) + (eff.getAmplifier() + 1);
        }
        return null;
    }

    /** Two letters of a name ("Sharpness" → "Sh"). Tested. */
    static String shortName(String name) {
        String n = name.replaceAll("[^\\p{L}]", "");
        return n.length() <= 2 ? n : n.substring(0, 2);
    }

    // ---- screens and hotbar ------------------------------------------------------------------------------

    public static void screenOpened() {
        if (instance != null) instance.screenOpenedAt = System.nanoTime();
    }

    /** 0..1: how far a container's opening animation is (1 = done or off). */
    public static float openProgress() {
        if (!on() || !instance.animation.get()) return 1f;
        float t = (System.nanoTime() - instance.screenOpenedAt) / (float) (instance.animationTime.get() * 1e9);
        return Math.max(0f, Math.min(1f, t));
    }

    /** Remembers where the cursor was when a screen closes, to put it back on the next one. */
    public static void cursorLeft(double x, double y) {
        if (instance != null) {
            instance.savedX = x;
            instance.savedY = y;
        }
    }

    /** Where the cursor goes when a screen opens: the remembered place, or null for Minecraft's centre. */
    public static double[] cursorFor() {
        if (!on() || !instance.keepCursor.get() || instance.savedX < 0) return null;
        return new double[]{instance.savedX, instance.savedY};
    }

    /** Hotbar keys and the selected slot's colour, drawn over Minecraft's hotbar. */
    public void drawHotbar(GuiCanvas c) {
        if (!isEnabled() || (!hotbarKeys.get() && !selectedColor.get())) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;
        int sw = c.screenWidth(), sh = c.screenHeight();
        int left = sw / 2 - 91;
        int sel = mc.player.getInventory().getSelectedSlot();
        if (selectedColor.get()) c.outline(left - 1 + sel * 20, sh - 23, 24, 24, selectedColorValue.get());
        if (hotbarKeys.get()) {
            for (int i = 0; i < 9; i++) {
                String k = mc.options.keyHotbarSlots[i].getTranslatedKeyMessage().getString();
                if (k.length() > 2) k = k.substring(0, 2);
                c.push(left + i * 20 + 3, sh - 20, 0.5f);
                c.text(k, 0, 0, hotbarKeysColor.get(), true);
                c.pop();
            }
        }
    }
}
