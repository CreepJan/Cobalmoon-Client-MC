/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * FOV Changer: how much the view widens or narrows with your state. Minecraft changes it when you fly, sprint, have
 * speed or slowness, or draw a bow, all scaled by one "FOV Effects" option; here each state has its own strength (or
 * none at all with "static FOV"), and the change can be eased in over a chosen time. The base FOV stays Minecraft's
 * "FOV" option, and the spyglass keeps its zoom.
 *
 * <p>Only the drawn view changes: sensitivity, reach, hitboxes, aiming and movement are untouched. Same in 1.21.11 and
 * 26.3 ({@code AbstractClientPlayer.getFieldOfViewModifier}); several states multiply together, as in Minecraft.
 */
public final class FovChanger extends Module {
    private static FovChanger instance;

    final BooleanSetting staticFov = setting(new BooleanSetting("static", "cobalmoon.fov.static", false));
    final BooleanSetting sprinting = setting(new BooleanSetting("sprinting", "cobalmoon.fov.sprinting", true));
    final NumberSetting sprintingStrength = setting(new NumberSetting("sprinting_strength", "cobalmoon.fov.strength", 1, 0, 2, 0.05));
    final BooleanSetting flying = setting(new BooleanSetting("flying", "cobalmoon.fov.flying", true));
    final NumberSetting flyingStrength = setting(new NumberSetting("flying_strength", "cobalmoon.fov.strength", 1, 0, 2, 0.05));
    final BooleanSetting effects = setting(new BooleanSetting("effects", "cobalmoon.fov.effects", true));
    final NumberSetting effectsStrength = setting(new NumberSetting("effects_strength", "cobalmoon.fov.strength", 1, 0, 2, 0.05));
    final BooleanSetting aiming = setting(new BooleanSetting("aiming", "cobalmoon.fov.aiming", true));
    final NumberSetting aimingStrength = setting(new NumberSetting("aiming_strength", "cobalmoon.fov.strength", 1, 0, 2, 0.05));
    final BooleanSetting smooth = setting(new BooleanSetting("smooth", "cobalmoon.fov.smooth", true));
    final NumberSetting smoothTime = setting(new NumberSetting("smooth_time", "cobalmoon.fov.smooth_time", 0.1, 0.05, 1, 0.05));

    /** What is applying now, for the panel. */
    private volatile List<String> active = List.of();

    public FovChanger() {
        super("fov_changer", "cobalmoon.module.fov_changer", "cobalmoon.module.fov_changer.desc", Category.VISUAL);
        instance = this;
        for (var s : List.of(staticFov, sprinting, flying, effects, aiming, smooth)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        boolean dyn = !staticFov.get();
        for (Setting<?> s : List.of(sprinting, flying, effects, aiming, smooth)) s.setHidden(!dyn);
        sprintingStrength.setHidden(!dyn || !sprinting.get());
        flyingStrength.setHidden(!dyn || !flying.get());
        effectsStrength.setHidden(!dyn || !effects.get());
        aimingStrength.setHidden(!dyn || !aiming.get());
        smoothTime.setHidden(!dyn || !smooth.get());
    }

    public static FovChanger module() { return instance; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(staticFov), List.of(sprinting, sprintingStrength, flying, flyingStrength, effects, effectsStrength,
                aiming, aimingStrength), List.of(smooth, smoothTime));
    }

    public List<String> active() { return active; }

    private static boolean on() {
        FovChanger m = instance;
        return m != null && m.isEnabled();
    }

    /** The FOV multiplier for the player (Minecraft's, or this module's when it is on). */
    public static float modifier(AbstractClientPlayer p, float vanilla) {
        if (!on()) return vanilla;
        return instance.compute(p, vanilla);
    }

    float compute(AbstractClientPlayer p, float vanilla) {
        List<String> now = new ArrayList<>();
        if (p.isScoping()) {
            active = List.of(Tr.of("cobalmoon.fov.state.spyglass"));
            return vanilla; // the spyglass zoom stays Minecraft's
        }
        if (staticFov.get()) {
            active = List.of(Tr.of("cobalmoon.fov.state.static"));
            return 1f;
        }
        float f = 1f;
        if (flying.get() && p.getAbilities().flying) {
            f *= 1 + 0.1f * flyingStrength.get().floatValue();
            now.add(Tr.of("cobalmoon.fov.flying"));
        }
        float walk = p.getAbilities().getWalkingSpeed();
        float ratio = walk > 0 ? (float) p.getAttributeValue(Attributes.MOVEMENT_SPEED) / walk : 1f;
        float sprintPart = p.isSprinting() ? 1.3f : 1f;
        float effectRatio = ratio / sprintPart;
        if (sprinting.get() && p.isSprinting()) {
            f *= 1 + 0.15f * sprintingStrength.get().floatValue();
            now.add(Tr.of("cobalmoon.fov.sprinting"));
        }
        if (effects.get() && Math.abs(effectRatio - 1f) > 0.01f) {
            f *= 1 + ((effectRatio + 1) / 2 - 1) * effectsStrength.get().floatValue();
            now.add(Tr.of("cobalmoon.fov.effects"));
        }
        if (aiming.get() && p.isUsingItem() && p.getUseItem().is(Items.BOW)) {
            float pull = Math.min(p.getTicksUsingItem() / 20f, 1f);
            f *= 1 - pull * pull * 0.15f * aimingStrength.get().floatValue();
            now.add(Tr.of("cobalmoon.fov.aiming"));
        }
        active = now;
        return clamp(f);
    }

    /** Within Minecraft's own limits for the multiplier. Tested. */
    static float clamp(float f) {
        if (Float.isNaN(f)) return 1f;
        return Math.max(0.1f, Math.min(1.5f, f));
    }

    /** How much of the way to the new FOV is covered each tick (Minecraft: 0.5). Tested. */
    public static float smoothing(float vanilla) {
        if (!on() || instance.staticFov.get()) return vanilla;
        if (!instance.smooth.get()) return 1f;
        return smoothingFor(instance.smoothTime.get());
    }

    static float smoothingFor(double seconds) {
        return (float) Math.min(1.0, 1.0 - Math.exp(-0.05 / Math.max(0.01, seconds)));
    }
}
