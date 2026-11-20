/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Shulkerbox Tooltips: a picture of a shulker box's slots in its tooltip, without placing or opening it.
 *
 * <p>It only reads what the item already carries on your client: the {@code minecraft:container} data the server sent
 * with the item (the same data vanilla uses for the "x items" lines). Nothing is requested from the server and no
 * inventory is looked up. When an item carries no contents (an empty box, or a server that does not send them) the
 * preview says so instead of guessing. Other container items (chests, barrels, dispensers, hoppers, crafters) get the
 * same preview only when they carry that data themselves, e.g. copied with Ctrl + pick block in creative.
 */
public final class ShulkerTooltips extends Module {
    public enum Trigger { HOVER, KEY }
    public enum Mode { NORMAL, COMPACT }
    public enum Style { VANILLA, CUSTOM }

    private static ShulkerTooltips instance;

    final EnumSetting<Trigger> trigger = setting(new EnumSetting<>("trigger", "cobalmoon.shulker.trigger", Trigger.HOVER,
            v -> "cobalmoon.shulker.trigger." + v.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<Mode> mode = setting(new EnumSetting<>("mode", "cobalmoon.shulker.mode", Mode.NORMAL,
            v -> "cobalmoon.shulker.mode." + v.name().toLowerCase(Locale.ROOT)));
    final NumberSetting scale = setting(new NumberSetting("scale", "cobalmoon.shulker.scale", 1, 0.5, 2, 0.05));
    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.shulker.style", Style.VANILLA,
            v -> "cobalmoon.shulker.style." + v.name().toLowerCase(Locale.ROOT)));
    final ColorSetting background = setting(new ColorSetting("background", "cobalmoon.shulker.background", 0xE60E1A3A));
    final ColorSetting border = setting(new ColorSetting("border", "cobalmoon.shulker.border", 0xFF5B86FF));
    final NumberSetting borderWidth = setting(new NumberSetting("border_width", "cobalmoon.shulker.border_width", 1, 0, 4, 1));
    final ColorSetting slot = setting(new ColorSetting("slot", "cobalmoon.shulker.slot", 0x553D6BFF));
    final BooleanSetting others = setting(new BooleanSetting("other_containers", "cobalmoon.shulker.others", true));
    final BooleanSetting hints = setting(new BooleanSetting("hints", "cobalmoon.shulker.hints", true));

    private KeyMapping key;

    public ShulkerTooltips() {
        super("shulker_tooltips", "cobalmoon.module.shulker_tooltips", "cobalmoon.module.shulker_tooltips.desc", Category.VISUAL);
        instance = this;
        style.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        boolean custom = style.get() == Style.CUSTOM;
        background.setHidden(!custom);
        border.setHidden(!custom);
        borderWidth.setHidden(!custom);
        slot.setHidden(!custom);
    }

    public static ShulkerTooltips module() { return instance; }

    public void bindKey(KeyMapping k) { key = k; }

    public KeyMapping key() { return key; }

    public EnumSetting<Trigger> triggerSetting() { return trigger; }

    // ---- what to show -----------------------------------------------------------------------------------

    /** The tooltip data: the slots to draw (or none, with a short note). */
    public record Preview(List<ItemStack> cells, List<String> counts, int columns, String note) implements dev.cobalmoon.core.render.TooltipPicture {
        public boolean grid() { return !cells.isEmpty(); }

        @Override
        public int[] size(int screenHeight) {
            ShulkerTooltips m = instance;
            int text = note == null ? 0 : net.minecraft.client.Minecraft.getInstance().font.width(note);
            return m == null ? new int[]{0, 0} : m.tooltipSize(this, text, screenHeight);
        }

        @Override
        public void draw(GuiCanvas c, int x, int y, int screenHeight) {
            ShulkerTooltips m = instance;
            if (m != null) m.draw(c, this, x, y + 1, m.fitScale(this, Math.max(40, screenHeight - 40)));
        }
    }

    /** Slots and columns of a container block's inventory (27 in rows of 9 when unknown). Tested. */
    static int[] layout(Block block) {
        if (block instanceof DispenserBlock || block instanceof CrafterBlock) return new int[]{9, 3};
        if (block instanceof HopperBlock) return new int[]{5, 5};
        return new int[]{27, 9};
    }

    /**
     * The preview for a hovered item, or empty to leave the tooltip as it is. Called while the tooltip is built, so
     * only for items you are looking at; it copies the stacks it shows and changes nothing.
     */
    public static Optional<TooltipComponent> preview(ItemStack stack) {
        ShulkerTooltips m = instance;
        if (m == null || !m.isEnabled() || stack.isEmpty() || !(stack.getItem() instanceof BlockItem bi)) return Optional.empty();
        Block block = bi.getBlock();
        boolean shulker = block instanceof ShulkerBoxBlock;
        boolean container = block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof DispenserBlock
                || block instanceof HopperBlock || block instanceof CrafterBlock;
        if (!shulker && !(container && m.others.get())) return Optional.empty();
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        boolean hasData = contents != null && !contents.equals(ItemContainerContents.EMPTY);
        if (!hasData) {
            // only shulker boxes say so: a chest item without data is just a chest
            return shulker && m.hints.get() ? Optional.of(note(Tr.of("cobalmoon.shulker.no_data"))) : Optional.empty();
        }
        if (m.trigger.get() == Trigger.KEY && !m.keyHeld()) {
            return m.hints.get() ? Optional.of(note(Tr.of("cobalmoon.shulker.hold", keyName(m.key)))) : Optional.empty();
        }
        int[] lay = layout(block);
        NonNullList<ItemStack> slots = NonNullList.withSize(lay[0], ItemStack.EMPTY);
        contents.copyInto(slots);
        return Optional.of(m.mode.get() == Mode.COMPACT ? compact(slots) : normal(slots, lay[1]));
    }

    private static Preview note(String text) {
        return new Preview(List.of(), List.of(), 0, text);
    }

    /** Every slot in its place. Tested. */
    static Preview normal(List<ItemStack> slots, int columns) {
        List<ItemStack> cells = new ArrayList<>(slots);
        List<String> counts = new ArrayList<>();
        for (ItemStack s : cells) counts.add(s.isEmpty() || s.getCount() == 1 ? null : String.valueOf(s.getCount()));
        return new Preview(cells, counts, columns, null);
    }

    /** Each kind of item once with its total, most first, in rows of up to 9. Tested. */
    static Preview compact(List<ItemStack> slots) {
        List<ItemStack> kinds = new ArrayList<>();
        List<Integer> totals = new ArrayList<>();
        outer:
        for (ItemStack s : slots) {
            if (s.isEmpty()) continue;
            for (int i = 0; i < kinds.size(); i++) {
                if (ItemStack.isSameItemSameComponents(kinds.get(i), s)) {
                    totals.set(i, totals.get(i) + s.getCount());
                    continue outer;
                }
            }
            kinds.add(s.copyWithCount(1));
            totals.add(s.getCount());
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < kinds.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(totals.get(b), totals.get(a)));
        List<ItemStack> cells = new ArrayList<>();
        List<String> counts = new ArrayList<>();
        for (int i : order) {
            cells.add(kinds.get(i));
            counts.add(totals.get(i) == 1 ? null : shortCount(totals.get(i)));
        }
        if (cells.isEmpty()) return note(Tr.of("cobalmoon.shulker.no_data"));
        return new Preview(cells, counts, Math.min(9, cells.size()), null);
    }

    /** "1728" as "1.7k" so it fits a slot. Tested. */
    static String shortCount(int n) {
        if (n < 1000) return String.valueOf(n);
        double k = n / 1000.0;
        return (k < 10 ? String.format(Locale.ROOT, "%.1f", k) : String.valueOf(Math.round(k))) + "k";
    }

    private boolean keyHeld() {
        return key != null && !key.isUnbound() && Platform.isPhysicalKeyDown(key);
    }

    static String keyName(KeyMapping k) {
        return k == null || k.isUnbound() ? "?" : k.getTranslatedKeyMessage().getString();
    }

    // ---- drawing (shared by both versions and the panel's preview) ---------------------------------------

    static final int CELL = 18, PAD = 3;

    /** Size of the preview at scale 1, in GUI pixels. */
    public static int[] size(Preview p, int textWidth) {
        if (!p.grid()) return new int[]{textWidth, 10};
        int rows = (p.cells().size() + p.columns() - 1) / p.columns();
        return new int[]{p.columns() * CELL + PAD * 2, rows * CELL + PAD * 2};
    }

    /** The scale in use, smaller when the preview would be taller than {@code maxHeight}. */
    public double fitScale(Preview p, int maxHeight) {
        double s = scale.get();
        int h = size(p, 0)[1];
        if (h * s > maxHeight && h > 0) s = Math.max(0.5, maxHeight / (double) h);
        return s;
    }

    /** Draws the preview with its top-left corner at (x, y), in the canvas's units. */
    public void draw(GuiCanvas c, Preview p, int x, int y, double s) {
        if (!p.grid()) {
            c.text(p.note(), x, y + 1, 0xFF9AA4BC, true);
            return;
        }
        int[] sz = size(p, 0);
        c.push(x, y, (float) s);
        boolean custom = style.get() == Style.CUSTOM;
        if (custom) {
            int t = borderWidth.intValue();
            c.fill(0, 0, sz[0], sz[1], background.get());
            if (t > 0) {
                int b = border.get();
                c.fill(0, 0, sz[0], t, b);
                c.fill(0, sz[1] - t, sz[0], sz[1], b);
                c.fill(0, t, t, sz[1] - t, b);
                c.fill(sz[0] - t, t, sz[0], sz[1] - t, b);
            }
        }
        for (int i = 0; i < p.cells().size(); i++) {
            int cx = PAD + (i % p.columns()) * CELL, cy = PAD + (i / p.columns()) * CELL;
            if (custom) {
                c.fill(cx + 1, cy + 1, cx + CELL - 1, cy + CELL - 1, slot.get());
            } else { // like an inventory slot: dark top-left edge, light bottom-right edge
                c.fill(cx, cy, cx + CELL, cy + CELL, 0xFF8B8B8B);
                c.fill(cx, cy, cx + CELL - 1, cy + 1, 0xFF373737);
                c.fill(cx, cy, cx + 1, cy + CELL - 1, 0xFF373737);
                c.fill(cx + 1, cy + CELL - 1, cx + CELL, cy + CELL, 0xFFFFFFFF);
                c.fill(cx + CELL - 1, cy + 1, cx + CELL, cy + CELL, 0xFFFFFFFF);
            }
            ItemStack st = p.cells().get(i);
            if (!st.isEmpty()) c.itemWithCount(st, cx + 1, cy + 1, p.counts().get(i));
        }
        c.pop();
    }

    /** Size of a preview as the tooltip lays it out (scaled, and never taller than the screen). */
    public int[] tooltipSize(Preview p, int textWidth, int screenHeight) {
        int[] sz = size(p, textWidth);
        if (!p.grid()) return new int[]{sz[0], sz[1] + 2};
        double s = fitScale(p, Math.max(40, screenHeight - 40));
        return new int[]{(int) Math.ceil(sz[0] * s), (int) Math.ceil(sz[1] * s) + 2};
    }

    // ---- panel ------------------------------------------------------------------------------------------

    /** A sample box for the panel's preview (not a real item). */
    public static Preview sample(Mode mode) {
        NonNullList<ItemStack> slots = NonNullList.withSize(27, ItemStack.EMPTY);
        slots.set(0, new ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD));
        slots.set(1, new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 12));
        slots.set(2, new ItemStack(net.minecraft.world.item.Items.ENDER_PEARL, 16));
        slots.set(4, new ItemStack(net.minecraft.world.item.Items.OBSIDIAN, 64));
        slots.set(5, new ItemStack(net.minecraft.world.item.Items.OBSIDIAN, 64));
        slots.set(9, new ItemStack(net.minecraft.world.item.Items.EXPERIENCE_BOTTLE, 32));
        slots.set(13, new ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING));
        slots.set(22, new ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 40));
        return mode == Mode.COMPACT ? compact(slots) : normal(slots, 9);
    }

    public Mode mode() { return mode.get(); }

    public double scale() { return scale.get(); }

    public static int keyCode(KeyMapping k) {
        try {
            return InputConstants.getKey(k.saveString()).getValue();
        } catch (RuntimeException e) {
            return InputConstants.UNKNOWN.getValue();
        }
    }
}
