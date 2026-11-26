/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.ui;

import dev.cobalmoon.core.ui.LoadingScreenStyle.Info;
import dev.cobalmoon.core.ui.LoadingScreenStyle.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LoadingScreenStyleTest {
    @Test
    void aPercentageOnlyWhenTheGameGivesOne() {
        assertTrue(LoadingScreenStyle.determinate(new Info(Kind.OTHER, "LOAD_INITIAL_CHUNKS", 0.4f, false, false)));
        assertFalse(LoadingScreenStyle.determinate(new Info(Kind.OTHER, null, 0f, false, true)), "a server: no number");
        assertFalse(LoadingScreenStyle.determinate(new Info(Kind.OTHER, "LOAD_PLAYER_CHUNKS", 1f, false, true)),
                "the server is done, the client still prepares: no number");
        assertTrue(LoadingScreenStyle.determinate(new Info(Kind.OTHER, null, 0f, true, true)), "ready is 100 %");
    }

    @Test
    void theTextFollowsTheRealPhase() {
        assertEquals("cobalmoon.loading.phase.start_server", LoadingScreenStyle.phaseKey(new Info(Kind.OTHER, "START_SERVER", 0f, false, false)));
        assertEquals("cobalmoon.loading.phase.receiving", LoadingScreenStyle.phaseKey(new Info(Kind.OTHER, null, 0f, false, false)));
        assertEquals("cobalmoon.loading.phase.chunks", LoadingScreenStyle.phaseKey(new Info(Kind.OTHER, "LOAD_PLAYER_CHUNKS", 1f, false, true)));
        assertEquals("cobalmoon.loading.phase.ready", LoadingScreenStyle.phaseKey(new Info(Kind.OTHER, null, 0f, true, true)));
        assertEquals("cobalmoon.loading.title.nether", LoadingScreenStyle.titleKey(new Info(Kind.NETHER_PORTAL, null, 0, false, true), true));
        assertEquals("cobalmoon.loading.title.world", LoadingScreenStyle.titleKey(new Info(Kind.OTHER, null, 0, false, false), false));
    }
}
