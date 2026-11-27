/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core;

import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.config.ConfigStore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Global client preferences, saved in {@code config/cobalmoon/client.json}. */
public final class ClientSettings {
    private static final String ENTRY = "client";

    public final BooleanSetting reduceMotion = new BooleanSetting("reduce_motion", "cobalmoon.setting.client.reduce_motion", false);
    public final BooleanSetting snapping = new BooleanSetting("snapping", "cobalmoon.setting.client.snapping", true);
    public final BooleanSetting editorHints = new BooleanSetting("editor_hints", "cobalmoon.setting.client.editor_hints", true);
    public final BooleanSetting menuSounds = new BooleanSetting("menu_sounds", "cobalmoon.setting.client.menu_sounds", true);
    /** The menu search also finds single settings inside modules. */
    public final BooleanSetting searchSettings = new BooleanSetting("search_settings", "cobalmoon.setting.client.search_settings", true);
    /** Module codes include where the module sits on the HUD (its anchor, offset and size). */
    public final BooleanSetting sharePosition = new BooleanSetting("share_position", "cobalmoon.setting.client.share_position", false);
    /** Module codes include whether the module is on. */
    public final BooleanSetting shareEnabled = new BooleanSetting("share_enabled", "cobalmoon.setting.client.share_enabled", false);

    private final ConfigStore store;

    public ClientSettings(ConfigStore store) {
        this.store = store;
        Map<String, Object> saved = store.read(ENTRY);
        for (Setting<?> s : saved()) {
            if (saved.containsKey(s.key())) s.fromJson(saved.get(s.key()));
            s.onChange(v -> store.markDirty(ENTRY, this::snapshot));
        }
    }

    public List<Setting<?>> all() {
        return List.of(reduceMotion, snapping, editorHints, menuSounds, searchSettings);
    }

    /** Everything saved, including the preferences that live in other panels. */
    private List<Setting<?>> saved() {
        return List.of(reduceMotion, snapping, editorHints, menuSounds, searchSettings, sharePosition, shareEnabled);
    }

    /** These preferences as a profile holds them. */
    public Map<String, Object> profileState() {
        return snapshot();
    }

    /** Applies a profile's preferences; one it does not have goes back to its default. */
    public void applyProfileState(Map<?, ?> state) {
        for (Setting<?> s : saved()) {
            if (state.containsKey(s.key())) s.fromJson(state.get(s.key()));
            else s.reset();
        }
    }

    /** Every preference at its default value. */
    public Map<String, Object> profileDefaults() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Setting<?> s : saved()) m.put(s.key(), s.defaultValue());
        return m;
    }

    private Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Setting<?> s : saved()) m.put(s.key(), s.toJson());
        return m;
    }
}
