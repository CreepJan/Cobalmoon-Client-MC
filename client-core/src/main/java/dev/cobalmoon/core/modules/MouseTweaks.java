/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mouse Tweaks: faster inventory handling with the mouse, inside inventory screens only.
 *
 * <p>Every tweak is made of the same inventory clicks you could do by hand (pick up, place one, shift-click), sent
 * through the game's own inventory click call, so the server checks them exactly like normal clicks. Each mouse
 * action of yours gives a handful of clicks at most; nothing repeats on its own. All tweaks start off (vanilla), and
 * nothing changes outside inventory screens or in the creative inventory (it handles items differently).
 */
public final class MouseTweaks extends Module {
    public enum Order { LAST_TO_FIRST, FIRST_TO_LAST }
    public enum Direction { DOWN_PUSH, UP_PUSH }
    public enum Scaling { PROPORTIONAL, ONE_PER_EVENT }

    /** Upper bound of clicks one scroll event can produce. */
    static final int MAX_ITEMS_PER_EVENT = 64;

    private static MouseTweaks instance;

    final BooleanSetting rmb = setting(new BooleanSetting("rmb", "cobalmoon.mousetweaks.rmb", false));
    final BooleanSetting lmbItem = setting(new BooleanSetting("lmb_item", "cobalmoon.mousetweaks.lmb_item", false));
    final BooleanSetting lmbEmpty = setting(new BooleanSetting("lmb_empty", "cobalmoon.mousetweaks.lmb_empty", false));
    final BooleanSetting wheel = setting(new BooleanSetting("wheel", "cobalmoon.mousetweaks.wheel", false));
    final EnumSetting<Order> order = setting(new EnumSetting<>("wheel_order", "cobalmoon.mousetweaks.order", Order.LAST_TO_FIRST,
            o -> "cobalmoon.mousetweaks.order." + o.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Direction> direction = setting(new EnumSetting<>("scroll_direction", "cobalmoon.mousetweaks.direction", Direction.DOWN_PUSH,
            o -> "cobalmoon.mousetweaks.direction." + o.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Scaling> scaling = setting(new EnumSetting<>("scroll_scaling", "cobalmoon.mousetweaks.scaling", Scaling.PROPORTIONAL,
            o -> "cobalmoon.mousetweaks.scaling." + o.name().toLowerCase(Locale.ROOT)));
    final NumberSetting perStep = setting(new NumberSetting("per_step", "cobalmoon.mousetweaks.per_step", 1, 1, 16, 1));

    public MouseTweaks() {
        super("mouse_tweaks", "cobalmoon.module.mouse_tweaks", "cobalmoon.module.mouse_tweaks.desc", Category.GAMEPLAY);
        instance = this;
        // all shown, with explanations, by the module's own panel
        rmb.setHidden(true);
        lmbItem.setHidden(true);
        lmbEmpty.setHidden(true);
        wheel.setHidden(true);
        order.setHidden(true);
        direction.setHidden(true);
        scaling.setHidden(true);
        perStep.setHidden(true);
    }

    public static MouseTweaks module() { return instance; }

    public BooleanSetting rmbSetting() { return rmb; }
    public BooleanSetting lmbItemSetting() { return lmbItem; }
    public BooleanSetting lmbEmptySetting() { return lmbEmpty; }
    public BooleanSetting wheelSetting() { return wheel; }
    public EnumSetting<Order> orderSetting() { return order; }
    public EnumSetting<Direction> directionSetting() { return direction; }
    public EnumSetting<Scaling> scalingSetting() { return scaling; }
    public NumberSetting perStepSetting() { return perStep; }

    // ---- pure rules (tested) ----------------------------------------------------------------------

    /** Whether a scroll of {@code delta} pushes items out of the hovered slot (else it pulls them in). */
    static boolean pushes(double delta, Direction dir) {
        return (delta < 0) == (dir == Direction.DOWN_PUSH);
    }

    /** Wheel steps for this event; {@code acc[0]} carries fractions between events (touchpads, smooth wheels). */
    static int steps(double delta, Scaling scaling, double[] acc) {
        if (delta == 0) return 0;
        if (scaling == Scaling.ONE_PER_EVENT) {
            acc[0] = 0;
            return 1;
        }
        if (Math.signum(acc[0]) != 0 && Math.signum(acc[0]) != Math.signum(delta)) acc[0] = 0; // direction changed
        acc[0] += delta;
        int n = (int) Math.floor(Math.abs(acc[0]));
        acc[0] -= Math.signum(acc[0]) * n;
        return n;
    }

    /** Items to move: steps x items per step, never more than the source has, the target fits or the cap. */
    static int amount(int steps, int perStep, int available, int space) {
        long want = (long) steps * perStep;
        return (int) Math.max(0, Math.min(Math.min(want, MAX_ITEMS_PER_EVENT), Math.min(available, space)));
    }

    /** Gathering a slot into the cursor (place, then pick up all) only when it all fits in one stack. */
    static boolean gatherFits(int slotCount, int cursorCount, int maxStack) {
        return slotCount > 0 && cursorCount < maxStack && slotCount + cursorCount <= maxStack;
    }

    /** Indices in the chosen search order. */
    static <T> List<T> ordered(List<T> list, Order order) {
        List<T> out = new ArrayList<>(list);
        if (order == Order.LAST_TO_FIRST) Collections.reverse(out);
        return out;
    }

    // ---- gestures ----------------------------------------------------------------------------------

    private enum Gesture { NONE, RMB_PLACE, LMB_GATHER, LMB_SHIFT_ALL, LMB_SHIFT_SAME }

    private Gesture gesture = Gesture.NONE;
    private int gestureButton = -1;
    private Item gestureItem;
    private final Set<Slot> visited = new HashSet<>();
    private final double[] scrollAcc = {0};

    /** True on inventory screens the tweaks support (not the creative inventory). */
    public static boolean supported(AbstractContainerScreen<?> screen) {
        MouseTweaks m = instance;
        return m != null && m.isEnabled() && !(screen instanceof CreativeModeInventoryScreen)
                && Minecraft.getInstance().player != null && Minecraft.getInstance().gameMode != null;
    }

    /** Mouse button down on a slot. True when the tweak took over the click (vanilla must not handle it). */
    public static boolean press(AbstractContainerScreen<?> screen, AbstractContainerMenu menu, Slot slot, int button, boolean shift) {
        MouseTweaks m = instance;
        if (m == null) return false;
        m.gesture = Gesture.NONE;
        m.visited.clear();
        if (!supported(screen) || slot == null) return false;
        ItemStack carried = menu.getCarried();
        if (button == 1 && m.rmb.get() && !carried.isEmpty() && !shift) {
            m.begin(Gesture.RMB_PLACE, button, carried.getItem(), slot);
            m.placeOne(menu, slot);
            return true; // replaces vanilla's right-drag, which would only place on release
        }
        if (button == 0 && m.lmbItem.get() && !carried.isEmpty() && shift && slot.hasItem()
                && ItemStack.isSameItemSameComponents(slot.getItem(), carried)) {
            m.begin(Gesture.LMB_SHIFT_SAME, button, carried.getItem(), slot);
            click(menu, slot, 0, true);
            return true;
        }
        if (button == 0 && m.lmbEmpty.get() && carried.isEmpty() && slot.hasItem()) {
            // vanilla handles this first click (pick up / shift-click); the drag continues it over more slots
            m.begin(shift ? Gesture.LMB_SHIFT_ALL : Gesture.LMB_GATHER, button, slot.getItem().getItem(), slot);
        }
        return false;
    }

    private void begin(Gesture g, int button, Item item, Slot first) {
        gesture = g;
        gestureButton = button;
        gestureItem = item;
        visited.add(first);
    }

    /** The mouse moved onto another slot while a gesture is running. True when the tweak handles the drag. */
    public static boolean drag(AbstractContainerScreen<?> screen, AbstractContainerMenu menu, Slot slot) {
        MouseTweaks m = instance;
        if (m == null || m.gesture == Gesture.NONE) return false;
        if (!supported(screen)) {
            m.gesture = Gesture.NONE;
            return false;
        }
        if (slot == null || !m.visited.add(slot)) return true; // each slot once per drag
        ItemStack carried = menu.getCarried();
        switch (m.gesture) {
            case RMB_PLACE -> m.placeOne(menu, slot);
            case LMB_SHIFT_ALL -> {
                if (slot.hasItem() && !(slot instanceof ResultSlot)) click(menu, slot, 0, true);
            }
            case LMB_SHIFT_SAME -> {
                if (slot.hasItem() && slot.getItem().is(m.gestureItem) && !(slot instanceof ResultSlot)) click(menu, slot, 0, true);
            }
            case LMB_GATHER -> {
                ItemStack s = slot.getItem();
                if (!carried.isEmpty() && carried.is(m.gestureItem) && !(slot instanceof ResultSlot)
                        && ItemStack.isSameItemSameComponents(s, carried) && slot.mayPlace(carried)
                        && slot.mayPickup(Minecraft.getInstance().player)
                        && gatherFits(s.getCount(), carried.getCount(), carried.getMaxStackSize())) {
                    click(menu, slot, 0, false); // the cursor joins the slot...
                    click(menu, slot, 0, false); // ...and the whole stack comes back to the cursor
                }
            }
            default -> { }
        }
        return true;
    }

    /** Mouse button released. True when vanilla must not see it (the press was ours). */
    public static boolean release(int button) {
        MouseTweaks m = instance;
        if (m == null || m.gesture == Gesture.NONE || button != m.gestureButton) return false;
        boolean ours = m.gesture == Gesture.RMB_PLACE || m.gesture == Gesture.LMB_SHIFT_SAME;
        m.gesture = Gesture.NONE;
        m.visited.clear();
        return ours;
    }

    private void placeOne(AbstractContainerMenu menu, Slot slot) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty() || slot instanceof ResultSlot || !slot.mayPlace(carried)) return;
        ItemStack s = slot.getItem();
        if (!s.isEmpty() && (!ItemStack.isSameItemSameComponents(s, carried) || s.getCount() >= slot.getMaxStackSize(s))) return;
        click(menu, slot, 1, false);
    }

    // ---- wheel ---------------------------------------------------------------------------------------

    /** Scroll over a slot. True when the wheel tweak used the event. */
    public static boolean scroll(AbstractContainerScreen<?> screen, AbstractContainerMenu menu, Slot slot, double delta) {
        MouseTweaks m = instance;
        if (m == null || !m.wheel.get() || !supported(screen) || slot == null || delta == 0) return false;
        if (!menu.getCarried().isEmpty() || slot instanceof ResultSlot) return false;
        boolean push = pushes(delta, m.direction.get());
        if (push && !slot.hasItem()) return false;
        if (!push && (!slot.hasItem() || slot.getItem().getCount() >= slot.getMaxStackSize(slot.getItem()))) return false;
        List<Slot> other = otherSection(menu, slot);
        if (other.isEmpty()) return false;
        int steps = steps(delta, m.scaling.get(), m.scrollAcc);
        if (steps == 0) return true;
        int want = amount(steps, m.perStep.intValue(), Integer.MAX_VALUE, Integer.MAX_VALUE);
        if (push) {
            ItemStack item = slot.getItem();
            for (Slot target : targets(other, item, m.order.get())) {
                if (want <= 0 || !slot.hasItem()) break;
                want -= move(menu, slot, target, want);
            }
        } else {
            ItemStack item = slot.getItem().copy();
            for (Slot source : ordered(other, m.order.get())) {
                if (want <= 0) break;
                ItemStack s = source.getItem();
                if (s.isEmpty() || !ItemStack.isSameItemSameComponents(s, item) || source instanceof ResultSlot
                        || !source.mayPickup(Minecraft.getInstance().player)) continue;
                want -= move(menu, source, slot, want);
            }
        }
        return true;
    }

    /** Target slots for pushed items: stacks of the same item first, then empty slots, each in the search order. */
    private static List<Slot> targets(List<Slot> other, ItemStack item, Order order) {
        List<Slot> same = new ArrayList<>(), empty = new ArrayList<>();
        for (Slot s : ordered(other, order)) {
            if (s instanceof ResultSlot || !s.mayPlace(item)) continue;
            ItemStack in = s.getItem();
            if (in.isEmpty()) empty.add(s);
            else if (ItemStack.isSameItemSameComponents(in, item) && in.getCount() < s.getMaxStackSize(in)) same.add(s);
        }
        same.addAll(empty);
        return same;
    }

    /**
     * The other part of the screen: the container if the slot is in your inventory and the other way round. In your own
     * inventory screen, hotbar and main inventory (the crafting grid and armour are left alone).
     */
    static List<Slot> otherSection(AbstractContainerMenu menu, Slot slot) {
        List<Slot> out = new ArrayList<>();
        boolean inPlayer = isPlayerStorage(slot);
        if (menu instanceof InventoryMenu) {
            if (!inPlayer) return out;
            boolean hotbar = slot.getContainerSlot() < 9;
            for (Slot s : menu.slots) if (isPlayerStorage(s) && (s.getContainerSlot() < 9) != hotbar) out.add(s);
            return out;
        }
        for (Slot s : menu.slots) {
            if (s == slot || s instanceof ResultSlot) continue;
            if (inPlayer ? !(s.container instanceof Inventory) : isPlayerStorage(s)) out.add(s);
        }
        return out;
    }

    /** Your hotbar and main inventory (not armour or the off hand). */
    private static boolean isPlayerStorage(Slot s) {
        return s.container instanceof Inventory && s.getContainerSlot() < 36;
    }

    /**
     * Moves up to {@code n} items with ordinary clicks: the whole stack with two left clicks, or part of it by picking
     * the stack up, placing one item per right click and putting the rest back. Returns how many were moved.
     */
    private static int move(AbstractContainerMenu menu, Slot from, Slot to, int n) {
        ItemStack src = from.getItem();
        if (src.isEmpty() || !menu.getCarried().isEmpty() || !to.mayPlace(src)) return 0;
        ItemStack dst = to.getItem();
        int space = dst.isEmpty() ? to.getMaxStackSize(src) : ItemStack.isSameItemSameComponents(dst, src) ? to.getMaxStackSize(dst) - dst.getCount() : 0;
        int total = src.getCount(); // read before clicking: the stack object moves to the cursor
        int k = amount(1, n, total, space);
        if (k <= 0) return 0;
        click(menu, from, 0, false);
        if (k == total) {
            click(menu, to, 0, false);
        } else {
            for (int i = 0; i < k; i++) click(menu, to, 1, false);
        }
        if (!menu.getCarried().isEmpty()) click(menu, from, 0, false); // the rest goes back where it was
        return k;
    }

    private static void click(AbstractContainerMenu menu, Slot slot, int button, boolean quickMove) {
        Platform.containerClick(menu.containerId, slot.index, button, quickMove);
    }
}
