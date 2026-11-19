package dev.cobalmoon.core.modules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PerformanceTest {
    @Test
    void profilesSetTheirValues() {
        Performance p = new Performance();
        assertEquals(Performance.Profile.BALANCED, p.profile());
        assertTrue(p.matches(Performance.BALANCED));
        p.chooseProfile(Performance.Profile.MAX_FPS);
        assertTrue(p.matches(Performance.MAX_FPS));
        assertEquals(true, p.setting("no_weather").get());
    }

    @Test
    void editingAValueMakesItCustom() {
        Performance p = new Performance();
        p.setting("entity_distance").fromJson(96);
        assertEquals(Performance.Profile.CUSTOM, p.profile());
        assertEquals(96.0, p.setting("entity_distance").get());
    }

    @Test
    void undoBringsBackTheValuesBeforeAProfileChange() {
        Performance p = new Performance();
        p.setting("max_particles").fromJson(7000); // custom now
        p.chooseProfile(Performance.Profile.MAX_FPS);
        assertEquals(1000.0, p.setting("max_particles").get());
        assertTrue(p.canUndo());
        p.undo();
        assertEquals(7000.0, p.setting("max_particles").get());
        assertEquals(Performance.Profile.CUSTOM, p.profile());
        assertFalse(p.canUndo());
    }

    @Test
    void defaultMeansTheGameOwnBehaviour() {
        Performance p = new Performance();
        p.defaultValue("block_entity_distance");
        assertEquals(0.0, p.setting("block_entity_distance").get(), "0 = no limit, as vanilla");
        p.setting("hide_armor_stands").fromJson(true);
        p.defaultValue("hide_armor_stands");
        assertEquals(false, p.setting("hide_armor_stands").get());
        assertTrue(p.canUndo(), "a default can be undone too");
    }

    @Test
    void offByDefault() {
        assertFalse(new Performance().enabledByDefault());
    }
}
