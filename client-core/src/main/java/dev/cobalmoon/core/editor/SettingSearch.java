/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.editor;

import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.Setting;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The menu's global search over single settings: "color" or "fuente" finds every matching option in every module,
 * best matches first (the setting's own name starting with what you typed, then a word of it, then anywhere, then
 * the module's name). Case and accents do not matter, and every word typed must match.
 */
public final class SettingSearch {
    /** A setting that can be found; {@code module} is null for the client's own preferences. */
    public record Entry(Module module, Setting<?> setting, String label, String moduleName, String haystack) {
        public Entry(Module module, Setting<?> setting, String label, String moduleName) {
            this(module, setting, label, moduleName, fold(label + " " + moduleName + " " + setting.key().replace('_', ' ')
                    + (setting instanceof ColorSetting ? " color colour" : "")));
        }
    }

    private record Scored(Entry e, int score) {}

    private SettingSearch() {}

    /** Lower case without accents ("Fuénte" → "fuente"). Tested. */
    public static String fold(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT);
    }

    /** The best matches for {@code query}, at most {@code limit}. Tested. */
    public static List<Entry> find(List<Entry> all, String query, int limit) {
        String q = fold(query).trim();
        if (q.isEmpty()) return List.of();
        String[] words = q.split("\\s+");
        List<Scored> hits = new ArrayList<>();
        for (Entry e : all) {
            boolean ok = true;
            for (String w : words) {
                if (!e.haystack().contains(w)) {
                    ok = false;
                    break;
                }
            }
            if (ok) hits.add(new Scored(e, score(fold(e.label()), q)));
        }
        hits.sort(Comparator.comparingInt(Scored::score).thenComparing(s -> s.e().label().length()).thenComparing(s -> s.e().label()));
        List<Entry> out = new ArrayList<>();
        for (Scored s : hits) {
            if (out.size() >= limit) break;
            out.add(s.e());
        }
        return out;
    }

    static int score(String label, String q) {
        if (label.startsWith(q)) return 0;
        for (String part : label.split("[\\s\\-_/()·]+")) if (part.startsWith(q)) return 1;
        if (label.contains(q)) return 2;
        return 3;
    }
}
