/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import dev.cobalmoon.core.render.GuiCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** {@link GuiCanvas} over 26.x's {@link GuiGraphicsExtractor}. */
public final class VersionCanvas implements GuiCanvas {
    private final GuiGraphicsExtractor g;
    private final Font font = Minecraft.getInstance().font;
    private float alpha = 1f;

    /** The game's GUI drawing object behind this canvas. */
    public net.minecraft.client.gui.GuiGraphicsExtractor graphics() { return g; }

    public VersionCanvas(GuiGraphicsExtractor g) {
        this.g = g;
    }

    @Override public int textWidth(String text) { return font.width(text); }
    @Override public int fontHeight() { return font.lineHeight - 1; }

    @Override
    public void text(String text, int x, int y, int argb, boolean shadow) {
        int c = GuiCanvas.mulAlpha(argb, alpha);
        if ((c >>> 24) > 3) g.text(font, text, x, y, c, shadow);
    }

    @Override
    public void component(net.minecraft.network.chat.Component text, int x, int y, int argb) {
        int c = GuiCanvas.mulAlpha(argb, alpha);
        if ((c >>> 24) > 3) g.text(font, text, x, y, c, false);
    }

    @Override
    public void fill(int x1, int y1, int x2, int y2, int argb) {
        int c = GuiCanvas.mulAlpha(argb, alpha);
        if ((c >>> 24) != 0) g.fill(x1, y1, x2, y2, c);
    }

    @Override
    public void push(float x, float y, float scale) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
    }

    @Override
    public boolean playerHead(java.util.UUID id, int x, int y, int size) {
        var conn = Minecraft.getInstance().getConnection();
        var info = conn == null || id == null ? null : conn.getPlayerInfo(id);
        if (info == null) return false;
        net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(g, info.getSkin(), x, y, size);
        return true;
    }

    @Override
    public float poseScale() {
        var m = g.pose();
        return (float) Math.hypot(m.m00(), m.m01());
    }

    @Override public void pop() { g.pose().popMatrix(); }

    @Override
    public void pushRotated(float x, float y, float scale, float radians) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().rotate(radians);
        g.pose().scale(scale, scale);
    }

    @Override
    public float setAlpha(float a) {
        float prev = alpha;
        alpha = a;
        return prev;
    }

    @Override public float alpha() { return alpha; }
    @Override public void clip(int x1, int y1, int x2, int y2) { g.enableScissor(x1, y1, x2, y2); }
    @Override public void endClip() { g.disableScissor(); }
    @Override public void nextLayer() { g.nextStratum(); }
    @Override public void item(net.minecraft.world.item.ItemStack stack, int x, int y) { g.item(stack, x, y); }

    @Override
    public void itemWithCount(net.minecraft.world.item.ItemStack stack, int x, int y, String countText) {
        g.item(stack, x, y);
        g.itemDecorations(font, stack, x, y, countText);
    }
    private static final java.util.Map<String, net.minecraft.resources.Identifier> TEXTURES = new java.util.HashMap<>();

    @Override
    public void image(String path, int x, int y, int w, int h, int texW, int texH, int argb) {
        int c = GuiCanvas.mulAlpha(argb, alpha);
        if ((c >>> 24) == 0) return;
        var id = TEXTURES.computeIfAbsent(path, p -> net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", p));
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, id, x, y, 0, 0, w, h, texW, texH, texW, texH, c);
    }

    @Override public boolean canDrawTextures() { return true; }

    @Override
    public void gradient(int x1, int y1, int x2, int y2, int top, int bottom) {
        int a = GuiCanvas.mulAlpha(top, alpha), b = GuiCanvas.mulAlpha(bottom, alpha);
        if (((a | b) >>> 24) != 0 && x2 > x1 && y2 > y1) g.fillGradient(x1, y1, x2, y2, a, b);
    }

    @Override
    public void imageRegion(String path, int x, int y, int w, int h, int u, int v, int rw, int rh, int texW, int texH, int argb) {
        int c = GuiCanvas.mulAlpha(argb, alpha);
        if ((c >>> 24) == 0 || w <= 0 || h <= 0) return;
        var id = TEXTURES.computeIfAbsent(path, p -> net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", p));
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, id, x, y, u, v, w, h, rw, rh, texW, texH, c);
    }

    @Override
    public void uiText(String text, int x, int y, int size, boolean bold, int argb) {
        int c = GuiCanvas.mulAlpha(argb, alpha);
        if ((c >>> 24) > 3 && !text.isEmpty()) g.text(font, dev.cobalmoon.core.ui.UiFont.text(text, size, bold), x, y + dev.cobalmoon.core.ui.UiFont.baselineShift(size), c, false);
    }

    @Override
    public int uiWidth(String text, int size, boolean bold) {
        return dev.cobalmoon.core.ui.UiFont.cachedWidth(text, size, bold, () -> font.width(dev.cobalmoon.core.ui.UiFont.text(text, size, bold)));
    }

    @Override public int screenWidth() { return g.guiWidth(); }
    @Override public int screenHeight() { return g.guiHeight(); }
}
