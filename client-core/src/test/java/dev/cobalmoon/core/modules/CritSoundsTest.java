package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CritSoundsTest {
    private static final long MS = 1_000_000L;

    @Test
    void onlyTheEntityYouJustAttackedOncePerHit() {
        CritSounds c = new CritSounds();
        c.attacked(42, 0, true);
        assertFalse(c.onCrit(7, 10 * MS), "a crit on someone else (another player's hit) is not yours");
        assertTrue(c.onCrit(42, 20 * MS), "your target, right after your attack");
        assertFalse(c.onCrit(42, 30 * MS), "the same hit never plays twice");
    }

    @Test
    void tooLateIsNotYours() {
        CritSounds c = new CritSounds();
        c.attacked(42, 0, true);
        assertFalse(c.onCrit(42, 1500 * MS), "more than a second after the attack");
    }

    @Test
    void minimumGapBetweenSounds() {
        CritSounds c = new CritSounds();
        c.setting("cooldown").fromJson(100);
        c.attacked(1, 0, true);
        assertTrue(c.onCrit(1, 10 * MS));
        c.attacked(1, 40 * MS, true);
        assertFalse(c.onCrit(1, 50 * MS), "a second crit 40 ms later is a duplicate");
        c.attacked(1, 200 * MS, true);
        assertTrue(c.onCrit(1, 210 * MS));
    }

    @Test
    void randomPitchStaysWithinLimits() {
        CritSounds c = new CritSounds();
        assertEquals(1f, c.pitchNow());
        c.setting("random_pitch").fromJson(true);
        c.setting("pitch_min").fromJson(1.5);
        c.setting("pitch_max").fromJson(0.8); // swapped limits still work
        for (int i = 0; i < 200; i++) {
            float p = c.pitchNow();
            assertTrue(p >= 0.8f && p <= 1.5f, "pitch " + p);
        }
        assertTrue(c.setting("pitch").isHidden());
    }

    @Test
    void unknownBuiltinFallsBackToTheCritSound() {
        assertEquals(CritSounds.Builtin.CRIT, CritSounds.builtin("builtin:nope"));
        assertEquals(CritSounds.Builtin.BELL, CritSounds.builtin("builtin:bell"));
    }
}
