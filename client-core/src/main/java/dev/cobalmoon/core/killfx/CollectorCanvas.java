/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.killfx;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cobalmoon.core.landing.LandingGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

import java.util.function.Consumer;

/**
 * {@link KillCanvas} on the game's submit collector (the one entities and Target Effects use), in both supported
 * versions: quads go to the translucent debug type, the player model to the translucent entity type with its skin,
 * items through the game's own item model renderer. The player models are baked once (and again after a resource
 * reload); one item render state is reused.
 */
public final class CollectorCanvas implements KillCanvas {
    private static EntityModelSet bakedFrom;
    private static PlayerModel wide, slim;
    private static final ItemStackRenderState ITEM = new ItemStackRenderState();

    private final SubmitNodeCollector collector;
    private final PoseStack pose;
    private final double cx, cy, cz;

    public CollectorCanvas(SubmitNodeCollector collector, PoseStack pose, double camX, double camY, double camZ) {
        this.collector = collector;
        this.pose = pose;
        this.cx = camX;
        this.cy = camY;
        this.cz = camZ;
    }

    @Override public double camX() { return cx; }
    @Override public double camY() { return cy; }
    @Override public double camZ() { return cz; }

    @Override
    public void quads(Consumer<LandingGeometry.Sink> draw) {
        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (entry, vc) -> draw.accept((xyz, c0, c1, c2, c3) -> {
            vc.addVertex(entry, xyz[0], xyz[1], xyz[2]).setColor(c0);
            vc.addVertex(entry, xyz[3], xyz[4], xyz[5]).setColor(c1);
            vc.addVertex(entry, xyz[6], xyz[7], xyz[8]).setColor(c2);
            vc.addVertex(entry, xyz[9], xyz[10], xyz[11]).setColor(c3);
        }));
    }

    @Override
    public void sprites(Identifier texture, boolean glowing, Consumer<SpriteSink> draw) {
        // the text type: alpha-blended, lit by the light given (full bright for glowing ones) and nothing else; entity
        // types would also shade by the facing (dark, muddy fire)
        var type = RenderTypes.text(texture);
        collector.submitCustomGeometry(pose, type, (entry, vc) -> draw.accept((xyz, u0, v0, u1, v1, argb, light) -> {
            // counter-clockwise as seen from the front (the text type hides back faces)
            vc.addVertex(entry, xyz[9], xyz[10], xyz[11]).setColor(argb).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(entry, 0, 1, 0);
            vc.addVertex(entry, xyz[6], xyz[7], xyz[8]).setColor(argb).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(entry, 0, 1, 0);
            vc.addVertex(entry, xyz[3], xyz[4], xyz[5]).setColor(argb).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(entry, 0, 1, 0);
            vc.addVertex(entry, xyz[0], xyz[1], xyz[2]).setColor(argb).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(entry, 0, 1, 0);
        }));
    }

    private static PlayerModel model(boolean slimArms) {
        EntityModelSet set = Minecraft.getInstance().getEntityModels();
        if (set != bakedFrom || wide == null) {
            wide = new PlayerModel(set.bakeLayer(ModelLayers.PLAYER), false);
            slim = new PlayerModel(set.bakeLayer(ModelLayers.PLAYER_SLIM), true);
            bakedFrom = set;
        }
        return slimArms ? slim : wide;
    }

    @Override
    public void player(Identifier skin, boolean slimArms, Matrix4f placement, Consumer<PlayerModel> poseParts, int light, int argb) {
        Identifier tex = skin != null ? skin : DefaultPlayerSkin.getDefaultTexture();
        PlayerModel m = model(skin != null && slimArms);
        pose.pushPose();
        pose.mulPose(placement);
        // the parts are posed inside the callback: it runs later, and the same model may be drawn more than once
        // fully shown: drawn like the game draws players (cut-out), so the outer skin layer sits cleanly on the arms and
        // legs; translucent only while it fades (two see-through layers would fight each other otherwise)
        var type = (argb >>> 24) >= 250 ? dev.cobalmoon.core.compat.Platform.modelRenderType(tex) : RenderTypes.entityTranslucent(tex);
        collector.submitCustomGeometry(pose, type, (entry, vc) -> {
            m.resetPose();
            poseParts.accept(m);
            PoseStack local = new PoseStack();
            local.mulPose(entry.pose());
            m.root().render(local, vc, light, OverlayTexture.NO_OVERLAY, argb);
        });
        pose.popPose();
    }

    @Override
    public void item(ItemStack stack, Matrix4f placement, int light) {
        if (stack == null || stack.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        mc.getItemModelResolver().updateForTopItem(ITEM, stack, ItemDisplayContext.GROUND, mc.level, null, 0);
        pose.pushPose();
        pose.mulPose(placement);
        ITEM.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
    }
}
