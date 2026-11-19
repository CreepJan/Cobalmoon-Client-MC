package dev.cobalmoon.core.modules;

import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.PlayerScoreEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScoreboardTest {
    @Test
    void legacyCodesBecomeColourRuns() {
        List<ScoreboardModule.Run> runs = ScoreboardModule.runs(Component.literal("§aKills: §c12"));
        assertEquals(2, runs.size());
        assertEquals("Kills: ", runs.get(0).text());
        assertEquals(0x55FF55, runs.get(0).rgb());
        assertEquals("12", runs.get(1).text());
        assertEquals(0xFF5555, runs.get(1).rgb());
    }

    @Test
    void plainTextKeepsTheDefaultColour() {
        List<ScoreboardModule.Run> runs = ScoreboardModule.runs(Component.literal("Map: Lighthouse"));
        assertEquals(1, runs.size());
        assertEquals(-1, runs.get(0).rgb());
        assertEquals("Map: Lighthouse", runs.get(0).text());
    }

    @Test
    void vanillaOrderHighestFirstThenName() {
        List<PlayerScoreEntry> e = new ArrayList<>(List.of(
                new PlayerScoreEntry("bravo", 5, null, null),
                new PlayerScoreEntry("Alpha", 5, null, null),
                new PlayerScoreEntry("zulu", 12, null, null)));
        e.sort(ScoreboardModule.ORDER);
        assertEquals(List.of("zulu", "Alpha", "bravo"), e.stream().map(PlayerScoreEntry::owner).toList());
    }

    @Test
    void customColourPickersOnlyWhenSwitchedOn() {
        ScoreboardModule m = new ScoreboardModule();
        assertTrue(m.setting("accent").isHidden());
        assertTrue(m.setting("text_color").isHidden());
        m.setting("custom_accent").fromJson(true);
        m.setting("custom_text").fromJson(true);
        assertFalse(m.setting("accent").isHidden());
        assertFalse(m.setting("text_color").isHidden());
        m.setting("background").fromJson(false);
        assertTrue(m.setting("background_opacity").isHidden());
    }
}
