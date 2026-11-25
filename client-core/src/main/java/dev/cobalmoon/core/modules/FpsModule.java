/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.TextHudElement;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import net.minecraft.client.Minecraft;

import java.util.List;

public final class FpsModule extends Module {
    private final BooleanSetting showLabel = setting(new BooleanSetting("show_label", "cobalmoon.setting.show_label", true));
    private final LarpValue larp = new LarpValue(this::setting, 0, LarpValue.NO_LIMIT, 1, 240, 220, 260);

    public FpsModule() {
        super("fps", "cobalmoon.module.fps", "cobalmoon.module.fps.desc", Category.HUD);
        hud(new TextHudElement("fps", "cobalmoon.module.fps", Anchor.TOP_LEFT, 4, 4) {
            @Override
            protected List<String> lines(boolean preview) {
                // Larp Mode only changes this text; the real frame rate is still what the game measures
                String fps = larp.on() ? larp.text(System.currentTimeMillis(), 0) : Integer.toString(Minecraft.getInstance().getFps());
                return List.of(showLabel.get() ? labeled("FPS", fps) : fps);
            }
        });
    }

    @Override
    public boolean enabledByDefault() {
        return true;
    }
}
