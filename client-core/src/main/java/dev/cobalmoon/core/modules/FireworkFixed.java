/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Firework Fixed: while gliding with elytra, a right click with a firework rocket boosts you even when the
 * crosshair is on a block.
 *
 * <p>What the game does (checked in 1.21.11 and 26.3, the code is the same in both): the rocket itself already
 * gives way while gliding ({@code FireworkRocketItem.useOn} returns PASS when the player is fall flying), so on a
 * plain block the click falls through to the normal boost and no rocket is wasted on the block. What still takes
 * the click is a block with its own right-click action (chest, door, trapdoor, button, lever, crafting table,
 * note block, bed...): Minecraft lets the block handle it first, so mid-flight you open or toggle it and get no
 * boost. This module skips that block interaction, and only that, so the click continues exactly as if you were
 * aiming at the sky: the client sends the game's ordinary "use item" action and the server applies its normal
 * rocket boost. No packets of our own, no change to the boost or to movement.
 */
public final class FireworkFixed extends Module {
    private static FireworkFixed instance;

    final BooleanSetting offhand = setting(new BooleanSetting("offhand", "cobalmoon.firework.offhand", true));

    public FireworkFixed() {
        super("firework_fixed", "cobalmoon.module.firework_fixed", "cobalmoon.module.firework_fixed.desc", Category.MOVEMENT);
        instance = this;
    }

    public static FireworkFixed module() { return instance; }

    /**
     * Whether the block interaction for this hand is skipped: only while gliding, and only for the hand that holds
     * a rocket (or an empty main hand when the rocket is in the other hand, if that option is on). Tested.
     */
    public static boolean skipBlock(boolean enabled, boolean offhandOption, boolean fallFlying, InteractionHand hand,
                                    boolean mainRocket, boolean mainEmpty, boolean offRocket) {
        if (!enabled || !fallFlying) return false;
        if (hand == InteractionHand.MAIN_HAND) return mainRocket || (offhandOption && mainEmpty && offRocket);
        return offRocket;
    }

    /** Called from the right-click handling, for each hand, just before the game would use it on a block. */
    public static boolean skipBlock(LocalPlayer player, InteractionHand hand) {
        FireworkFixed m = instance;
        if (m == null || player == null) return false;
        ItemStack main = player.getMainHandItem(), off = player.getOffhandItem();
        return skipBlock(m.isEnabled(), m.offhand.get(), player.isFallFlying(), hand,
                main.is(Items.FIREWORK_ROCKET), main.isEmpty(), off.is(Items.FIREWORK_ROCKET));
    }
}
