/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import dev.cobalmoon.core.landing.LandingGeometry;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

import java.util.function.Consumer;

/**
 * Where a player kill effect draws, with the level's other geometry (depth-tested, so walls hide it like anything else).
 * Positions are camera-relative. Everything is a temporary drawing: no entity, item, particle or explosion of the game
 * is created.
 */
public interface KillCanvas {
    /** The camera's world position (to turn world positions into camera-relative ones). */
    double camX();

    double camY();

    double camZ();

    /** Coloured, translucent quads (soft shapes, boxes, rings). {@code draw} is run once, when the frame is drawn. */
    void quads(Consumer<LandingGeometry.Sink> draw);

    /**
     * The player model with a skin ({@code skin} null: the default, neutral look), placed by {@code placement} (from the
     * model's own space, as vanilla's entity renderer sets it up) and posed by {@code pose} (rotations of its parts,
     * which start from the rest pose). {@code argb} tints and fades it.
     */
    void player(Identifier skin, boolean slim, Matrix4f placement, Consumer<PlayerModel> pose, int light, int argb);

    /** Receives one textured quad: corners (x, y, z each, camera-relative), its texture rectangle, colour and light. */
    interface SpriteSink {
        void quad(float[] xyz, float u0, float v0, float u1, float v1, int argb, int light);
    }

    /**
     * Textured quads with {@code texture}: glowing ({@code true}: full bright whatever the light, for fire, flashes and
     * embers) or lit by the world (they take the given light, for smoke and dust). Both
     * blend by alpha. {@code draw} is run once, when the frame is drawn.
     */
    void sprites(Identifier texture, boolean glowing, Consumer<SpriteSink> draw);

    /** A copy of an item, drawn like a dropped item at {@code placement}. Only a drawing. */
    void item(ItemStack stack, Matrix4f placement, int light);
}
