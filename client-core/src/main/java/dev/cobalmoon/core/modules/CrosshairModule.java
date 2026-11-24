/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.api.theme.DefaultTokens;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Replaces the vanilla crosshair with a fully configurable one: many shapes or your own pixel drawing, an outline, a
 * different look while it is on a player or mob, a colour, bar or opening that follows the attack charge, and a gap
 * that opens while you move. Presets for each kind of PvP. Only how the crosshair looks changes: aiming, reach and
 * attacks are Minecraft's own.
 *
 * <p>Every shape becomes a pixel mask once (and its outline a slightly grown copy), turned into a few rectangles and
 * cached; each frame only those rectangles are filled.
 */
public final class CrosshairModule extends Module {
    public enum Style { CROSS, DOT, CROSS_DOT, T, SQUARE, CIRCLE, CIRCLE_DOT, X, CHEVRON, CUSTOM }

    /** The look while on a target: the normal one, or another shape. */
    public enum TargetStyle { SAME, CROSS, DOT, CROSS_DOT, CIRCLE, CIRCLE_DOT, X, SQUARE }

    public enum Targets { PLAYERS, ALL }

    public enum Charge { OFF, COLOR, BAR, OPEN }

    /** Ready-made crosshairs for each kind of PvP; each sets the values below, which stay editable. */
    public enum Preset {
        CLASSIC, SWORD, CRYSTAL, BOW, UHC, BRIDGE;

        Map<String, Object> settingsMap() {
            return switch (this) {
                case CLASSIC -> Map.of("style", "CROSS", "length", 4, "gap", 2, "thickness", 1, "dot_size", 1,
                        "target", false, "charge", "OFF", "dynamic", false, "outline", true);
                case SWORD -> Map.of("style", "CROSS_DOT", "length", 3, "gap", 2, "thickness", 1, "dot_size", 1,
                        "target", true, "target_style", "SAME", "target_color", "#FFFF5B6B", "charge", "COLOR", "dynamic", false);
                case CRYSTAL -> Map.of("style", "CIRCLE_DOT", "length", 3, "gap", 3, "thickness", 1, "dot_size", 1,
                        "target", true, "target_style", "DOT", "target_color", "#FFB46BFF", "charge", "OFF", "dynamic", false);
                case BOW -> Map.of("style", "CROSS", "length", 7, "gap", 3, "thickness", 1, "dot_size", 1,
                        "target", true, "target_style", "SAME", "target_color", "#FF4ADE9B", "charge", "OFF", "dynamic", true);
                case UHC -> Map.of("style", "CROSS_DOT", "length", 4, "gap", 2, "thickness", 1, "dot_size", 2,
                        "target", true, "target_style", "CIRCLE_DOT", "target_color", "#FFFF5B6B", "charge", "BAR", "dynamic", false);
                case BRIDGE -> Map.of("style", "DOT", "length", 2, "gap", 0, "thickness", 1, "dot_size", 2,
                        "target", false, "charge", "OFF", "dynamic", false, "outline", true);
            };
        }
    }

    /** Pixels per side of the custom drawing. */
    public static final int GRID = 15;

    // shape
    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.setting.crosshair.style", Style.CROSS,
            s -> "cobalmoon.crosshair.style." + s.name().toLowerCase(Locale.ROOT)));
    final NumberSetting length = setting(new NumberSetting("length", "cobalmoon.setting.crosshair.length", 4, 1, 20, 1));
    final NumberSetting gap = setting(new NumberSetting("gap", "cobalmoon.setting.crosshair.gap", 2, 0, 12, 1));
    final NumberSetting thickness = setting(new NumberSetting("thickness", "cobalmoon.setting.crosshair.thickness", 1, 1, 5, 1));
    final NumberSetting dotSize = setting(new NumberSetting("dot_size", "cobalmoon.crosshair.dot_size", 1, 1, 6, 1));
    final NumberSetting patternScale = setting(new NumberSetting("pattern_scale", "cobalmoon.crosshair.pattern_scale", 1, 1, 3, 1));
    final StringSetting pattern = setting(new StringSetting("pattern", "cobalmoon.crosshair.pattern", defaultPattern(), 400));
    // colour
    final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.setting.crosshair.color", DefaultTokens.ACCENT));
    final NumberSetting opacity = setting(new NumberSetting("opacity", "cobalmoon.crosshair.opacity", 1, 0.1, 1, 0.05));
    final BooleanSetting rgb = setting(new BooleanSetting("rgb", "cobalmoon.setting.rgb", false));
    final NumberSetting rgbSpeed = setting(new NumberSetting("rgb_speed", "cobalmoon.setting.rgb_speed", 6, 1, 20, 0.5));
    final BooleanSetting outline = setting(new BooleanSetting("outline", "cobalmoon.setting.crosshair.outline", true));
    final ColorSetting outlineColor = setting(new ColorSetting("outline_color", "cobalmoon.setting.crosshair.outline_color", 0xCC000000 | (DefaultTokens.NIGHT & 0xFFFFFF)));
    final NumberSetting outlineWidth = setting(new NumberSetting("outline_width", "cobalmoon.crosshair.outline_width", 1, 1, 3, 1));
    // on a target
    final BooleanSetting target = setting(new BooleanSetting("target", "cobalmoon.crosshair.target", false));
    final EnumSetting<Targets> targets = setting(new EnumSetting<>("targets", "cobalmoon.crosshair.targets", Targets.ALL,
            t -> "cobalmoon.crosshair.targets." + t.name().toLowerCase(Locale.ROOT)));
    final EnumSetting<TargetStyle> targetStyle = setting(new EnumSetting<>("target_style", "cobalmoon.crosshair.target_style", TargetStyle.SAME,
            s -> "cobalmoon.crosshair.target_style." + s.name().toLowerCase(Locale.ROOT)));
    final ColorSetting targetColor = setting(new ColorSetting("target_color", "cobalmoon.crosshair.target_color", 0xFFFF5B6B));
    final NumberSetting targetGap = setting(new NumberSetting("target_gap", "cobalmoon.crosshair.target_gap", 0, -6, 8, 1));
    // attack charge
    final EnumSetting<Charge> charge = setting(new EnumSetting<>("charge", "cobalmoon.crosshair.charge", Charge.OFF,
            c -> "cobalmoon.crosshair.charge." + c.name().toLowerCase(Locale.ROOT)));
    final ColorSetting chargingColor = setting(new ColorSetting("charging_color", "cobalmoon.crosshair.charging_color", 0xFF8291B8));
    final ColorSetting readyColor = setting(new ColorSetting("ready_color", "cobalmoon.crosshair.ready_color", 0xFF4ADE9B));
    // movement
    final BooleanSetting dynamic = setting(new BooleanSetting("dynamic", "cobalmoon.crosshair.dynamic", false));
    final NumberSetting dynamicGap = setting(new NumberSetting("dynamic_gap", "cobalmoon.crosshair.dynamic_gap", 3, 1, 10, 1));

    private static CrosshairModule instance;
    private final Map<String, int[]> masks = new LinkedHashMap<>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, int[]> e) { return size() > 24; }
    };
    private float openGap; // smoothed extra gap from movement

    public CrosshairModule() {
        super("crosshair", "cobalmoon.module.crosshair", "cobalmoon.module.crosshair.desc", Category.VISUAL);
        instance = this;
        pattern.setHidden(true); // edited with the grid in the panel
        for (Setting<?> s : List.of(rgb, target, charge, dynamic, style, outline)) s.onChange(v -> refresh());
        refresh();
    }

    public static CrosshairModule module() { return instance; }

    private void refresh() {
        rgbSpeed.setHidden(!rgb.get());
        boolean custom = style.get() == Style.CUSTOM;
        patternScale.setHidden(!custom);
        length.setHidden(custom || style.get() == Style.DOT);
        dotSize.setHidden(custom);
        outlineColor.setHidden(!outline.get());
        outlineWidth.setHidden(!outline.get());
        for (Setting<?> s : List.of(targets, targetStyle, targetColor, targetGap)) s.setHidden(!target.get());
        chargingColor.setHidden(charge.get() == Charge.OFF);
        readyColor.setHidden(charge.get() == Charge.OFF);
        dynamicGap.setHidden(!dynamic.get());
    }

    /** The panel's sections: shape, colour, on a target, attack charge, movement. */
    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(style, length, gap, thickness, dotSize, patternScale),
                List.of(color, opacity, rgb, rgbSpeed, outline, outlineColor, outlineWidth),
                List.of(target, targets, targetStyle, targetColor, targetGap),
                List.of(charge, chargingColor, readyColor),
                List.of(dynamic, dynamicGap));
    }

    public Style style() { return style.get(); }

    public void apply(Preset p) {
        for (var e : p.settingsMap().entrySet()) {
            Setting<?> s = setting(e.getKey());
            if (s != null) s.fromJson(e.getValue());
        }
        refresh();
    }

    // ---- the custom drawing ------------------------------------------------------------------------------------

    /** A small plus as the starting drawing. */
    static String defaultPattern() {
        boolean[] g = new boolean[GRID * GRID];
        int c = GRID / 2;
        for (int i = 3; i <= 5; i++) {
            g[c * GRID + c - i] = g[c * GRID + c + i] = g[(c - i) * GRID + c] = g[(c + i) * GRID + c] = true;
        }
        g[c * GRID + c] = true;
        return encode(g);
    }

    /** The drawing as hex (4 cells per digit). Tested. */
    static String encode(boolean[] g) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < g.length; i += 4) {
            int v = 0;
            for (int k = 0; k < 4; k++) if (i + k < g.length && g[i + k]) v |= 1 << k;
            b.append(Character.forDigit(v, 16));
        }
        return b.toString();
    }

    static boolean[] decode(String s) {
        boolean[] g = new boolean[GRID * GRID];
        for (int i = 0; i < s.length() && i * 4 < g.length; i++) {
            int v = Character.digit(s.charAt(i), 16);
            if (v < 0) continue;
            for (int k = 0; k < 4; k++) if (i * 4 + k < g.length) g[i * 4 + k] = (v & (1 << k)) != 0;
        }
        return g;
    }

    public boolean cell(int x, int y) { return decode(pattern.get())[y * GRID + x]; }

    public void toggleCell(int x, int y) {
        boolean[] g = decode(pattern.get());
        g[y * GRID + x] = !g[y * GRID + x];
        pattern.set(encode(g));
    }

    public void clearPattern() { pattern.set(encode(new boolean[GRID * GRID])); }

    // ---- shapes as pixel masks ---------------------------------------------------------------------------------

    /**
     * The shape's pixels around the centre (0, 0), as rectangles {x1, y1, x2, y2, ...} (rows merged), grown by
     * {@code grow} pixels for the outline. Tested.
     */
    static int[] rects(Style s, int len, int gap, int t, int dot, int grow, boolean[] pattern, int cell) {
        int reach = s == Style.CUSTOM ? (GRID / 2 + 1) * cell : gap + len + t + dot + 2;
        int n = 2 * (reach + grow) + 1, c = reach + grow;
        boolean[] m = new boolean[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) m[y * n + x] = inside(s, x - c, y - c, len, gap, t, dot, pattern, cell);
        }
        if (grow > 0) m = dilate(m, n, grow);
        // runs per row, and a run continuing the same span on the next row grows the rectangle above it
        List<int[]> out = new ArrayList<>();
        for (int y = 0; y < n; y++) {
            int x = 0;
            while (x < n) {
                if (!m[y * n + x]) { x++; continue; }
                int x0 = x;
                while (x < n && m[y * n + x]) x++;
                int rx0 = x0 - c, rx1 = x - c, ry = y - c;
                int[] above = null;
                for (int[] r : out) if (r[0] == rx0 && r[2] == rx1 && r[3] == ry) { above = r; break; }
                if (above != null) above[3] = ry + 1;
                else out.add(new int[]{rx0, ry, rx1, ry + 1});
            }
        }
        int[] r = new int[out.size() * 4];
        for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, r, i * 4, 4);
        return r;
    }

    /** Whether pixel (dx, dy) from the centre belongs to the shape. Pixel centres sit at +0.5. */
    private static boolean inside(Style s, int dx, int dy, int len, int gap, int t, int dot, boolean[] pattern, int cell) {
        float px = dx + 0.5f - (t % 2 == 1 ? 0.5f : 0f), py = dy + 0.5f - (t % 2 == 1 ? 0.5f : 0f);
        float half = t / 2f;
        boolean inDot = Math.abs(dx + 0.5f - (dot % 2 == 1 ? 0.5f : 0f)) <= dot / 2f && Math.abs(dy + 0.5f - (dot % 2 == 1 ? 0.5f : 0f)) <= dot / 2f;
        boolean horiz = Math.abs(py) < half + 0.01f && Math.abs(px) > gap && Math.abs(px) <= gap + len;
        boolean vert = Math.abs(px) < half + 0.01f && Math.abs(py) > gap && Math.abs(py) <= gap + len;
        double dist = Math.hypot(dx + 0.5 - 0.5, dy + 0.5 - 0.5);
        float ringR = gap + len / 2f + 1;
        return switch (s) {
            case DOT -> inDot;
            case CROSS -> horiz || vert;
            case CROSS_DOT -> horiz || vert || inDot;
            case T -> horiz || (vert && py > 0);
            case SQUARE -> {
                int r = Math.max(2, gap + 2);
                yield Math.max(Math.abs(dx), Math.abs(dy)) <= r && Math.max(Math.abs(dx), Math.abs(dy)) > r - t;
            }
            case CIRCLE -> Math.abs(dist - ringR) <= half + 0.25;
            case CIRCLE_DOT -> Math.abs(dist - ringR) <= half + 0.25 || inDot;
            case X -> {
                float ax = Math.abs(dx), ay = Math.abs(dy);
                yield Math.abs(ax - ay) <= half * 1.2f + 0.2f && Math.max(ax, ay) > gap * 0.8f && Math.max(ax, ay) <= gap * 0.8f + len;
            }
            case CHEVRON -> {
                float ax = Math.abs(dx), d = dy - gap;
                yield d >= 0 && d <= len && Math.abs(d - ax) <= half * 1.2f + 0.2f;
            }
            case CUSTOM -> {
                int gx = Math.floorDiv(dx, cell) + GRID / 2, gy = Math.floorDiv(dy, cell) + GRID / 2;
                yield gx >= 0 && gy >= 0 && gx < GRID && gy < GRID && pattern[gy * GRID + gx];
            }
        };
    }

    private static boolean[] dilate(boolean[] m, int n, int r) {
        boolean[] out = new boolean[m.length];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (!m[y * n + x]) continue;
                for (int yy = Math.max(0, y - r); yy <= Math.min(n - 1, y + r); yy++) {
                    for (int xx = Math.max(0, x - r); xx <= Math.min(n - 1, x + r); xx++) out[yy * n + xx] = true;
                }
            }
        }
        return out;
    }

    private int[] cached(Style s, int len, int gap, int t, int dot, int grow) {
        String key = s + "|" + len + "|" + gap + "|" + t + "|" + dot + "|" + grow + (s == Style.CUSTOM ? "|" + pattern.get() + "|" + patternScale.intValue() : "");
        return masks.computeIfAbsent(key, k -> rects(s, len, gap, t, dot, grow, decode(pattern.get()), patternScale.intValue()));
    }

    // ---- what the crosshair shows this frame ----------------------------------------------------------------

    /** Whether the crosshair is on a target that changes its look. */
    boolean onTarget() {
        if (!target.get()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof LivingEntity e) || !e.isAlive()) return false;
        if (mc.player != null && e.isInvisibleTo(mc.player)) return false;
        return targets.get() == Targets.ALL || e instanceof Player;
    }

    /** How charged the attack is (1 = ready). */
    static float chargeOf(Player p) { return p == null ? 1f : p.getAttackStrengthScale(0f); }

    /** The colour while charging: from the charging colour to the ready one. Tested. */
    static int chargeColour(int charging, int ready, float charge) {
        if (charge >= 1f) return ready;
        return KeystrokesModule.blend(charging, ready, Math.max(0f, Math.min(1f, charge)) * 0.6f);
    }

    /** Draws the crosshair centred at (cx, cy). */
    public void draw(HudCanvas c, int cx, int cy) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) { // no game (tests): the plain crosshair
            draw(c, cx, cy, false, 1f, 0f, System.nanoTime());
            return;
        }
        draw(c, cx, cy, onTarget(), chargeOf(mc.player), movement(), System.nanoTime());
    }

    /** How much you are moving (0..1), for the dynamic gap. */
    private float movement() {
        var p = Minecraft.getInstance().player;
        if (p == null) return 0f;
        double sp = Math.hypot(p.getDeltaMovement().x, p.getDeltaMovement().z);
        float m = (float) Math.min(1, sp / 0.28);
        if (!p.onGround()) m = Math.max(m, 1f);
        return m;
    }

    /** Draws with the given state (also used by the menu preview). */
    public void draw(HudCanvas c, int cx, int cy, boolean onTarget, float attackCharge, float moving, long now) {
        Style s = style.get();
        TargetStyle ts = targetStyle.get();
        if (onTarget && ts != TargetStyle.SAME) s = Style.valueOf(ts.name());
        int g = gap.intValue() + (onTarget ? targetGap.intValue() : 0);
        if (dynamic.get()) {
            openGap += (moving * dynamicGap.get().floatValue() - openGap) * 0.25f;
            g += Math.round(openGap);
        }
        if (charge.get() == Charge.OPEN && attackCharge < 1f) g += Math.round((1f - attackCharge) * 4);
        g = Math.max(0, g);
        int len = length.intValue(), t = thickness.intValue(), dot = dotSize.intValue();
        float a = opacity.get().floatValue();
        if (outline.get()) {
            int oc = fade(outlineColor.get(), a);
            int[] o = cached(s, len, g, t, dot, outlineWidth.intValue());
            for (int i = 0; i < o.length; i += 4) c.fill(cx + o[i], cy + o[i + 1], cx + o[i + 2], cy + o[i + 3], oc);
        }
        int fill = color.get();
        if (rgb.get()) fill = dev.cobalmoon.core.render.Rainbow.at(fill, rgbSpeed.get().floatValue(), 0);
        if (charge.get() == Charge.COLOR) fill = chargeColour(chargingColor.get(), readyColor.get(), attackCharge);
        if (onTarget) fill = targetColor.get();
        fill = fade(fill, a);
        int[] r = cached(s, len, g, t, dot, 0);
        for (int i = 0; i < r.length; i += 4) c.fill(cx + r[i], cy + r[i + 1], cx + r[i + 2], cy + r[i + 3], fill);
        if (charge.get() == Charge.BAR && attackCharge < 1f) {
            int w = Math.max(8, (g + len) * 2), y = cy + g + len + 3;
            c.fill(cx - w / 2, y, cx + w / 2, y + 2, fade(0x99000000, a));
            c.fill(cx - w / 2, y, cx - w / 2 + Math.round(w * attackCharge), y + 2, fade(chargeColour(chargingColor.get(), readyColor.get(), attackCharge), a));
        }
    }

    private static int fade(int argb, float a) {
        return (Math.round((argb >>> 24) * a) << 24) | (argb & 0xFFFFFF);
    }
}
