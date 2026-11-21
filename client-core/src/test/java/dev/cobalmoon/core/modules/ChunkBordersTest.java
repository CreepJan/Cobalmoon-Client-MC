/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChunkBordersTest {
    @Test
    void offMeansMinecraftsOwnLines() {
        ChunkBorders m = new ChunkBorders();
        var s = ChunkBorders.style(ChunkBorders.Part.GRID, 0xFF123456, 1f);
        assertEquals(new ChunkBorders.Style(0xFF123456, 1f), s);
        assertFalse(m.isEnabled());
    }

    @Test
    void defaultsLookLikeMinecraft() {
        ChunkBorders m = new ChunkBorders();
        assertEquals(new ChunkBorders.Style(ChunkBorders.VANILLA_GRID, 1f),
                m.styleFor(ChunkBorders.Part.GRID, ChunkBorders.VANILLA_GRID, 1f));
        assertEquals(new ChunkBorders.Style(ChunkBorders.VANILLA_GRID_MAJOR, 1f),
                m.styleFor(ChunkBorders.Part.GRID, ChunkBorders.VANILLA_GRID_MAJOR, 1f));
        assertEquals(new ChunkBorders.Style(ChunkBorders.VANILLA_OUTER, 4f), m.styleFor(ChunkBorders.Part.OUTER, 0, 4f));
        assertEquals(new ChunkBorders.Style(ChunkBorders.VANILLA_INNER, 4f), m.styleFor(ChunkBorders.Part.INNER, 0, 4f));
        assertEquals(new ChunkBorders.Style(ChunkBorders.VANILLA_SECTION, 1f), m.styleFor(ChunkBorders.Part.SECTION_BOX, 0, 1f));
    }

    @Test
    void hiddenPartsAreSkippedAndColoursApply() {
        ChunkBorders m = new ChunkBorders();
        m.grid.set(false);
        assertNull(m.styleFor(ChunkBorders.Part.GRID, ChunkBorders.VANILLA_GRID, 1f));
        assertTrue(m.gridColor.isHidden());
        m.outerColor.set(0xFF00FF00);
        m.outerWidth.set(2.0);
        assertEquals(new ChunkBorders.Style(0xFF00FF00, 2f), m.styleFor(ChunkBorders.Part.OUTER, 0, 4f));
        m.section.set(false);
        assertNull(m.styleFor(ChunkBorders.Part.SECTION_RINGS, 0, 4f));
    }
}
