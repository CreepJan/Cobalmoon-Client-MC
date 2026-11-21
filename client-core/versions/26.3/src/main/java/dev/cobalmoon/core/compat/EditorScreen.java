/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import dev.cobalmoon.core.editor.HudEditor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Thin 26.x screen that forwards everything to the version-independent {@link HudEditor}. */
public final class EditorScreen extends Screen {
    private static final int SHIFT = 1;
    private final HudEditor editor;

    public EditorScreen(HudEditor editor) {
        super(Component.translatable("cobalmoon.editor.title"));
        this.editor = editor;
    }

    public HudEditor editor() { return editor; }

    @Override protected void init() { editor.init(width, height); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        syncTextInput();
        editor.render(new VersionCanvas(g), mouseX, mouseY);
    }

    /** SDL only sends typed characters while text input is on, so follow what the editor needs. */
    private boolean textInput;

    private void syncTextInput() {
        boolean want = editor.wantsTextInput();
        if (want == textInput) return;
        var manager = net.minecraft.client.Minecraft.getInstance().textInputManager();
        if (want) manager.startTextInput(this);
        else manager.stopTextInput(this);
        textInput = want;
    }

    /** The client menu sits on the softly blurred world; the layout view keeps the game sharp to place the HUD. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (editor.panelsVisible() && editor.replay() == null
                && !editor.menu().clearView() && dev.cobalmoon.core.modules.MenuBlur.blursClientMenu()) extractBlurredBackground(g); // the sky stays sharp while you change it
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        return editor.mouseClicked(e.x(), e.y(), dev.cobalmoon.core.input.Buttons.normalize(e.button()), (e.modifiers() & SHIFT) != 0);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        return editor.mouseReleased(e.x(), e.y(), dev.cobalmoon.core.input.Buttons.normalize(e.button()));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        return editor.mouseDragged(e.x(), e.y());
    }

    @Override
    public boolean mouseScrolled(double x, double y, double h, double v) {
        return editor.mouseScrolled(x, y, v);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (editor.keyPressed(e.key(), (e.modifiers() & SHIFT) != 0)) return true;
        return super.keyPressed(e);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        return editor.charTyped(e.codepointAsString()) || super.charTyped(e);
    }

    @Override
    public void removed() {
        if (textInput) {
            net.minecraft.client.Minecraft.getInstance().textInputManager().stopTextInput(this);
            textInput = false;
        }
        editor.close();
    }

    @Override public boolean isPauseScreen() { return false; }
}
