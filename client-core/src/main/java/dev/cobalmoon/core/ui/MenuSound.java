/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * Crystal sounds of the client menu, built from vanilla amethyst sounds re-tuned in
 * {@code assets/cobalmoon/sounds.json}:
 * <ul>
 *   <li>hover: a soft, high glass tap (amethyst steps);</li>
 *   <li>click: a crisp crystal "ting" layered with a short bell tail (amethyst cluster + resonance), a little
 *       lower when something is switched off.</li>
 * </ul>
 */
public final class MenuSound {
    private static final SoundEvent HOVER = event("ui.menu_hover");
    private static final SoundEvent CLICK = event("ui.menu_click");
    private static final SoundEvent CHIME = event("ui.menu_chime");
    private static long lastHover, lastClick;

    private MenuSound() {}

    private static SoundEvent event(String path) {
        return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", path));
    }

    /** The pointer moved onto a new control. Sweeping quickly over several controls does not machine-gun. */
    public static void hover() {
        long now = System.nanoTime();
        if (now - lastHover < 45_000_000L || now - lastClick < 120_000_000L) return;
        lastHover = now;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(HOVER, 0.97f + (float) Math.random() * 0.06f, 1f));
    }

    /** A control was pressed; {@code positive} is false when it switches something off or closes. */
    public static void click(boolean positive) {
        long now = System.nanoTime();
        if (now - lastClick < 30_000_000L) return;
        lastClick = now;
        float pitch = positive ? 1f : 0.84f;
        var sounds = Minecraft.getInstance().getSoundManager();
        sounds.play(SimpleSoundInstance.forUI(CLICK, pitch, 1f));
        sounds.play(SimpleSoundInstance.forUI(CHIME, pitch * (0.98f + (float) Math.random() * 0.04f), 1f));
    }
}
