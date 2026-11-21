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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Cosmetics: how the cosmetics that really exist are drawn on your screen. Cobalmoon has no cosmetics of its own (no
 * wings, hats, pets or auras), so these are Minecraft's: capes (from the player's account) and armour trims. Hiding
 * one only stops drawing it for you; nobody's equipment, items or account changes, and nothing is unlocked.
 *
 * <p>Same in 1.21.11 and 26.3: capes are switched and their swing scaled on the player's render state
 * ({@code showCape}, {@code capeFlap/Lean}); trims are skipped where the armour layer reads them. Player Model shows
 * your own model with the same rules; capes are only seen in third person, as in Minecraft.
 */
public final class Cosmetics extends Module {
    private static Cosmetics instance;

    final BooleanSetting ownCape = setting(new BooleanSetting("own_cape", "cobalmoon.cosmetics.own_cape", true));
    final BooleanSetting othersCapes = setting(new BooleanSetting("others_capes", "cobalmoon.cosmetics.others_capes", true));
    final NumberSetting capeMotion = setting(new NumberSetting("cape_motion", "cobalmoon.cosmetics.cape_motion", 1, 0, 2, 0.05));
    final BooleanSetting hideUnderArmor = setting(new BooleanSetting("hide_under_armor", "cobalmoon.cosmetics.hide_under_armor", false));
    final BooleanSetting trims = setting(new BooleanSetting("trims", "cobalmoon.cosmetics.trims", true));

    public Cosmetics() {
        super("cosmetics", "cobalmoon.module.cosmetics", "cobalmoon.module.cosmetics.desc", Category.VISUAL);
        instance = this;
    }

    public static Cosmetics module() { return instance; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(ownCape, othersCapes, capeMotion, hideUnderArmor), List.of(trims));
    }

    private static boolean on() {
        Cosmetics m = instance;
        return m != null && m.isEnabled();
    }

    /** Whether a player's cape is drawn (Minecraft's own decision first). */
    public static boolean showCape(LivingEntity e, boolean vanilla) {
        if (!vanilla || !on()) return vanilla;
        Cosmetics m = instance;
        boolean self = e == Minecraft.getInstance().player;
        if (self ? !m.ownCape.get() : !m.othersCapes.get()) return false;
        if (m.hideUnderArmor.get()) {
            var chest = e.getItemBySlot(EquipmentSlot.CHEST);
            if (!chest.isEmpty() && !chest.is(Items.ELYTRA)) return false;
        }
        return true;
    }

    /** How much the cape swings (1 = Minecraft). */
    public static float capeMotion() {
        return on() ? instance.capeMotion.get().floatValue() : 1f;
    }

    /** Whether armour trims are drawn. */
    public static boolean trims() {
        return !on() || instance.trims.get();
    }
}
