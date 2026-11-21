/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Shields: the colour of the shield in your hand (first person) tells whether it can block right now. "Active" is a
 * shield you can raise; "inactive" is one the server put on cooldown (an axe hit disables it for a while: the
 * cooldown the server sends, the same one the hotbar shows). Purely visual: when you block, the damage, use times,
 * cooldowns and what is sent to the server are untouched. Lowering the shield stays in "Low Shield".
 *
 * <p>No "blocking fix": no concrete, verifiable blocking bug was found in 1.21.11 or 26.3 to fix, and changing when a
 * shield blocks would change a game mechanic.
 *
 * <p>Same in 1.21.11 and 26.3: the shield model ({@code ShieldSpecialRenderer}) is drawn with a tint colour, which is
 * set only while your own first-person shield is drawn. Banner patterns on a shield keep their colours.
 */
public final class Shields extends Module {
    private static Shields instance;

    final BooleanSetting colors = setting(new BooleanSetting("colors", "cobalmoon.shields.colors", true));
    final ColorSetting activeColor = setting(new ColorSetting("active_color", "cobalmoon.shields.active_color", 0xFF4ADE9B));
    final ColorSetting inactiveColor = setting(new ColorSetting("inactive_color", "cobalmoon.shields.inactive_color", 0xFFFF5A5A));
    final NumberSetting strength = setting(new NumberSetting("strength", "cobalmoon.shields.strength", 0.6, 0.1, 1, 0.05));
    final BooleanSetting animate = setting(new BooleanSetting("animate", "cobalmoon.shields.animate", true));
    final NumberSetting animateTime = setting(new NumberSetting("animate_time", "cobalmoon.shields.animate_time", 0.3, 0.05, 2, 0.05));

    /** Inside the drawing of your own first-person shield. */
    private static boolean drawingOwn;
    private boolean lastInactive;
    private long changedAt;

    public Shields() {
        super("shields", "cobalmoon.module.shields", "cobalmoon.module.shields.desc", Category.VISUAL);
        instance = this;
        for (var s : List.of(colors, animate)) s.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        for (Setting<?> s : List.of(activeColor, inactiveColor, strength, animate)) s.setHidden(!colors.get());
        animateTime.setHidden(!colors.get() || !animate.get());
    }

    public static Shields module() { return instance; }

    /** Called around the drawing of an item in your first-person hand. */
    public static void ownItem(ItemStack stack, boolean begin) {
        drawingOwn = begin && stack != null && stack.is(Items.SHIELD);
    }

    /** Whether your shield is on the cooldown the server sent (disabled by an axe). */
    static boolean inactive() {
        var p = Minecraft.getInstance().player;
        if (p == null) return false;
        ItemStack s = p.getUseItem().is(Items.SHIELD) ? p.getUseItem()
                : p.getOffhandItem().is(Items.SHIELD) ? p.getOffhandItem() : p.getMainHandItem();
        return s.is(Items.SHIELD) && p.getCooldowns().isOnCooldown(s);
    }

    /** The tint the shield model is drawn with: Minecraft's own (white), or the state colour. */
    public static int tint(int vanilla) {
        Shields m = instance;
        if (m == null || !m.isEnabled() || !m.colors.get() || !drawingOwn) return vanilla;
        return m.currentTint(System.nanoTime());
    }

    int currentTint(long now) {
        boolean off = inactive();
        if (off != lastInactive) {
            lastInactive = off;
            changedAt = now;
        }
        float k = 1f;
        if (animate.get() && changedAt != 0) k = Math.min(1f, (now - changedAt) / (float) (animateTime.get() * 1e9));
        int from = off ? activeColor.get() : inactiveColor.get(), to = off ? inactiveColor.get() : activeColor.get();
        return mixWithWhite(lerp(from, to, k), strength.get().floatValue());
    }

    /** Blends two colours (k 0..1). Tested. */
    static int lerp(int a, int b, float k) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * k);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * k);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * k);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    /** The tint for a colour at a strength: white (no change) at 0, the full colour at 1, so the texture stays readable. Tested. */
    static int mixWithWhite(int c, float strength) {
        return lerp(0xFFFFFFFF, c, strength);
    }

    /** The panel's sections. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(colors, activeColor, inactiveColor, strength, animate, animateTime));
    }

    /** For the panel preview: the colour now. */
    public int previewColor(boolean inactive) {
        return mixWithWhite(inactive ? inactiveColor.get() : activeColor.get(), strength.get().floatValue());
    }
}
