/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.waypoints;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * A point you marked in a world: where it is (block coordinates and dimension), its name, an optional note, colour,
 * icon and whether it is shown. Death points are added by the client where you died; nothing else is ever added
 * for you, and nothing is read from the server that you could not already see.
 */
public record Waypoint(String id, String name, String note, int x, int y, int z, String dim, int color, Icon icon,
                       boolean visible, Kind kind, long created) {
    public enum Icon { DIAMOND, CIRCLE, SQUARE, TRIANGLE, STAR, HOUSE, CROSS, FLAG }

    public enum Kind { NORMAL, DEATH }

    public static final int MAX_NAME = 32, MAX_NOTE = 120;

    public Waypoint {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString().substring(0, 8) : id;
        name = clip(name, MAX_NAME);
        note = clip(note, MAX_NOTE);
        dim = dim == null || dim.isBlank() ? "overworld" : dim;
        icon = icon == null ? Icon.DIAMOND : icon;
        kind = kind == null ? Kind.NORMAL : kind;
        color = color | 0xFF000000;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("[\\p{Cntrl}]", "");
        return s.length() > max ? s.substring(0, max) : s;
    }

    public Waypoint withName(String v) { return new Waypoint(id, v, note, x, y, z, dim, color, icon, visible, kind, created); }
    public Waypoint withNote(String v) { return new Waypoint(id, name, v, x, y, z, dim, color, icon, visible, kind, created); }
    public Waypoint withPos(int nx, int ny, int nz, String d) { return new Waypoint(id, name, note, nx, ny, nz, d, color, icon, visible, kind, created); }
    public Waypoint withColor(int v) { return new Waypoint(id, name, note, x, y, z, dim, v, icon, visible, kind, created); }
    public Waypoint withIcon(Icon v) { return new Waypoint(id, name, note, x, y, z, dim, color, v, visible, kind, created); }
    public Waypoint withVisible(boolean v) { return new Waypoint(id, name, note, x, y, z, dim, color, icon, v, kind, created); }

    /** Centre of the block, in world coordinates. */
    public double cx() { return x + 0.5; }
    public double cy() { return y + 0.5; }
    public double cz() { return z + 0.5; }

    /**
     * Where the point is seen from dimension {@code here}: itself in its own dimension, at 1/8 (or 8×) between the
     * Overworld and the Nether when {@code crossDimensions}, otherwise null (not shown). Tested.
     */
    public double[] seenFrom(String here, boolean crossDimensions) {
        if (dim.equals(here)) return new double[]{cx(), cy(), cz()};
        if (!crossDimensions) return null;
        if (dim.equals("overworld") && here.equals("nether")) return new double[]{x / 8.0 + 0.5, cy(), z / 8.0 + 0.5};
        if (dim.equals("nether") && here.equals("overworld")) return new double[]{x * 8.0 + 0.5, cy(), z * 8.0 + 0.5};
        return null;
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        if (!note.isEmpty()) m.put("note", note);
        m.put("x", x);
        m.put("y", y);
        m.put("z", z);
        m.put("dim", dim);
        m.put("color", String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF));
        m.put("icon", icon.name());
        m.put("visible", visible);
        if (kind != Kind.NORMAL) m.put("kind", kind.name());
        m.put("created", created);
        return m;
    }

    /** Reads a saved point; null when it has no usable position. Broken fields fall back to defaults. Tested. */
    public static Waypoint fromJson(Map<?, ?> m) {
        if (!(m.get("x") instanceof Number x) || !(m.get("y") instanceof Number y) || !(m.get("z") instanceof Number z)) return null;
        int color = 0xFF5B86FF;
        if (m.get("color") instanceof String c && c.matches("#?[0-9a-fA-F]{6}")) color = 0xFF000000 | Integer.parseInt(c.replace("#", ""), 16);
        return new Waypoint(str(m.get("id")), str(m.get("name")), str(m.get("note")), x.intValue(), y.intValue(), z.intValue(),
                str(m.get("dim")), color, enumOf(Icon.class, m.get("icon"), Icon.DIAMOND), !Boolean.FALSE.equals(m.get("visible")),
                enumOf(Kind.class, m.get("kind"), Kind.NORMAL), m.get("created") instanceof Number n ? n.longValue() : 0L);
    }

    private static String str(Object o) { return o instanceof String s ? s : ""; }

    private static <E extends Enum<E>> E enumOf(Class<E> type, Object o, E def) {
        if (!(o instanceof String s)) return def;
        try {
            return Enum.valueOf(type, s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }
}
