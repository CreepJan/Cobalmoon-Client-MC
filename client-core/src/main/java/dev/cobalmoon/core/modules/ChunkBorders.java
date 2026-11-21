/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;

import java.util.List;

/**
 * Chunk Borders: the look of Minecraft's own chunk borders (F3+G). No second grid is drawn: the lines Minecraft draws
 * are shown, hidden, recoloured or made thicker as they are drawn. Loading, render distance and what the server knows
 * are untouched; with the module off (or the borders off) everything is exactly vanilla.
 *
 * <p>Same in 1.21.11 and 26.3 ({@code ChunkBorderRenderer.emitGizmos}). What Minecraft draws, in order:
 * <ul>
 *   <li>red vertical lines at the corners of the chunks around you ("outer corners");</li>
 *   <li>a grid every 2 blocks on the walls of your chunk, yellow with teal lines every 4/8 blocks ("grid");</li>
 *   <li>blue vertical lines at the corners of your chunk ("inner corners");</li>
 *   <li>the 16×16×16 section you are in: a blue box (drawn over blocks by Minecraft) and blue rings every 16 blocks.</li>
 * </ul>
 */
public final class ChunkBorders extends Module {
    /** Minecraft's own colours, the defaults. */
    static final int VANILLA_OUTER = 0x80FF0000, VANILLA_GRID = 0xFFFFFF00, VANILLA_GRID_MAJOR = 0xFF009B9B,
            VANILLA_INNER = 0xFF4040FF, VANILLA_SECTION = 0xFF4040FF;

    private static ChunkBorders instance;

    final BooleanSetting grid = setting(new BooleanSetting("grid", "cobalmoon.chunk.grid", true));
    final ColorSetting gridColor = setting(new ColorSetting("grid_color", "cobalmoon.chunk.grid_color", VANILLA_GRID));
    final ColorSetting gridMajorColor = setting(new ColorSetting("grid_major_color", "cobalmoon.chunk.grid_major_color", VANILLA_GRID_MAJOR));
    final NumberSetting gridWidth = setting(new NumberSetting("grid_width", "cobalmoon.chunk.grid_width", 1, 0.5, 6, 0.5));

    final BooleanSetting inner = setting(new BooleanSetting("inner", "cobalmoon.chunk.inner", true));
    final ColorSetting innerColor = setting(new ColorSetting("inner_color", "cobalmoon.chunk.inner_color", VANILLA_INNER));
    final NumberSetting innerWidth = setting(new NumberSetting("inner_width", "cobalmoon.chunk.inner_width", 4, 0.5, 8, 0.5));

    final BooleanSetting outer = setting(new BooleanSetting("outer", "cobalmoon.chunk.outer", true));
    final ColorSetting outerColor = setting(new ColorSetting("outer_color", "cobalmoon.chunk.outer_color", VANILLA_OUTER));
    final NumberSetting outerWidth = setting(new NumberSetting("outer_width", "cobalmoon.chunk.outer_width", 4, 0.5, 8, 0.5));

    final BooleanSetting section = setting(new BooleanSetting("section", "cobalmoon.chunk.section", true));
    final ColorSetting sectionColor = setting(new ColorSetting("section_color", "cobalmoon.chunk.section_color", VANILLA_SECTION));
    final NumberSetting sectionWidth = setting(new NumberSetting("section_width", "cobalmoon.chunk.section_width", 4, 0.5, 8, 0.5));
    final BooleanSetting sectionOnTop = setting(new BooleanSetting("section_on_top", "cobalmoon.chunk.section_on_top", true));

    private KeyMapping key;

    /** Which of Minecraft's lines a call draws. */
    public enum Part { OUTER, GRID, INNER, SECTION_RINGS, SECTION_BOX }

    public ChunkBorders() {
        super("chunk_borders", "cobalmoon.module.chunk_borders", "cobalmoon.module.chunk_borders.desc", Category.VISUAL);
        instance = this;
        for (var s : List.of(grid, inner, outer, section)) s.onChange(v -> refresh());
        refresh();
        on(Events.ClientTick.class, e -> {
            if (key == null) return;
            while (key.consumeClick()) {
                // F3 held: Minecraft's own F3 shortcut handles that key; toggling here too would undo it.
                if (isEnabled() && !Platform.isF3Down()) toggleVanilla();
            }
        });
    }

    private void refresh() {
        gridColor.setHidden(!grid.get());
        gridMajorColor.setHidden(!grid.get());
        gridWidth.setHidden(!grid.get());
        innerColor.setHidden(!inner.get());
        innerWidth.setHidden(!inner.get());
        outerColor.setHidden(!outer.get());
        outerWidth.setHidden(!outer.get());
        sectionColor.setHidden(!section.get());
        sectionWidth.setHidden(!section.get());
        sectionOnTop.setHidden(!section.get());
    }

    public static ChunkBorders module() { return instance; }

    public void bindKey(KeyMapping k) { key = k; }

    public KeyMapping key() { return key; }

    /** The panel's sections: grid, inner corners, outer corners, section. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(grid, gridColor, gridMajorColor, gridWidth),
                List.of(inner, innerColor, innerWidth),
                List.of(outer, outerColor, outerWidth),
                List.of(section, sectionColor, sectionWidth, sectionOnTop));
    }

    /** Turns Minecraft's chunk borders on or off (the same switch as F3+G). */
    public static void toggleVanilla() {
        Minecraft mc = Minecraft.getInstance();
        mc.debugEntries.toggleStatus(DebugScreenEntries.CHUNK_BORDERS);
    }

    /** Whether Minecraft's chunk borders are showing now. */
    public static boolean vanillaShown() {
        return Minecraft.getInstance().debugEntries.isCurrentlyEnabled(DebugScreenEntries.CHUNK_BORDERS);
    }

    // ---- the lines (called while Minecraft draws them) ----------------------------------------------------

    /** Lines Minecraft asked to draw so far (for tests: shows the borders are really being drawn). */
    public static volatile long linesSeen;

    /** A line style: {@code null} to skip the line. */
    public record Style(int color, float width) {}

    /** How one of Minecraft's lines is drawn: its own style with the module off, or the chosen one. Tested. */
    public static Style style(Part part, int color, float width) {
        linesSeen++;
        ChunkBorders m = instance;
        if (m == null || !m.isEnabled()) return new Style(color, width);
        return m.styleFor(part, color, width);
    }

    Style styleFor(Part part, int color, float width) {
        return switch (part) {
            case OUTER -> outer.get() ? new Style(outerColor.get(), outerWidth.get().floatValue()) : null;
            case INNER -> inner.get() ? new Style(innerColor.get(), innerWidth.get().floatValue()) : null;
            case GRID -> grid.get()
                    ? new Style(color == VANILLA_GRID ? gridColor.get() : gridMajorColor.get(), gridWidth.get().floatValue())
                    : null;
            case SECTION_RINGS, SECTION_BOX -> section.get()
                    ? new Style(sectionColor.get(), part == Part.SECTION_BOX ? width * sectionWidth.get().floatValue() / 4f
                    : sectionWidth.get().floatValue())
                    : null;
        };
    }

    /** Whether the section box is drawn over blocks (Minecraft does so; it can be turned off). */
    public static boolean sectionOnTop() {
        ChunkBorders m = instance;
        return m == null || !m.isEnabled() || m.sectionOnTop.get();
    }
}
