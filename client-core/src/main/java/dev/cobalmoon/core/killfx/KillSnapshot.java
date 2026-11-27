/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemStack;

/**
 * What a player kill effect may use of the eliminated player, captured the moment the kill is seen (while the entity
 * is still there, dying): where it stood, which way it faced and moved, its skin and a copy of what it held. Only data
 * the client already has; the entity itself is never changed or kept.
 *
 * @param skin  the skin texture, or null (an effect then draws a neutral figure)
 * @param held  a copy of the main-hand item, or {@link ItemStack#EMPTY}
 * @param level the level it happened in (an effect stops if you are no longer there)
 */
public record KillSnapshot(int entityId, String name, double x, double y, double z, float bodyYaw, double vx, double vz,
                           Identifier skin, boolean slim, ItemStack held, Object level) {

    /** From the dying player entity. */
    public static KillSnapshot of(AbstractClientPlayer p, Object level) {
        Identifier skin = null;
        boolean slim = false;
        try {
            var s = p.getSkin();
            skin = s.body().texturePath();
            slim = s.model() == PlayerModelType.SLIM;
        } catch (RuntimeException e) {
            // no skin known: the effect draws a neutral figure
        }
        var v = p.getDeltaMovement();
        ItemStack held = p.getMainHandItem();
        return new KillSnapshot(p.getId(), p.getName().getString(), p.getX(), p.getY(), p.getZ(), p.yBodyRot, v.x, v.z, skin, slim,
                held.isEmpty() ? ItemStack.EMPTY : held.copy(), level);
    }

    /** For previews: a neutral figure at a point, facing {@code yaw}, holding {@code held}. */
    public static KillSnapshot neutral(double x, double y, double z, float yaw, ItemStack held, Object level) {
        return new KillSnapshot(-1, "", x, y, z, yaw, 0, 0, null, false, held, level);
    }
}
