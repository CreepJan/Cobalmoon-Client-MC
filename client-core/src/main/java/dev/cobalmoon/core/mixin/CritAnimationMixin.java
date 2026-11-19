/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.CritSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Crit Sounds (same on 1.21.11 and 26.x): notices the server's "critical hit" animation (the one that spawns the
 * crit particles). Read only: the packet is handled by vanilla as usual.
 */
@Mixin(value = ClientPacketListener.class, priority = 1100)
abstract class CritAnimationMixin {
    @Inject(method = "handleAnimate", at = @At("HEAD"))
    private void cobalmoon$crit(ClientboundAnimatePacket packet, CallbackInfo ci) {
        // the handler first runs on the network thread and is re-run on the game thread: act on the second
        if (!Minecraft.getInstance().isSameThread()) return;
        if (packet.getAction() == ClientboundAnimatePacket.CRITICAL_HIT) CritSounds.criticalHitAnimation(packet.getId());
    }
}
