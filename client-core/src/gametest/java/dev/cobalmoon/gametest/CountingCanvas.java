package dev.cobalmoon.gametest;

import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.UiFont;
import net.minecraft.client.Minecraft;

/** A canvas that draws nothing and counts calls, to measure what the menu asks for per frame. Text widths are real. */
final class CountingCanvas implements GuiCanvas {
    private final Minecraft mc;
    long fills, texts, images;

    CountingCanvas(Minecraft mc) { this.mc = mc; }

    void reset() { fills = texts = images = 0; }

    @Override public int textWidth(String text) { return mc.font.width(text); }
    @Override public int fontHeight() { return mc.font.lineHeight - 1; }
    @Override public void text(String text, int x, int y, int argb, boolean shadow) { texts++; }
    @Override public void fill(int x1, int y1, int x2, int y2, int argb) { fills++; }
    @Override public int screenWidth() { return mc.getWindow().getGuiScaledWidth(); }
    @Override public int screenHeight() { return mc.getWindow().getGuiScaledHeight(); }
    @Override public void push(float x, float y, float scale) {}
    @Override public void pop() {}
    @Override public float setAlpha(float a) { return 1f; }
    @Override public float alpha() { return 1f; }
    @Override public void clip(int x1, int y1, int x2, int y2) {}
    @Override public void endClip() {}
    @Override public void nextLayer() {}
    @Override public void item(net.minecraft.world.item.ItemStack stack, int x, int y) { images++; }
    @Override public void image(String path, int x, int y, int w, int h, int texW, int texH, int argb) { images++; }
    @Override public boolean canDrawTextures() { return true; }
    @Override public void imageRegion(String path, int x, int y, int w, int h, int u, int v, int rw, int rh, int texW, int texH, int argb) { images++; }
    @Override public void uiText(String text, int x, int y, int size, boolean bold, int argb) { texts++; }
    @Override public int uiWidth(String text, int size, boolean bold) { return mc.font.width(UiFont.text(text, size, bold)); }
}
