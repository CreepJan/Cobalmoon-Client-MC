package dev.cobalmoon.core.editor;

import dev.cobalmoon.core.modules.BlockOverlay;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlockOverlayTest {
    @Test
    void hexCodes() {
        assertEquals(0xFF5B86FF, ClientMenu.parseHexColor("#5B86FF"));
        assertEquals(0xFF5B86FF, ClientMenu.parseHexColor("5b86ff"));
        assertEquals(0xFFFFAA00, ClientMenu.parseHexColor("#FA0"));
        assertNull(ClientMenu.parseHexColor("#12345"));
        assertNull(ClientMenu.parseHexColor("#GG0000"));
        assertNull(ClientMenu.parseHexColor(""));
    }

    @Test
    void fillSwitchAndStyleStayInStep() {
        BlockOverlay o = new BlockOverlay();
        assertEquals(BlockOverlay.Style.OUTLINE, o.style());
        o.setting("fill").fromJson(true);
        assertEquals(BlockOverlay.Style.BOTH, o.style(), "turning fill on adds it to the outline");
        assertTrue(o.drawsFill() && o.drawsOutline());
        o.setting("style").fromJson("FILL");
        assertTrue(o.drawsFill());
        assertFalse(o.drawsOutline());
        assertEquals(true, o.setting("fill").get());
        o.setting("fill").fromJson(false);
        assertEquals(BlockOverlay.Style.OUTLINE, o.style());
    }

    @Test
    void opacityGoesIntoTheAlpha() {
        BlockOverlay o = new BlockOverlay();
        o.setting("color").fromJson("#FF5B86FF");
        o.setting("outline_opacity").fromJson(0.5);
        assertEquals(0x805B86FF, o.outlineArgb());
        o.setting("fill_opacity").fromJson(0.25);
        assertEquals(0x405B86FF, o.fillArgb());
        assertTrue(o.translucentOutline());
    }
}
