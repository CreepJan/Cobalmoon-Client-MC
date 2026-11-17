/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.theme.DefaultTokens;
import dev.cobalmoon.core.render.Rainbow;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;

/**
 * Highlights the block under the crosshair: a coloured outline, a see-through fill, or both, replacing
 * vanilla's selection outline (never two outlines on top of each other). Drawing only: the targeted block,
 * reach and interactions come from vanilla unchanged. The version hooks call {@link #drawOutline} and
 * {@link #drawFill} from Fabric's "before block outline" event, with the depth test on, so walls hide it.
 */
public final class BlockOverlay extends Module {
    public enum Style { OUTLINE, FILL, BOTH }

    final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.setting.overlay.color", DefaultTokens.ACCENT));
    final BooleanSetting rainbow = setting(new BooleanSetting("rainbow", "cobalmoon.setting.rgb", false));
    final NumberSetting rainbowSpeed = setting(new NumberSetting("rainbow_speed", "cobalmoon.setting.rgb_speed", 6, 1, 20, 0.5));
    final NumberSetting rainbowSaturation = setting(new NumberSetting("rainbow_saturation", "cobalmoon.setting.overlay.saturation", 0.72, 0.1, 1, 0.01));
    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.setting.overlay.style", Style.OUTLINE,
            s -> "cobalmoon.overlay.style." + s.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting fill = setting(new BooleanSetting("fill", "cobalmoon.setting.overlay.fill", false));
    final NumberSetting thickness = setting(new NumberSetting("thickness", "cobalmoon.setting.overlay.thickness", 2.5, 1, 10, 0.5));
    final NumberSetting outlineOpacity = setting(new NumberSetting("outline_opacity", "cobalmoon.setting.overlay.outline_opacity", 1, 0.05, 1, 0.05));
    final NumberSetting fillOpacity = setting(new NumberSetting("fill_opacity", "cobalmoon.setting.overlay.fill_opacity", 0.25, 0.02, 1, 0.01));

    private static volatile BlockOverlay instance;
    private boolean syncing;

    public BlockOverlay() {
        super("block_overlay", "cobalmoon.module.block_overlay", "cobalmoon.module.block_overlay.desc", Category.VISUAL);
        // The "Fill" switch and the style describe the same thing: keep them in step.
        fill.onChange(on -> {
            if (syncing) return;
            syncing = true;
            if (on && style.get() == Style.OUTLINE) style.set(Style.BOTH);
            else if (!on && style.get() != Style.OUTLINE) style.set(Style.OUTLINE);
            syncing = false;
            refreshHidden();
        });
        style.onChange(s -> {
            if (syncing) return;
            syncing = true;
            fill.set(s != Style.OUTLINE);
            syncing = false;
            refreshHidden();
        });
        rainbow.onChange(v -> refreshHidden());
        refreshHidden();
        instance = this;
    }

    private void refreshHidden() {
        rainbowSpeed.setHidden(!rainbow.get());
        rainbowSaturation.setHidden(!rainbow.get());
        boolean outline = style.get() != Style.FILL, filled = style.get() != Style.OUTLINE;
        thickness.setHidden(!outline);
        outlineOpacity.setHidden(!outline);
        fillOpacity.setHidden(!filled);
    }

    public static BlockOverlay get() {
        BlockOverlay m = instance;
        return m != null && m.isEnabled() ? m : null;
    }

    public static BlockOverlay module() { return instance; }

    public Style style() { return style.get(); }

    public boolean drawsOutline() { return style.get() != Style.FILL; }

    public boolean drawsFill() { return style.get() != Style.OUTLINE; }

    public ColorSetting colorSetting() { return color; }

    /** The colour now (RGB, no alpha): the chosen one, or the rainbow. */
    public int rgb() {
        if (!rainbow.get()) return color.get() & 0xFFFFFF;
        float hue = Rainbow.hue(System.nanoTime(), rainbowSpeed.get().floatValue(), 0);
        return Rainbow.rgb(hue, rainbowSaturation.get().floatValue(), 1f);
    }

    public int outlineArgb() { return argb(rgb(), outlineOpacity.get().floatValue()); }

    public int fillArgb() { return argb(rgb(), fillOpacity.get().floatValue()); }

    public float thickness() { return thickness.get().floatValue(); }

    public boolean translucentOutline() { return outlineOpacity.get() < 0.999; }

    static int argb(int rgb, float alpha) {
        return (Math.round(Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    // ---- drawing (shared; the version hooks only choose where the vertices go) -------------------

    private static long drawn;

    /** How many highlights were drawn so far (lets the game tests see it ran). */
    public static long drawn() { return drawn; }

    /** Edges of the block's shape as lines, offset by (ox, oy, oz) from the camera. */
    public static void drawOutline(PoseStack.Pose pose, VertexConsumer lines, VoxelShape shape, double ox, double oy, double oz, int argb, float width) {
        float w = width * Math.max(1f, Minecraft.getInstance().getWindow().getHeight() / 1080f);
        shape.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            float dx = (float) (x2 - x1), dy = (float) (y2 - y1), dz = (float) (z2 - z1);
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6f) return;
            dx /= len;
            dy /= len;
            dz /= len;
            lines.addVertex(pose, (float) (x1 + ox), (float) (y1 + oy), (float) (z1 + oz)).setColor(argb).setNormal(pose, dx, dy, dz).setLineWidth(w);
            lines.addVertex(pose, (float) (x2 + ox), (float) (y2 + oy), (float) (z2 + oz)).setColor(argb).setNormal(pose, dx, dy, dz).setLineWidth(w);
        });
        drawn++;
    }

    /**
     * The faces of the block's shape as see-through quads, pushed out a hair so they do not flicker against
     * the block's own faces.
     */
    public static void drawFill(PoseStack.Pose pose, VertexConsumer quads, VoxelShape shape, double ox, double oy, double oz, int argb) {
        double e = 0.002;
        shape.forAllBoxes((x1, y1, z1, x2, y2, z2) -> {
            float a = (float) (x1 - e + ox), b = (float) (y1 - e + oy), c = (float) (z1 - e + oz);
            float d = (float) (x2 + e + ox), f = (float) (y2 + e + oy), g = (float) (z2 + e + oz);
            quad(quads, pose, argb, a, b, c, d, b, c, d, b, g, a, b, g); // bottom
            quad(quads, pose, argb, a, f, c, a, f, g, d, f, g, d, f, c); // top
            quad(quads, pose, argb, a, b, c, a, f, c, d, f, c, d, b, c); // north
            quad(quads, pose, argb, a, b, g, d, b, g, d, f, g, a, f, g); // south
            quad(quads, pose, argb, a, b, c, a, b, g, a, f, g, a, f, c); // west
            quad(quads, pose, argb, d, b, c, d, f, c, d, f, g, d, b, g); // east
        });
        drawn++;
    }

    private static void quad(VertexConsumer q, PoseStack.Pose p, int argb, float... v) {
        for (int i = 0; i < 12; i += 3) q.addVertex(p, v[i], v[i + 1], v[i + 2]).setColor(argb);
    }
}
