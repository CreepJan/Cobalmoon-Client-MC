/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.glint;

import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.modules.CustomGlint;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemDisplayContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Glow Outline (part of Custom Glint): a glowing edge around the arm and the item you hold in first person.
 *
 * <p>How it is drawn: the hand pass draws the same model a few more times, each copy moved a whole number of screen
 * pixels in one of eight directions (one ring of copies per pixel of thickness), with Cobalmoon's own shader. That
 * shader keeps only the copy's silhouette (the texture's alpha, so the shape follows every pixel of the model), paints
 * it in the outline colour and puts it behind everything at a fixed depth per ring. So the outline never covers the
 * model or its texture (the real model is in front), the inner ring wins over the outer ones (no doubled lines, no
 * build-up where copies overlap) and nothing changes on the model, its texture, the enchantment glint or the game.
 * Only first-person drawing is touched; other players, the ground, the inventory and GUI items are never outlined.
 *
 * <p>Each copy says which way it moves and which ring it belongs to through the overlay coordinates of its vertices
 * (the shader reads nothing else from them); the colour, opacity and pulse come from a 1×1 parameter texture.
 */
public final class GlowOutline {
    /** The settings' own registration (the module's {@code setting}). */
    public interface Registrar {
        <S extends Setting<?>> S add(S setting);
    }

    /** Thicker than this the outline stops looking like an outline. */
    public static final int MAX_THICKNESS = 6;

    public final BooleanSetting arm, item, pulse;
    public final ColorSetting color;
    public final NumberSetting thickness, intensity, softness, opacity, pulseSpeed;
    private final List<Setting<?>> all = new ArrayList<>();

    public GlowOutline(Registrar r) {
        arm = add(r, new BooleanSetting("glow_arm", "cobalmoon.glow.arm", false));
        item = add(r, new BooleanSetting("glow_item", "cobalmoon.glow.item", false));
        color = add(r, new ColorSetting("glow_color", "cobalmoon.glow.color", 0xFF52E0D0));
        thickness = add(r, new NumberSetting("glow_thickness", "cobalmoon.glow.thickness", 3, 1, MAX_THICKNESS, 1));
        intensity = add(r, new NumberSetting("glow_intensity", "cobalmoon.glow.intensity", 1.2, 0.2, 2, 0.05));
        softness = add(r, new NumberSetting("glow_softness", "cobalmoon.glow.softness", 0.5, 0, 1, 0.05));
        opacity = add(r, new NumberSetting("glow_opacity", "cobalmoon.glow.opacity", 0.9, 0.1, 1, 0.05));
        pulse = add(r, new BooleanSetting("glow_pulse", "cobalmoon.glow.pulse", false));
        pulseSpeed = add(r, new NumberSetting("glow_pulse_speed", "cobalmoon.glow.pulse_speed", 2.5, 0.5, 6, 0.1));
        for (Setting<?> s : all) s.setHidden(true); // drawn by the glint editor
    }

    private <S extends Setting<?>> S add(Registrar r, S s) {
        all.add(r.add(s));
        return s;
    }

    public List<Setting<?>> settings() { return all; }

    /** Back to the defaults; the rest of Custom Glint is left as it is. */
    public void reset() { for (Setting<?> s : all) s.reset(); }

    public boolean any() { return arm.get() || item.get(); }

    // ---- when -------------------------------------------------------------------------------------------------

    private static GlowOutline live() {
        CustomGlint m = CustomGlint.module();
        if (m == null || !m.isEnabled() || !m.glow.any() || m.blockedByShaders()) return null;
        return m.glow;
    }

    /** Whether the first-person arm gets the outline now. */
    public static boolean armActive() {
        GlowOutline g = live();
        return g != null && g.arm.get();
    }

    /** Whether an item drawn in this context gets the outline now (first person only). */
    public static boolean itemActive(ItemDisplayContext ctx) {
        if (ctx != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND && ctx != ItemDisplayContext.FIRST_PERSON_LEFT_HAND) return false;
        GlowOutline g = live();
        return g != null && g.item.get();
    }

    // ---- the copies -------------------------------------------------------------------------------------------

    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};

    /**
     * The overlay value of each copy to draw, inner ring first: {@code thickness} rings of eight copies, each ring
     * {@code unit} screen pixels further out. Tested.
     */
    public static int[] copies(int thickness, int unit, float intensity, float softness) {
        int rings = Math.max(1, Math.min(MAX_THICKNESS, thickness));
        int[] out = new int[rings * DIRECTIONS.length];
        int i = 0;
        for (int ring = 0; ring < rings; ring++) {
            int alpha = Math.round(127 * ringAlpha(ring, rings, softness, intensity));
            int step = (ring + 1) * Math.max(1, unit);
            for (int[] d : DIRECTIONS) out[i++] = encode(d[0] * step, d[1] * step, ring, alpha);
        }
        return out;
    }

    /** The copies for the current settings and window. */
    public static int[] copies() {
        GlowOutline g = live();
        if (g == null) return new int[0];
        return copies(g.thickness.intValue(), unit(), g.intensity.get().floatValue(), g.softness.get().floatValue());
    }

    /** One outline pixel in screen pixels: bigger GUI scales get a bigger step, so it stays pixel-sharp and visible. */
    static int unit() {
        try {
            return Math.max(1, (int) Math.round(Minecraft.getInstance().getWindow().getGuiScale() / 2.0));
        } catch (RuntimeException e) {
            return 1;
        }
    }

    /**
     * How strong a ring is (0..1): full at the edge, fading outwards by the softness (0 = an even band, 1 = fades
     * to nothing), times the intensity. Tested.
     */
    public static float ringAlpha(int ring, int rings, float softness, float intensity) {
        float t = rings <= 1 ? 0f : ring / (float) (rings - 1); // 0 at the edge … 1 outermost
        float fall = 1f - Math.max(0f, Math.min(1f, softness)) * t * 0.85f;
        return Math.max(0f, Math.min(1f, fall * intensity));
    }

    /**
     * The overlay coordinates of a copy: U = x offset (+128) + ring × 256, V = y offset (+128) + strength (0..127) × 256.
     * Both stay below 32768, so they survive as the shader's signed 16-bit values. Tested.
     */
    public static int encode(int dx, int dy, int ring, int alpha127) {
        int u = (Math.max(-127, Math.min(127, dx)) + 128) + Math.max(0, Math.min(127, ring)) * 256;
        int v = (Math.max(-127, Math.min(127, dy)) + 128) + Math.max(0, Math.min(127, alpha127)) * 256;
        return u | (v << 16);
    }

    /** The reverse of {@link #encode}: {dx, dy, ring, alpha}. Tested. */
    public static int[] decode(int overlay) {
        int u = overlay & 0xFFFF, v = (overlay >>> 16) & 0xFFFF;
        return new int[]{(u & 0xFF) - 128, (v & 0xFF) - 128, u >> 8, v >> 8};
    }

    /** The slow pulse: 0.45..1, one breath every {@code seconds}; 1 when off or with reduced motion. Tested. */
    public static float pulse(long millis, double seconds, boolean on) {
        if (!on || seconds <= 0) return 1f;
        double t = (millis % (long) (seconds * 1000)) / (seconds * 1000);
        return (float) (0.725 + 0.275 * Math.cos(t * Math.PI * 2));
    }

    /** The parameter colour for the shader: the outline colour, its alpha the opacity times the pulse. */
    public static int params() {
        GlowOutline g = live();
        if (g == null) return 0;
        boolean breathe = g.pulse.get() && !CobalmoonClient.reduceMotion();
        float a = g.opacity.get().floatValue() * pulse(System.currentTimeMillis(), g.pulseSpeed.get(), breathe);
        return (Math.round(Math.max(0f, Math.min(1f, a)) * 255) << 24) | (g.color.get() & 0xFFFFFF);
    }
}
