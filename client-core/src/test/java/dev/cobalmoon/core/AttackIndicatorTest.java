package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.AttackIndicator;
import dev.cobalmoon.core.modules.AttackIndicator.Priority;
import dev.cobalmoon.core.modules.AttackIndicator.Reading;
import dev.cobalmoon.core.modules.AttackIndicator.Source;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AttackIndicatorTest {
    private static final Reading ATTACK = new Reading(0.4f, true, Source.ATTACK);
    private static final Reading ATTACK_READY = new Reading(1f, false, Source.ATTACK);
    private static final Reading BOW = new Reading(0.7f, true, Source.BOW);
    private static final Reading ITEM = new Reading(0.2f, true, Source.ITEM);

    @Test
    void highPutsTheAttackFirst() {
        assertEquals(Source.ATTACK, AttackIndicator.choose(Priority.HIGH, List.of(BOW), ATTACK, ITEM).source());
        assertEquals(Source.BOW, AttackIndicator.choose(Priority.HIGH, List.of(BOW), ATTACK_READY, ITEM).source());
    }

    @Test
    void mediumPutsActionsBeforeTheAttack() {
        assertEquals(Source.BOW, AttackIndicator.choose(Priority.MEDIUM, List.of(BOW), ATTACK, ITEM).source());
        assertEquals(Source.ATTACK, AttackIndicator.choose(Priority.MEDIUM, List.of(), ATTACK, ITEM).source());
    }

    @Test
    void lowPutsItemsBeforeTheAttack() {
        assertEquals(Source.ITEM, AttackIndicator.choose(Priority.LOW, List.of(), ATTACK, ITEM).source());
        assertEquals(Source.ATTACK, AttackIndicator.choose(Priority.LOW, List.of(), ATTACK, null).source());
    }

    @Test
    void nothingChargingReadsReady() {
        Reading r = AttackIndicator.choose(Priority.MEDIUM, List.of(), ATTACK_READY, null);
        assertFalse(r.charging());
        assertEquals(1f, r.progress());
    }

    @Test
    void chargeColourCanBeTurnedOff() {
        AttackIndicator a = new AttackIndicator();
        a.setting("color").fromJson("#FF112233");
        a.setting("charge_color").fromJson("#FF445566");
        a.setting("ready_color").fromJson("#FF778899");
        assertEquals(0xFF445566, a.fillColor(ATTACK));
        a.setting("use_charge_color").fromJson(false);
        assertEquals(0xFF112233, a.fillColor(ATTACK), "without the charge colour it charges in the custom colour");
        assertTrue(a.setting("charge_color").isHidden());
        assertEquals(0xFF778899, a.fillColor(ATTACK_READY));
    }

    @Test
    void widthOnlyShowsForTheBar() {
        AttackIndicator a = new AttackIndicator();
        assertTrue(a.setting("width").isHidden());
        a.setting("style").fromJson("BAR");
        assertFalse(a.setting("width").isHidden());
        assertEquals(AttackIndicator.Style.BAR, a.style());
    }

    @Test
    void eachStyleMovesToItsSpotUnlessMoved() {
        AttackIndicator a = new AttackIndicator();
        var l = a.hudElements().get(0).layout();
        assertEquals(14, l.offsetY);
        a.setting("style").fromJson("RING");
        assertEquals(0, l.offsetX, "the ring sits around the crosshair");
        assertEquals(0, l.offsetY);
        a.setting("style").fromJson("MINIMAL");
        assertEquals(11, l.offsetX, "the mark sits beside it");
        l.offsetX = 30;
        a.setting("style").fromJson("BAR");
        assertEquals(30, l.offsetX, "a position the player chose is kept");
    }
}
