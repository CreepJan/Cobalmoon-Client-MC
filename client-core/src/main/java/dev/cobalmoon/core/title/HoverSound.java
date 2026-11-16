/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.title;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * The title-screen hover sound: a soft, high click layered with a quiet amethyst shimmer whose long tail
 * gives the reverb. Both are vanilla sounds re-tuned in {@code assets/cobalmoon/sounds.json}.
 */
final class HoverSound {
    private static final SoundEvent CLICK = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", "ui.hover_click"));
    private static final SoundEvent SHIMMER = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("cobalmoon", "ui.hover_shimmer"));
    private static long last;

    private HoverSound() {}

    static void play() {
        long now = System.nanoTime();
        if (now - last < 60_000_000L) return; // sweeping across buttons quickly: no machine-gun clicks
        last = now;
        var sounds = Minecraft.getInstance().getSoundManager();
        sounds.play(SimpleSoundInstance.forUI(CLICK, 1f, 1f));
        sounds.play(SimpleSoundInstance.forUI(SHIMMER, 0.95f + (float) Math.random() * 0.1f, 1f));
    }
}
