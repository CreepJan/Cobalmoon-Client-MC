/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.compat;

import dev.cobalmoon.core.input.Buttons;
import dev.cobalmoon.core.mixin.PlayerSkinModelsAccessor;
import dev.cobalmoon.core.mixin.PlayerSkinWidgetAccessor;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.title.TitleMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The Cobalmoon title screen on 26.x. It extends {@link TitleScreen} so the game, Fabric and other mods still
 * recognise it as the title screen, but draws and handles everything through the shared {@link TitleMenu}.
 */
public final class CobalmoonTitleScreen extends TitleScreen {
    private final TitleMenu menu = new TitleMenu();
    private PlayerSkinWidget model;

    public CobalmoonTitleScreen() {
        super(false);
    }

    public TitleMenu menu() { return menu; }

    @Override
    protected void init() {
        menu.layout(width, height);
        model = null;
        if (TitleScreenModule.showPlayerModel() && menu.modelW() > 0) {
            var skin = minecraft.getSkinManager().createLookup(minecraft.getGameProfile(), false);
            model = new PlayerSkinWidget(menu.modelW(), menu.modelH(), minecraft.getEntityModels(), skin);
            model.setPosition(menu.modelX(), menu.modelY());
        }
    }

    // TitleScreen's realms notifications and fade-in belong to its own init(), which is not used here.
    @Override public void tick() {}
    @Override public void added() {}
    @Override public void removed() {}

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        menu.renderBackdrop(new VersionCanvas(g), mouseX, mouseY);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (model != null) {
            // The body keeps a fixed pose; only the head follows the cursor.
            PlayerSkinWidgetAccessor m = (PlayerSkinWidgetAccessor) model;
            m.cobalmoon$setRotationY(TitleMenu.BODY_YAW);
            m.cobalmoon$setRotationX(TitleMenu.BODY_PITCH);
            PlayerSkinModelsAccessor models = (PlayerSkinModelsAccessor) model;
            menu.turnHead(models.cobalmoon$wideModel().root(), mouseX, mouseY);
            menu.turnHead(models.cobalmoon$slimModel().root(), mouseX, mouseY);
            model.extractRenderState(g, mouseX, mouseY, delta);
            g.nextStratum();
        }
        menu.render(new VersionCanvas(g), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        return menu.click(this, e.x(), e.y(), Buttons.normalize(e.button()));
    }
}
