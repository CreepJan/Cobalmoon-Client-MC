/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.render.Panels;
import dev.cobalmoon.core.render.WorldCamera;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.Tr;
import dev.cobalmoon.core.waypoints.Shapes;
import dev.cobalmoon.core.waypoints.Waypoint;
import dev.cobalmoon.core.waypoints.WaypointStore;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Waypoints and notes: points you mark in a world (a key, or the panel), each with a name, a note, a colour and an
 * icon. They show over the world with their distance (and note when you look at them), as arrows at the edge of the
 * screen when behind you, as a light beam, and in a HUD list of the nearest ones. The place you died can be marked
 * for you. Everything stays on this computer and only uses positions you chose or were at: nothing hidden is revealed.
 */
public final class Waypoints extends Module {
    private static volatile Waypoints instance;

    // markers
    final BooleanSetting markers = setting(new BooleanSetting("markers", "cobalmoon.waypoints.markers", true));
    final NumberSetting markerSize = setting(new NumberSetting("marker_size", "cobalmoon.waypoints.marker_size", 7, 3, 16, 0.5));
    final BooleanSetting showName = setting(new BooleanSetting("show_name", "cobalmoon.waypoints.show_name", true));
    final BooleanSetting showDistance = setting(new BooleanSetting("show_distance", "cobalmoon.waypoints.show_distance", true));
    final BooleanSetting showCoords = setting(new BooleanSetting("show_coords", "cobalmoon.waypoints.show_coords", false));
    final NumberSetting labelScale = setting(new NumberSetting("label_scale", "cobalmoon.waypoints.label_scale", 1, 0.5, 2, 0.05));
    final BooleanSetting labelBackground = setting(new BooleanSetting("label_background", "cobalmoon.waypoints.label_background", true));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.waypoints.opacity", 1, 0.2, 1, 0.05));
    final BooleanSetting focusDetails = setting(new BooleanSetting("focus_details", "cobalmoon.waypoints.focus_details", true));
    final NumberSetting focusAngle = setting(new NumberSetting("focus_angle", "cobalmoon.waypoints.focus_angle", 6, 1, 25, 1));
    final NumberSetting maxDistance = setting(new NumberSetting("max_distance", "cobalmoon.waypoints.max_distance", 0, 0, 20000, 50));
    final NumberSetting hideNear = setting(new NumberSetting("hide_near", "cobalmoon.waypoints.hide_near", 2, 0, 32, 1));
    // edge
    final BooleanSetting edgeArrows = setting(new BooleanSetting("edge_arrows", "cobalmoon.waypoints.edge_arrows", true));
    final NumberSetting arrowSize = setting(new NumberSetting("arrow_size", "cobalmoon.waypoints.arrow_size", 6, 3, 14, 0.5));
    final NumberSetting edgeMargin = setting(new NumberSetting("edge_margin", "cobalmoon.waypoints.edge_margin", 18, 4, 80, 1));
    // beam
    final BooleanSetting beam = setting(new BooleanSetting("beam", "cobalmoon.waypoints.beam", true));
    final NumberSetting beamWidth = setting(new NumberSetting("beam_width", "cobalmoon.waypoints.beam_width", 0.3, 0.05, 1.5, 0.05));
    final NumberSetting beamOpacity = setting(new NumberSetting("beam_opacity", "cobalmoon.waypoints.beam_opacity", 0.35, 0.05, 1, 0.05));
    final NumberSetting beamHeight = setting(new NumberSetting("beam_height", "cobalmoon.waypoints.beam_height", 160, 8, 384, 8));
    final NumberSetting beamNear = setting(new NumberSetting("beam_near", "cobalmoon.waypoints.beam_near", 6, 0, 64, 1));
    // worlds
    final BooleanSetting crossDimensions = setting(new BooleanSetting("cross_dimensions", "cobalmoon.waypoints.cross_dimensions", true));
    final BooleanSetting deathPoints = setting(new BooleanSetting("death_points", "cobalmoon.waypoints.death_points", true));
    final NumberSetting deathKeep = setting(new NumberSetting("death_keep", "cobalmoon.waypoints.death_keep", 3, 1, 10, 1));
    final ColorSetting deathColor = setting(new ColorSetting("death_color", "cobalmoon.waypoints.death_color", 0xFFFF4D6D));
    final ColorSetting newColor = setting(new ColorSetting("new_color", "cobalmoon.waypoints.new_color", 0xFF5B86FF));
    final BooleanSetting cycleColors = setting(new BooleanSetting("cycle_colors", "cobalmoon.waypoints.cycle_colors", true));
    // list
    final NumberSetting listCount = setting(new NumberSetting("list_count", "cobalmoon.waypoints.list_count", 4, 1, 10, 1));
    final BooleanSetting listArrows = setting(new BooleanSetting("list_arrows", "cobalmoon.waypoints.list_arrows", true));

    public static final int[] PALETTE = {0xFF5B86FF, 0xFF4DD8FF, 0xFF4ADE9B, 0xFFFFE066, 0xFFFFB84D, 0xFFFF4D6D, 0xFFFF7AD9, 0xFFB57BFF, 0xFFFFFFFF};

    private final WaypointStore store;
    private KeyMapping addKey, toggleKey;
    private boolean hiddenForNow, wasDead;
    private String focused;

    public Waypoints(Path configRoot) {
        super("waypoints", "cobalmoon.module.waypoints", "cobalmoon.module.waypoints.desc", Category.OTHER);
        instance = this;
        store = new WaypointStore(configRoot == null ? null : configRoot.resolve("waypoints.json"));
        for (Setting<?> s : List.of(markers, focusDetails, edgeArrows, beam, deathPoints)) s.onChange(v -> refresh());
        refresh();
        hud(new NearestList(new HudLayout(Anchor.CENTER_RIGHT, 4, 0)));
        on(Events.ClientTick.class, e -> tick());
    }

    private void refresh() {
        for (Setting<?> s : List.of(markerSize, showName, showDistance, showCoords, labelScale, labelBackground, opacity, focusDetails, maxDistance, hideNear)) {
            s.setHidden(!markers.get());
        }
        focusAngle.setHidden(!markers.get() || !focusDetails.get());
        arrowSize.setHidden(!edgeArrows.get());
        edgeMargin.setHidden(!edgeArrows.get());
        for (Setting<?> s : List.of(beamWidth, beamOpacity, beamHeight, beamNear)) s.setHidden(!beam.get());
        deathKeep.setHidden(!deathPoints.get());
        deathColor.setHidden(!deathPoints.get());
    }

    public static Waypoints module() { return instance; }

    public WaypointStore store() { return store; }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(markers, markerSize, showName, showDistance, showCoords, labelScale, labelBackground, opacity,
                        focusDetails, focusAngle, maxDistance, hideNear),
                List.of(edgeArrows, arrowSize, edgeMargin),
                List.of(beam, beamWidth, beamOpacity, beamHeight, beamNear),
                List.of(crossDimensions, deathPoints, deathKeep, deathColor, newColor, cycleColors),
                List.of(listCount, listArrows));
    }

    public void bindKeys(KeyMapping add, KeyMapping toggle) {
        addKey = add;
        toggleKey = toggle;
    }

    public KeyMapping addKey() { return addKey; }

    public KeyMapping toggleKey() { return toggleKey; }

    @Override
    public boolean enabledByDefault() { return true; }

    // ---- where -----------------------------------------------------------------------------------------------

    /** The world you are in, as the store names it; null in menus. */
    public static String worldKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null) {
            return "local:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        }
        ServerData d = mc.getCurrentServer();
        if (d != null && d.ip != null) return (d.isRealm() ? "realm:" : "server:") + d.ip.trim().toLowerCase(Locale.ROOT);
        return "unknown";
    }

    /** The dimension you are in: overworld, nether, end or the dimension's own name. */
    public static String dimension() {
        var level = Minecraft.getInstance().level;
        if (level == null) return "overworld";
        var key = level.dimension();
        if (key == Level.OVERWORLD) return "overworld";
        if (key == Level.NETHER) return "nether";
        if (key == Level.END) return "end";
        return String.valueOf(key);
    }

    /** The points of the world you are in. */
    public List<Waypoint> here() {
        String w = worldKey();
        return w == null ? List.of() : store.of(w);
    }

    public void update(Waypoint p) {
        String w = worldKey();
        if (w != null) store.update(w, p);
    }

    public void remove(String id) {
        String w = worldKey();
        if (w != null) store.remove(w, id);
    }

    /** Marks where you stand; returns the new point, or null when not in a world or the world is full. */
    public Waypoint addHere() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        String w = worldKey();
        if (p == null || w == null) return null;
        List<Waypoint> now = store.of(w);
        int n = 1;
        for (Waypoint x : now) if (x.kind() == Waypoint.Kind.NORMAL) n++;
        int color = cycleColors.get() ? PALETTE[(n - 1) % PALETTE.length] : newColor.get();
        Waypoint wp = new Waypoint(null, Tr.of("cobalmoon.waypoints.default_name", n), "", p.getBlockX(), p.getBlockY(), p.getBlockZ(),
                dimension(), color, Waypoint.Icon.DIAMOND, true, Waypoint.Kind.NORMAL, System.currentTimeMillis());
        return store.add(w, wp) ? wp : null;
    }

    public void setAllVisible(boolean v) {
        String w = worldKey();
        if (w != null) store.setAllVisible(w, v);
    }

    public void removeDeaths() {
        String w = worldKey();
        if (w != null) store.removeDeaths(w);
    }

    // ---- tick ------------------------------------------------------------------------------------------------

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (addKey != null) {
            while (addKey.consumeClick()) {
                Waypoint wp = addHere();
                if (p != null) {
                    dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(wp == null ? Tr.of("cobalmoon.waypoints.full")
                            : Tr.of("cobalmoon.waypoints.added", wp.name())));
                }
            }
        }
        if (toggleKey != null) {
            while (toggleKey.consumeClick()) {
                hiddenForNow = !hiddenForNow;
                if (p != null) dev.cobalmoon.core.compat.Platform.overlayMessage(Component.literal(Tr.of(hiddenForNow ? "cobalmoon.waypoints.hidden_now" : "cobalmoon.waypoints.shown_now")));
            }
        }
        if (p == null) {
            wasDead = false;
            return;
        }
        boolean dead = p.isDeadOrDying();
        if (dead && !wasDead && deathPoints.get()) {
            String w = worldKey();
            if (w != null) {
                String time = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
                store.add(w, new Waypoint(null, Tr.of("cobalmoon.waypoints.death_name", time), "", p.getBlockX(), p.getBlockY(), p.getBlockZ(),
                        dimension(), deathColor.get(), Waypoint.Icon.CROSS, true, Waypoint.Kind.DEATH, System.currentTimeMillis()));
                store.trimDeaths(w, deathKeep.intValue());
            }
        }
        wasDead = dead;
    }

    // ---- maths -----------------------------------------------------------------------------------------------

    /** "34 m", "1.2 km". Tested. */
    public static String distanceText(double d) {
        if (d < 1000) return Math.round(d) + " m";
        return String.format(Locale.ROOT, d < 10000 ? "%.1f km" : "%.0f km", d / 1000);
    }

    /**
     * Where a point is relative to where you look, in degrees: 0 ahead, positive to the right, ±180 behind.
     * Minecraft yaw: 0 faces +z (south), 90 faces −x (west). Tested.
     */
    public static float relativeYaw(double px, double pz, float yaw, double tx, double tz) {
        double target = Math.toDegrees(Math.atan2(-(tx - px), tz - pz));
        double rel = target - yaw;
        rel = ((rel % 360) + 540) % 360 - 180;
        return (float) rel;
    }

    private boolean shows() { return isEnabled() && !hiddenForNow; }

    private record Seen(Waypoint p, double x, double y, double z, double dist) {}

    private List<Seen> seen() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer pl = mc.player;
        if (pl == null) return List.of();
        String dim = dimension();
        List<Seen> out = new ArrayList<>();
        for (Waypoint w : here()) {
            if (!w.visible()) continue;
            double[] at = w.seenFrom(dim, crossDimensions.get());
            if (at == null) continue;
            double dx = at[0] - pl.getX(), dy = at[1] - pl.getY(), dz = at[2] - pl.getZ();
            out.add(new Seen(w, at[0], at[1], at[2], Math.sqrt(dx * dx + dy * dy + dz * dz)));
        }
        return out;
    }

    // ---- over the world --------------------------------------------------------------------------------------

    /** Markers, labels and edge arrows; called with the HUD, under its elements. */
    public void drawHud(GuiCanvas c) {
        if (!shows() || (!markers.get() && !edgeArrows.get())) return;
        List<Seen> list = seen();
        if (list.isEmpty()) return;
        float gs = (float) Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        int sw = c.screenWidth(), sh = c.screenHeight();
        float W = sw * gs, H = sh * gs;
        // the point nearest the crosshair (within the focus angle) shows its details
        String focus = null;
        double best = focusAngle.get();
        List<float[]> proj = new ArrayList<>();
        for (Seen s : list) {
            float[] p = WorldCamera.project(s.x, s.y, s.z, W, H);
            proj.add(p);
            if (p == null || p[5] <= 0) continue;
            double ang = Math.toDegrees(Math.atan2(Math.sqrt(p[0] * p[0] + p[1] * p[1]), -p[2]));
            if (ang < best) {
                best = ang;
                focus = s.p.id();
            }
        }
        focused = focus;
        float prev = c.setAlpha(c.alpha() * opacity.get().floatValue());
        c.push(0, 0, 1f / gs);
        try {
            // far ones first, so near labels sit on top
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) order.add(i);
            order.sort(Comparator.comparingDouble((Integer i) -> list.get(i).dist).reversed());
            for (int i : order) {
                Seen s = list.get(i);
                float[] p = proj.get(i);
                if (p == null) continue;
                if (maxDistance.get() > 0 && s.dist > maxDistance.get()) continue;
                if (s.dist < hideNear.get()) continue;
                boolean onScreen = p[5] > 0.05f && p[3] >= 0 && p[3] <= W && p[4] >= 0 && p[4] <= H;
                if (onScreen && markers.get()) drawMarker(c, s, p[3], p[4], gs, s.p.id().equals(focus));
                else if (!onScreen && edgeArrows.get()) {
                    float dx = p[0], dy = -p[1];
                    if (p[2] > 0 && Math.abs(dx) < 1e-3f && Math.abs(dy) < 1e-3f) dy = 1;
                    float[] e = WorldCamera.edgePoint(dx, dy, W, H, edgeMargin.get().floatValue() * gs);
                    float a = arrowSize.get().floatValue() * gs;
                    Shapes.fill(c, Shapes.arrow(), e[0] + 1, e[1] + 1, a * 1.15f, e[2] + (float) Math.PI / 2, 0x90000000);
                    Shapes.fill(c, Shapes.arrow(), e[0], e[1], a, e[2] + (float) Math.PI / 2, s.p.color());
                }
            }
        } finally {
            c.pop();
            c.setAlpha(prev);
        }
    }

    private void drawMarker(GuiCanvas c, Seen s, float x, float y, float gs, boolean focus) {
        float r = markerSize.get().floatValue() * gs * (focus ? 1.15f : 1f);
        Shapes.fill(c, Shapes.icon(s.p.icon()), x, y, r * 1.22f, 0, 0xB0000000);
        Shapes.fill(c, Shapes.icon(s.p.icon()), x, y, r, 0, s.p.color());
        int size = Math.max(8, Math.round(11 * gs * labelScale.get().floatValue()));
        List<String[]> lines = new ArrayList<>(); // text, bold flag
        String head = showName.get() ? s.p.name() : "";
        if (showDistance.get()) head = head.isEmpty() ? distanceText(s.dist) : head + "  ·  " + distanceText(s.dist);
        if (!head.isEmpty()) lines.add(new String[]{head, "b"});
        boolean details = focus && focusDetails.get();
        if ((showCoords.get() || details) && !StreamerMode.hidesWaypointCoords()) {
            lines.add(new String[]{s.p.x() + "  " + s.p.y() + "  " + s.p.z(), ""});
        }
        if (details && !s.p.note().isBlank()) lines.add(new String[]{s.p.note(), ""});
        if (lines.isEmpty()) return;
        int small = Math.max(8, Math.round(size * 0.85f));
        int w = 0, h = 0;
        for (String[] l : lines) {
            int sz = l[1].isEmpty() ? small : size;
            w = Math.max(w, c.uiWidth(l[0], sz, !l[1].isEmpty()));
            h += sz + Math.round(3 * gs);
        }
        int pad = Math.round(4 * gs);
        int bx = Math.round(x - w / 2f) - pad, by = Math.round(y - r * 1.3f) - h - pad * 2;
        if (labelBackground.get()) {
            RoundRect.fill(c, bx, by, w + pad * 2, h + pad, Math.round(5 * gs), focus ? 0xC0101A36 : 0x99101828);
            c.fill(bx + Math.round(3 * gs), by + h + pad - Math.max(1, Math.round(gs)), bx + w + pad * 2 - Math.round(3 * gs), by + h + pad, s.p.color());
        }
        int ty = by + pad;
        for (String[] l : lines) {
            boolean bold = !l[1].isEmpty();
            int sz = bold ? size : small;
            int tw = c.uiWidth(l[0], sz, bold);
            int col = bold ? 0xFFFFFFFF : 0xFFC9D4EE;
            if (!labelBackground.get()) c.uiText(l[0], Math.round(x - tw / 2f) + 1, ty + 1, sz, bold, 0xA0000000);
            c.uiText(l[0], Math.round(x - tw / 2f), ty, sz, bold, col);
            ty += sz + Math.round(3 * gs);
        }
    }

    /** The light beams, with the level's geometry (relative to the camera). */
    public void drawBeams(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
        if (!shows() || !beam.get()) return;
        Minecraft mc = Minecraft.getInstance();
        float far = Math.max(48f, mc.options.getEffectiveRenderDistance() * 16f * 0.9f);
        for (Seen s : seen()) {
            if (s.dist < beamNear.get() || (maxDistance.get() > 0 && s.dist > maxDistance.get())) continue;
            double rx = s.x - cam.x, rz = s.z - cam.z, ry = s.p.y() - cam.y;
            double hd = Math.sqrt(rx * rx + rz * rz);
            float k = hd > far ? (float) (far / hd) : 1f; // far away: drawn nearer, same direction, so it is not cut off
            float bx = (float) (rx * k), bz = (float) (rz * k), by = (float) (ry * k);
            float len = (float) Math.max(1e-3, Math.sqrt(bx * bx + bz * bz));
            float px = -bz / len, pz = bx / len; // across the view
            float wdt = beamWidth.get().floatValue() * Math.max(1f, (float) (hd / 60.0)) * k;
            float height = beamHeight.get().floatValue() * k;
            int col = s.p.color() & 0xFFFFFF;
            int base = Math.round(255 * beamOpacity.get().floatValue());
            quad(pose, vc, bx, by, bz, px, pz, wdt, height, (base << 24) | col, col);
            quad(pose, vc, bx, by, bz, px, pz, wdt * 0.35f, height * 0.85f, (Math.min(255, base * 2) << 24) | 0xFFFFFF & (col | 0x404040), col);
        }
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, float px, float pz, float w,
                             float h, int bottom, int col) {
        float hx = px * w / 2, hz = pz * w / 2;
        int top = col; // alpha 0
        vc.addVertex(pose, x - hx, y, z - hz).setColor(bottom);
        vc.addVertex(pose, x + hx, y, z + hz).setColor(bottom);
        vc.addVertex(pose, x + hx, y + h, z + hz).setColor(top);
        vc.addVertex(pose, x - hx, y + h, z - hz).setColor(top);
        // the other side, in case faces are culled
        vc.addVertex(pose, x - hx, y + h, z - hz).setColor(top);
        vc.addVertex(pose, x + hx, y + h, z + hz).setColor(top);
        vc.addVertex(pose, x + hx, y, z + hz).setColor(bottom);
        vc.addVertex(pose, x - hx, y, z - hz).setColor(bottom);
    }

    // ---- nearest list ----------------------------------------------------------------------------------------

    private final class NearestList extends HudElement {
        NearestList(HudLayout l) {
            super("waypoint_list", "cobalmoon.waypoints.list", l);
        }

        private record Row(String name, String dist, int color, float yaw) {}

        private List<Row> rows(boolean preview) {
            List<Row> out = new ArrayList<>();
            LocalPlayer p = Minecraft.getInstance().player;
            if (p != null && shows()) {
                List<Seen> list = new ArrayList<>(seen());
                list.sort(Comparator.comparingDouble(Seen::dist));
                for (Seen s : list) {
                    if (out.size() >= listCount.intValue()) break;
                    out.add(new Row(s.p.name(), distanceText(s.dist), s.p.color(), relativeYaw(p.getX(), p.getZ(), p.getYRot(), s.x, s.z)));
                }
            }
            if (out.isEmpty() && preview) {
                out.add(new Row(Tr.of("cobalmoon.waypoints.preview_home"), "48 m", 0xFF4ADE9B, -30));
                out.add(new Row(Tr.of("cobalmoon.waypoints.preview_mine"), "312 m", 0xFFFFB84D, 95));
            }
            return out;
        }

        @Override
        protected boolean shouldRender() { return !rows(false).isEmpty(); }

        private int arrowW(HudCanvas c) { return listArrows.get() ? c.lineHeight() + 3 : 0; }

        @Override
        public int width(HudCanvas c, boolean preview) {
            int w = 0;
            for (Row r : rows(preview)) w = Math.max(w, c.styledWidth(r.name) + 10 + c.styledWidth(r.dist));
            return w + 7 + arrowW(c) + c.style().padding() * 2;
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            int n = Math.max(1, rows(preview).size());
            return n * c.lineHeight() + (n - 1) * c.style().lineSpacing() + c.style().padding() * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            List<Row> rows = rows(preview);
            int pad = c.style().padding(), lh = c.lineHeight(), w = width(c, preview), y = pad;
            HudLayout l = layout();
            for (Row r : rows) {
                int x = pad;
                int dot = Math.max(3, lh / 2);
                c.fill(x, y + (lh - dot) / 2, x + dot, y + (lh - dot) / 2 + dot, r.color);
                x += dot + 4;
                c.styledText(r.name, x, y, l.textColor, l.shadow);
                int dw = c.styledWidth(r.dist);
                int right = w - pad - arrowW(c);
                c.styledText(r.dist, right - dw, y, l.accentColor, l.shadow);
                if (listArrows.get() && c instanceof GuiCanvas g) {
                    float k = Panels.pixels(g);
                    g.push(0, 0, 1f / k);
                    try {
                        float cx = (right + 3 + lh / 2f) * k, cy = (y + lh / 2f) * k;
                        Shapes.fill(g, Shapes.arrow(), cx, cy, lh * 0.42f * k, (float) Math.toRadians(r.yaw), r.color);
                    } finally {
                        g.pop();
                    }
                }
                y += lh + c.style().lineSpacing();
            }
        }
    }

    /** The id of the point you are looking at (for the panel), or null. */
    public String focused() { return focused; }
}
