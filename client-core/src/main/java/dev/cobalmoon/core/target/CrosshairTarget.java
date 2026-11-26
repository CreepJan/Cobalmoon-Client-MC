/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.target;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;

/**
 * The one target selection shared by Target HUD, Target Ring and Target Effects: the entity Minecraft's own crosshair
 * pick ({@code mc.hitResult}) is on, when it can be a target. The game makes that pick with its usual reach and line
 * of sight, so it is never through walls; nothing here changes it, and nothing is sent anywhere.
 */
public final class CrosshairTarget {
    private CrosshairTarget() {}

    /** Whether an entity can be a target: alive, living, not an armour stand, and not invisible to you. */
    public static boolean eligible(Entity e, Player viewer) {
        return e instanceof LivingEntity living && !(e instanceof ArmorStand) && living.isAlive() && !e.isInvisibleTo(viewer);
    }

    /** The living entity under the crosshair, or null. */
    public static LivingEntity living(Minecraft mc, Player viewer) {
        if (viewer == null || !(mc.hitResult instanceof EntityHitResult hit)) return null;
        Entity e = hit.getEntity();
        return eligible(e, viewer) ? (LivingEntity) e : null;
    }
}
