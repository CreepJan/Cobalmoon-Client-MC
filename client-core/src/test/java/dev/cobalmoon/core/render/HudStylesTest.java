/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.render;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.hud.HudStyle;
import dev.cobalmoon.api.theme.DefaultTokens;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HudStylesTest {
    private static final HudStyle GLOBAL = new HudStyle(HudStyle.Base.COBALT_GLASS, 4, 0xB80B1430, 0x735B86FF, 1, 0.45f, 3,
            0xFFE9EDF2, 0xFF8FAEFF, HudStyle.Font.INTER_BOLD, 1, true, 5, 3, 16, true);

    @Test
    void plainElementsTakeTheSharedLookAsIs() {
        assertSame(GLOBAL, HudStyles.adapt(GLOBAL, new HudLayout(Anchor.TOP_LEFT, 0, 0)));
    }

    @Test
    void elementsMadeWithoutAPanelStayWithout() {
        HudLayout d = new HudLayout(Anchor.TOP_LEFT, 0, 0);
        d.background = false;
        assertEquals(HudStyle.Base.MINIMAL, HudStyles.adapt(GLOBAL, d).base());
        assertFalse(HudStyles.adapt(GLOBAL, d).panel());
    }

    @Test
    void ownTintsAreKept() {
        HudLayout warning = new HudLayout(Anchor.TOP_CENTER, 0, 24);
        warning.accentColor = DefaultTokens.WARNING;
        assertEquals(DefaultTokens.WARNING, HudStyles.adapt(GLOBAL, warning).accent(), "a warning keeps its yellow");
        HudLayout inventory = new HudLayout(Anchor.TOP_LEFT, 0, 0);
        inventory.backgroundColor = 0x26000000 | (DefaultTokens.NIGHT & 0xFFFFFF);
        assertEquals(0x26, HudStyles.adapt(GLOBAL, inventory).background() >>> 24, "the see-through inventory stays see-through");
        assertEquals(GLOBAL.background() & 0xFFFFFF, HudStyles.adapt(GLOBAL, inventory).background() & 0xFFFFFF, "in the shared colour");
        HudLayout notice = new HudLayout(Anchor.TOP_CENTER, 0, 24);
        notice.backgroundColor = 0xE6000000 | (DefaultTokens.NIGHT_RAISED & 0xFFFFFF);
        assertEquals(GLOBAL.background(), HudStyles.adapt(GLOBAL, notice).background(), "darker defaults follow the shared panel");
    }

    @Test
    void ownAppearanceComesFromTheLayout() {
        HudLayout l = new HudLayout(Anchor.TOP_LEFT, 0, 0);
        l.setStyle(GLOBAL);
        assertEquals(GLOBAL, l.ownStyle());
        l.background = false;
        assertEquals(HudStyle.Base.MINIMAL, l.ownStyle().base());
        assertEquals(0f, new HudStyle(HudStyle.Base.VANILLA, 8, 0, 0, 0, 0, 0, 0, 0, HudStyle.Font.MINECRAFT, 1, true, 4, 2, 16, false)
                .cornerRadius(), "vanilla is square");
    }

    @Test
    void appearanceRoundTripsThroughTheProfile() {
        HudLayout l = new HudLayout(Anchor.TOP_LEFT, 3, 4);
        l.customStyle = true;
        l.styleBase = HudStyle.Base.SOFT_ROUNDED;
        l.radius = 7.5f;
        l.borderColor = 0x80FF0000;
        l.borderWidth = 2;
        l.font = HudStyle.Font.INTER;
        l.textScale = 1.25f;
        l.padding = 8;
        l.lineSpacing = 1;
        l.iconSize = 20;
        l.animate = false;
        HudLayout back = new HudLayout(Anchor.CENTER, 0, 0);
        back.fromJson(l.toJson());
        assertEquals(l.ownStyle(), back.ownStyle());
        assertTrue(back.customStyle);
        HudLayout junk = new HudLayout(Anchor.CENTER, 0, 0);
        junk.fromJson(java.util.Map.of("radius", 999, "padding", -5, "font", "COMIC", "textScale", 0.1));
        assertEquals(12f, junk.radius, 1e-6f, "out-of-range values are clamped");
        assertEquals(0, junk.padding);
        assertEquals(HudStyle.Font.INTER_BOLD, junk.font, "unknown font ignored");
        assertEquals(0.75f, junk.textScale, 1e-6f);
    }

    @Test
    void glassIsLiftedTowardsTheAccent() {
        int lifted = Panels.lift(0xB80B1430, 0xFF8FAEFF, 0.10f);
        assertEquals(0xB8, lifted >>> 24, "alpha kept");
        assertTrue((lifted & 0xFF) > 0x30 && (lifted & 0xFF) < 0xAE);
    }
}
