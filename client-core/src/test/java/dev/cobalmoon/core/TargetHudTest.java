package dev.cobalmoon.core;

import dev.cobalmoon.core.combat.HealthWatch;
import dev.cobalmoon.core.modules.TargetHud;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TargetHudTest {
    @Test
    void healthCountsAsHiddenOnlyWithEvidence() {
        assertFalse(HealthWatch.hidden(2, 2), "two hits are not enough to judge");
        assertTrue(HealthWatch.hidden(3, 2), "most hits without a health change: hidden");
        assertFalse(HealthWatch.hidden(10, 4), "a few late updates do not count as hidden");
    }

    @Test
    void offByDefaultWithEveryFieldOn() {
        TargetHud t = new TargetHud();
        assertFalse(t.enabledByDefault());
        for (String k : new String[]{"show_head", "show_name", "show_health", "show_armor", "show_distance", "show_ping", "animate"}) {
            assertEquals(true, t.setting(k).get(), k);
        }
    }

    @Test
    void cardHeightFollowsTheRowsShown() {
        TargetHud t = new TargetHud();
        int full = t.hudElements().get(0).height(null, true);
        t.setting("show_health").fromJson(false);
        t.setting("show_armor").fromJson(false);
        t.setting("show_distance").fromJson(false);
        t.setting("show_ping").fromJson(false);
        t.setting("show_head").fromJson(false);
        assertTrue(t.hudElements().get(0).height(null, true) < full, "fewer rows, smaller card");
    }
}
