/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.music;

import dev.cobalmoon.core.music.FloatingLyrics.Mode;
import dev.cobalmoon.core.music.FloatingLyrics.Slot;
import dev.cobalmoon.core.music.FloatingLyrics.Stack;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LyricsStackTest {
    private static final List<String> LINES = List.of("one", "two", "", "three", "four", "five", "six");

    private static Stack stack(Mode mode, int max) {
        return new Stack(true, mode, List.of(Slot.UP, Slot.LEFT), max, true, 1.6f, true);
    }

    @Test
    void linesPileUpTakingPlacesInTurn() {
        FloatingLyrics fl = new FloatingLyrics(Path.of("unused"));
        Stack s = stack(Mode.ALTERNATE, 6);
        fl.updateStack(0, LINES, s, 1000);
        fl.updateStack(0, LINES, s, 1016); // same line, many frames: nothing new
        fl.updateStack(1, LINES, s, 2000);
        fl.updateStack(2, LINES, s, 3000); // an empty (instrumental) line takes no place
        fl.updateStack(3, LINES, s, 4000);
        assertEquals(List.of("one@LEFT", "two@RIGHT", "three@LEFT"), fl.stacked());
    }

    @Test
    void theOldestLeaveSmoothlyPastTheLimit() {
        FloatingLyrics fl = new FloatingLyrics(Path.of("unused"));
        Stack s = stack(Mode.CYCLE, 2);
        fl.updateStack(0, LINES, s, 1000);
        fl.updateStack(1, LINES, s, 2000);
        fl.updateStack(3, LINES, s, 3000);
        assertEquals(List.of("one@LEFT~", "two@RIGHT", "three@UP_LEFT"), fl.stacked(), "fading out, not cut");
        fl.updateStack(3, LINES, s, 4000);
        assertEquals(List.of("two@RIGHT", "three@UP_LEFT"), fl.stacked(), "gone once faded");
    }

    @Test
    void seekBackLetsLinesGoAndCustomOrderIsFollowed() {
        FloatingLyrics fl = new FloatingLyrics(Path.of("unused"));
        Stack s = stack(Mode.CUSTOM, 6);
        fl.updateStack(4, LINES, s, 1000);
        fl.updateStack(5, LINES, s, 2000);
        fl.updateStack(1, LINES, s, 3000); // seek back
        assertEquals(List.of("four@UP~", "five@LEFT~", "two@UP"), fl.stacked(), "the sequence goes on through the song");
    }

    @Test
    void sequencesAndOrders() {
        assertEquals(List.of(Slot.CENTER), FloatingLyrics.sequence(Mode.FIXED, List.of()));
        assertEquals(List.of(Slot.LEFT, Slot.RIGHT), FloatingLyrics.sequence(Mode.ALTERNATE, List.of()));
        assertEquals(4, FloatingLyrics.sequence(Mode.CYCLE, List.of()).size());
        assertEquals(List.of(Slot.CENTER), FloatingLyrics.sequence(Mode.CUSTOM, List.of()), "an empty order still shows the lines");
        assertEquals(List.of(Slot.LEFT, Slot.UP), FloatingLyrics.parseOrder(" left, nowhere ,UP"));
        assertEquals("LEFT,UP", FloatingLyrics.formatOrder(List.of(Slot.LEFT, Slot.UP)));
    }
}
