/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.configs;

import dev.cobalmoon.core.modules.PvpItems;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The starting templates of the PvP mode profiles. Each one is only a difference from the Default profile: a few
 * information HUD modules switched on (armour, effects, ping, clicks, item counts...) and, where it helps, the PvP
 * Items list for that kind of fight. Nothing here hides information, changes how the game plays or what is sent to a
 * server: no fullbright, no fog or fire removal, no sprint, macros or free look. Everything is a normal, editable
 * value; the player changes any of it afterwards and can always reset a mode back to this.
 *
 * <p>Every module and setting named here must exist (checked by the tests).
 */
public final class ProfileTemplates {
    /** One mode: its id ("mode-" + id is the profile id), its translated name, and what it changes over Default. */
    public record Template(String id, Map<String, Map<String, Object>> diff) {
        public String nameKey() { return "cobalmoon.profile.mode." + id; }

        public String profileId() { return Configs.MODE_PREFIX + id; }

        /** The modules this template switches on (for "turns on: ..." in the menu). */
        public List<String> modules() { return new ArrayList<>(diff.keySet()); }
    }

    public static final List<Template> ALL;

    static {
        List<Template> t = new ArrayList<>();
        t.add(mode("classic", PvpItems.Kit.SWORD, "cps", "keystrokes", "reach", "combo", "armor", "ping"));
        t.add(mode("nodebuff", PvpItems.Kit.POTION, "potions", "armor", "timers", "cps", "ping"));
        t.add(mode("builduhc", PvpItems.Kit.UHC, "armor", "potions", "timers", "ping"));
        t.add(mode("uhc", PvpItems.Kit.UHC, "armor", "potions", "timers", "coordinates", "ping"));
        t.add(mode("boxpvp", PvpItems.Kit.SWORD, "armor", "potions", "ping"));
        t.add(mode("kitpvp", null, "armor", "potions", "cps", "combo", "ping"));
        t.add(mode("bedwars", PvpItems.Kit.BRIDGE, "armor", "potions", "timers", "ping"));
        t.add(mode("skywars", PvpItems.Kit.SWORD, "armor", "potions", "ping"));
        t.add(mode("bridge", null, "cps", "keystrokes", "ping"));
        t.add(mode("bedfight", PvpItems.Kit.BRIDGE, "armor", "cps", "ping"));
        t.add(mode("sumo", null, "cps", "keystrokes", "ping"));
        t.add(mode("combo", null, "combo", "cps", "reach", "ping"));
        t.add(mode("bow", PvpItems.Kit.BOW, "armor", "ping"));
        t.add(mode("survival_games", PvpItems.Kit.SWORD, "armor", "potions", "ping"));
        t.add(mode("lifesteal", PvpItems.Kit.SWORD, "armor", "potions", "coordinates", "ping"));
        t.add(mode("factions", PvpItems.Kit.POTION, "armor", "potions", "timers", "coordinates", "ping"));
        t.add(mode("axe_shield", null, "cooldown", "armor", "ping"));
        t.add(mode("crystal", PvpItems.Kit.CRYSTAL, "armor", "potions", "ping"));
        t.add(mode("anchor", PvpItems.Kit.CRYSTAL, "armor", "potions", "ping"));
        t.add(mode("mace", PvpItems.Kit.MACE, "cooldown", "armor", "potions", "ping"));
        ALL = Collections.unmodifiableList(t);
    }

    private ProfileTemplates() {}

    public static Template find(String id) {
        for (Template t : ALL) if (t.id().equals(id)) return t;
        return null;
    }

    /** The template of a profile id ("mode-bedwars"), or null for Default and the player's own profiles. */
    public static Template ofProfile(String profileId) {
        if (profileId == null || !profileId.startsWith(Configs.MODE_PREFIX)) return null;
        return find(profileId.substring(Configs.MODE_PREFIX.length()));
    }

    private static Template mode(String id, PvpItems.Kit kit, String... on) {
        Map<String, Map<String, Object>> diff = new LinkedHashMap<>();
        for (String m : on) diff.put(m, new LinkedHashMap<>(Map.of("enabled", true)));
        if (kit != null) {
            Map<String, Object> items = new LinkedHashMap<>();
            items.put("enabled", true);
            Map<String, Object> settings = new LinkedHashMap<>();
            settings.put("kit", kit.name());
            settings.put("items", kit.items()); // both: the list is what is counted, the kind only names it
            items.put("settings", settings);
            diff.put("pvp_items", items);
        }
        return new Template(id, Collections.unmodifiableMap(diff));
    }

    /**
     * Default's modules with a template's differences on top (a new map; Default is not changed). A module the
     * template names that Default lacks gets just the template's values; the rest keep their defaults when applied.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> over(Map<String, Object> base, Template t) {
        Map<String, Object> out = Configs.copy(base);
        for (var e : t.diff().entrySet()) {
            Map<String, Object> mod = out.get(e.getKey()) instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
            out.put(e.getKey(), mod);
            for (var d : e.getValue().entrySet()) {
                if (d.getKey().equals("settings") && d.getValue() instanceof Map<?, ?> s) {
                    Map<String, Object> settings = mod.get("settings") instanceof Map<?, ?> old ? (Map<String, Object>) old : new LinkedHashMap<>();
                    mod.put("settings", settings);
                    for (var se : s.entrySet()) settings.put(String.valueOf(se.getKey()), se.getValue());
                } else {
                    mod.put(d.getKey(), d.getValue());
                }
            }
        }
        return out;
    }
}
