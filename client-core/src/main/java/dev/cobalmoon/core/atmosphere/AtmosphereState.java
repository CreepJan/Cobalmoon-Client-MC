/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.atmosphere;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything the Atmosphere section stores: one {@link SkyConfig} per dimension, the quality level, the 3D
 * depth and animation switches, and the player's saved presets. Saved as one JSON string inside the sky
 * module, so it follows server profiles and share codes like any other setting.
 */
public final class AtmosphereState {
    public enum Dim {
        OVERWORLD, NETHER, END;

        public String key() { return "cobalmoon.sky.dim." + name().toLowerCase(Locale.ROOT); }
    }

    public enum Quality {
        LOW, BALANCED, HIGH;

        public String key() { return "cobalmoon.sky.quality." + name().toLowerCase(Locale.ROOT); }

        /** Layers drawn for stars and nebulae (each extra one adds depth). */
        public int layers() { return this == LOW ? 1 : this == BALANCED ? 2 : 3; }

        /** Aurora curtains. */
        public int curtains() { return this == LOW ? 3 : this == BALANCED ? 5 : 8; }

        /** Dome segments around the horizon. */
        public int segments() { return this == LOW ? 8 : this == BALANCED ? 12 : 18; }
    }

    /** A sky the player saved under a name. */
    public record Custom(String name, SkyConfig sky) {}

    public static final int MAX_CUSTOM = 12;
    private static final Gson GSON = new Gson();

    public final EnumMap<Dim, SkyConfig> dims = new EnumMap<>(Dim.class);
    public Quality quality = Quality.BALANCED;
    public boolean depth3d = true;
    public boolean animations = true;
    public final List<Custom> customs = new ArrayList<>();

    public AtmosphereState() {
        for (Dim d : Dim.values()) dims.put(d, new SkyConfig());
    }

    public SkyConfig of(Dim d) { return dims.get(d); }

    /** The dimension you are in (the Overworld in menus). */
    public static Dim current() {
        var level = Minecraft.getInstance().level;
        if (level == null) return Dim.OVERWORLD;
        var key = level.dimension();
        if (key == Level.NETHER) return Dim.NETHER;
        if (key == Level.END) return Dim.END;
        return Dim.OVERWORLD;
    }

    public String toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quality", quality.name());
        m.put("depth3d", depth3d);
        m.put("animations", animations);
        Map<String, Object> d = new LinkedHashMap<>();
        for (var e : dims.entrySet()) d.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getValue().toJson());
        m.put("dimensions", d);
        List<Object> list = new ArrayList<>();
        for (Custom c : customs) {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("name", c.name());
            cm.put("sky", c.sky().toJson());
            list.add(cm);
        }
        m.put("presets", list);
        return GSON.toJson(m);
    }

    public static AtmosphereState fromJson(String json) {
        AtmosphereState s = new AtmosphereState();
        if (json == null || json.isBlank()) return s;
        Map<?, ?> m;
        try {
            m = GSON.fromJson(json, Map.class);
        } catch (JsonSyntaxException e) {
            return s;
        }
        if (m == null) return s;
        if (m.get("quality") instanceof String q) {
            for (Quality v : Quality.values()) if (v.name().equals(q)) s.quality = v;
        }
        if (m.get("depth3d") instanceof Boolean b) s.depth3d = b;
        if (m.get("animations") instanceof Boolean b) s.animations = b;
        if (m.get("dimensions") instanceof Map<?, ?> d) {
            for (Dim dim : Dim.values()) {
                if (d.get(dim.name().toLowerCase(Locale.ROOT)) instanceof Map<?, ?> cm) s.dims.put(dim, SkyConfig.fromJson(cm));
            }
        }
        if (m.get("presets") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> cm && cm.get("name") instanceof String name && !name.isBlank()
                        && cm.get("sky") instanceof Map<?, ?> sky && s.customs.size() < MAX_CUSTOM) {
                    s.customs.add(new Custom(name, SkyConfig.fromJson(sky)));
                }
            }
        }
        return s;
    }

    /** Saves {@code sky}'s look as a new preset with a free name ("Mi cielo 1", "Mi cielo 2"…). */
    public Custom saveCustom(SkyConfig sky, String baseName) {
        int n = 1;
        String name;
        do {
            name = baseName + " " + n++;
        } while (findCustom(name) != null);
        SkyConfig copy = sky.copy();
        copy.custom = name;
        Custom c = new Custom(name, copy);
        if (customs.size() >= MAX_CUSTOM) customs.remove(0);
        customs.add(c);
        sky.custom = name;
        return c;
    }

    public Custom findCustom(String name) {
        for (Custom c : customs) if (c.name().equals(name)) return c;
        return null;
    }
}
