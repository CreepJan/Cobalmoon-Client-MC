/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import dev.cobalmoon.core.modules.ReplayModule;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replay Mod (1.21.11): the two moments a frame can be copied for a video: the world alone (just before the HUD and
 * menus are drawn) and the whole picture (just after). Only Minecraft's own render target is read.
 */
@Mixin(value = GameRenderer.class, priority = 1100)
abstract class FrameCaptureMixin {
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void cobalmoon$beforeGui(CallbackInfo ci) {
        ReplayModule.frame(false);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V", shift = At.Shift.AFTER))
    private void cobalmoon$afterGui(CallbackInfo ci) {
        ReplayModule.frame(true);
    }
}
