/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.mixin;

import com.mojang.blaze3d.audio.SoundBuffer;
import dev.cobalmoon.core.sound.UserSound;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * Your own hitsound: when the sound engine asks for the placeholder {@code cobalmoon:hitsounds/user}, it gets the file
 * you attached (already decoded) instead of the silent placeholder. Every other sound is untouched.
 */
@Mixin(value = SoundBufferLibrary.class, priority = 1100)
abstract class SoundBufferLibraryMixin {
    @Inject(method = "getCompleteBuffer", at = @At("HEAD"), cancellable = true)
    private void cobalmoon$userSound(Identifier id, CallbackInfoReturnable<CompletableFuture<SoundBuffer>> cir) {
        if (!UserSound.PLACEHOLDER.equals(id)) return;
        SoundBuffer b = UserSound.buffer();
        if (b != null) cir.setReturnValue(CompletableFuture.completedFuture(b));
    }
}
