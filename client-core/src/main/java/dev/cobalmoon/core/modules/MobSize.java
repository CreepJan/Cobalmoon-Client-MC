/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mob Size: how big entities are drawn on your screen — you, other players and mobs (all of them, or each kind). Only
 * the drawing changes: hitboxes, collisions, reach, targeting, movement, animations and what the server knows are the
 * entity's own. The name tag and the shadow follow the drawn size so indicators stay above the model, and models in
 * menus (inventory, Player Model) keep their normal size so they never spill out of the interface.
 *
 * <p>Same in 1.21.11 and 26.3: the drawn scale is the render state's {@code scale}, which Minecraft fills from the
 * entity and only uses to draw. Server NPCs cannot be told apart from players reliably, so they count as players.
 */
public final class MobSize extends Module {
    public static final double MIN = 0.25, MAX = 2.5;

    private static MobSize instance;

    final BooleanSetting self = setting(new BooleanSetting("self", "cobalmoon.mobsize.self", false));
    final NumberSetting selfScale = setting(new NumberSetting("self_scale", "cobalmoon.mobsize.self_scale", 1, MIN, MAX, 0.05));
    final BooleanSetting others = setting(new BooleanSetting("others", "cobalmoon.mobsize.others", false));
    final NumberSetting othersScale = setting(new NumberSetting("others_scale", "cobalmoon.mobsize.others_scale", 1, MIN, MAX, 0.05));
    final BooleanSetting mobs = setting(new BooleanSetting("mobs", "cobalmoon.mobsize.mobs", true));
    final NumberSetting mobsScale = setting(new NumberSetting("mobs_scale", "cobalmoon.mobsize.mobs_scale", 1, MIN, MAX, 0.05));
    final BooleanSetting perKind = setting(new BooleanSetting("per_kind", "cobalmoon.mobsize.per_kind", false));

    /** One size per kind of mob (those with a spawn egg), shown with "each kind". */
    private final Map<EntityType<?>, NumberSetting> kinds = new LinkedHashMap<>();

    /** Inside Minecraft's inventory model routine (inventory, Player Model): normal size there. */
    private static int inGui;

    public MobSize() {
        super("mob_size", "cobalmoon.module.mob_size", "cobalmoon.module.mob_size.desc", Category.VISUAL);
        instance = this;
        try {
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                if (dev.cobalmoon.core.compat.Platform.spawnEgg(type).isEmpty()) continue; // the kinds of mobs: those with a spawn egg
                var key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                String id = "kind." + key.getNamespace() + "." + key.getPath();
                kinds.put(type, setting(new NumberSetting(id, type.getDescriptionId(), 1, MIN, MAX, 0.05)));
            }
        } catch (Throwable t) {
            kinds.clear(); // no game registries (unit tests): only the general sizes
        }
        for (var s : List.of(self, others, mobs, perKind)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        selfScale.setHidden(!self.get());
        othersScale.setHidden(!others.get());
        mobsScale.setHidden(!mobs.get());
        perKind.setHidden(!mobs.get());
        for (var s : kinds.values()) s.setHidden(!mobs.get() || !perKind.get());
    }

    public static MobSize module() { return instance; }

    /** The panel's sections: players, mobs, each kind. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(self, selfScale, others, othersScale), List.of(mobs, mobsScale, perKind), new ArrayList<>(kinds.values()));
    }

    public float selfScale() { return self.get() ? selfScale.get().floatValue() : 1f; }

    // ---- the size (called while Minecraft fills an entity's render state) --------------------------------

    public static void enterGui() { inGui++; }

    /** Whether Minecraft's inventory model routine (inventory, Player Model) is drawing right now. */
    public static boolean inGui() { return inGui > 0; }

    public static void leaveGui() { inGui = Math.max(0, inGui - 1); }

    /** How much bigger to draw {@code e} (1 = as it is). Never in menus, never outside the limits. */
    public static float factor(LivingEntity e) {
        MobSize m = instance;
        if (m == null || !m.isEnabled() || inGui > 0) return 1f;
        double f;
        if (e instanceof Player) {
            boolean me = e == Minecraft.getInstance().player;
            f = me ? (m.self.get() ? m.selfScale.get() : 1) : (m.others.get() ? m.othersScale.get() : 1);
        } else {
            f = m.mobFactor(e.getType());
        }
        return clamp(f);
    }

    double mobFactor(EntityType<?> type) {
        if (!mobs.get()) return 1;
        double f = mobsScale.get();
        NumberSetting k = perKind.get() ? kinds.get(type) : null;
        return k == null ? f : f * k.get();
    }

    /** Within the limits, so a model never becomes invisible or fills the screen. Tested. */
    static float clamp(double f) {
        if (Double.isNaN(f)) return 1f;
        return (float) Math.max(MIN, Math.min(MAX, f));
    }
}
