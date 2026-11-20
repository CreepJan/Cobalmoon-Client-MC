/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.render.TooltipPicture;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Food Saturation: hunger and saturation a food gives, in its tooltip, read from the item's own food data
 * ({@code minecraft:food}: nutrition and saturation; {@code minecraft:consumable}: effects). The same components and
 * fields exist in 1.21.11 and 26.3. Nothing about eating, hunger or health changes.
 *
 * <p>The optional health estimate only uses what can be worked out from the item: Regeneration and Instant Health
 * that the food always gives (chance 100%); with "natural regeneration" it adds what the saturation gained could
 * heal while the hunger bar is full (6 exhaustion per half heart = 1.5 saturation). Both depend on your state and the
 * world's rules (natural regeneration can be off), so they are shown as estimates.
 */
public final class FoodSaturation extends Module {
    public enum Style { BACKGROUND, BRACKETS, TEXT }

    private static FoodSaturation instance;

    final BooleanSetting hunger = setting(new BooleanSetting("hunger", "cobalmoon.food.hunger", true));
    final BooleanSetting saturation = setting(new BooleanSetting("saturation", "cobalmoon.food.saturation", true));
    final BooleanSetting health = setting(new BooleanSetting("health", "cobalmoon.food.health", false));
    final BooleanSetting natural = setting(new BooleanSetting("natural", "cobalmoon.food.natural", false));
    final EnumSetting<Style> style = setting(new EnumSetting<>("style", "cobalmoon.food.style", Style.BACKGROUND,
            v -> "cobalmoon.food.style." + v.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting dynamic = setting(new BooleanSetting("dynamic", "cobalmoon.food.dynamic", false));
    final NumberSetting width = setting(new NumberSetting("width", "cobalmoon.food.width", 9, 7, 16, 1));
    final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.food.height", 9, 7, 16, 1));
    final NumberSetting spacing = setting(new NumberSetting("spacing", "cobalmoon.food.spacing", 1, 0, 6, 1));
    final BooleanSetting border = setting(new BooleanSetting("border", "cobalmoon.food.border", true));
    final ColorSetting borderColor = setting(new ColorSetting("border_color", "cobalmoon.food.border_color", 0xFF5B86FF));
    final ColorSetting background = setting(new ColorSetting("background", "cobalmoon.food.background", 0x803D6BFF));

    public FoodSaturation() {
        super("food_saturation", "cobalmoon.module.food_saturation", "cobalmoon.module.food_saturation.desc", Category.HUD);
        instance = this;
        style.onChange(v -> refresh());
        border.onChange(v -> refresh());
        health.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        boolean graphic = style.get() != Style.TEXT;
        for (var s : new dev.cobalmoon.api.setting.Setting<?>[]{width, height, spacing}) s.setHidden(!graphic);
        boolean box = style.get() == Style.BACKGROUND;
        dynamic.setHidden(!box);
        background.setHidden(!box);
        border.setHidden(!graphic);
        borderColor.setHidden(!graphic || !border.get());
        natural.setHidden(!health.get());
    }

    public static FoodSaturation module() { return instance; }

    // ---- values (tested) ------------------------------------------------------------------------------

    /** Health from effects the food always gives: Regeneration heals 1 every (50 >> level) ticks, Instant Health 4 << level. */
    static float effectHealth(List<MobEffectInstance> effects) {
        float hp = 0;
        for (MobEffectInstance e : effects) {
            if (e.getEffect().equals(MobEffects.REGENERATION)) {
                int interval = Math.max(1, 50 >> e.getAmplifier());
                hp += e.getDuration() / interval;
            } else if (e.getEffect().equals(MobEffects.INSTANT_HEALTH)) {
                hp += 4 << e.getAmplifier();
            }
        }
        return hp;
    }

    /** Health that saturation can pay for while the hunger bar is full: 1.5 saturation (6 exhaustion) per point. */
    static float naturalHealth(float saturationGain) {
        return saturationGain / 1.5f;
    }

    /** What a food item gives, from its components; null for items that are not food. */
    public record Info(int nutrition, float saturation, float effectHp, boolean uncertainEffects) {}

    public static Info info(ItemStack stack) {
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null) return null;
        List<MobEffectInstance> sure = new ArrayList<>();
        boolean uncertain = false;
        Consumable c = stack.get(DataComponents.CONSUMABLE);
        if (c != null) {
            for (ConsumeEffect e : c.onConsumeEffects()) {
                if (e instanceof ApplyStatusEffectsConsumeEffect a) {
                    if (a.probability() >= 1f) sure.addAll(a.effects());
                    else uncertain = true;
                }
            }
        }
        return new Info(food.nutrition(), food.saturation(), effectHealth(sure), uncertain);
    }

    // ---- tooltip ----------------------------------------------------------------------------------------

    public static Optional<TooltipComponent> preview(ItemStack stack) {
        FoodSaturation m = instance;
        if (m == null || !m.isEnabled() || stack.isEmpty()) return Optional.empty();
        Info info = info(stack);
        if (info == null || (!m.hunger.get() && !m.saturation.get() && !m.health.get())) return Optional.empty();
        return Optional.of(m.new Picture(info));
    }

    /** "2.4" / "2" for display. */
    static String num(float v) {
        return Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** Text of the lines shown (also used for the text-only style). */
    List<String[]> lines(Info info) {
        List<String[]> out = new ArrayList<>();
        if (hunger.get()) out.add(new String[]{"hunger", Tr.of("cobalmoon.food.line.hunger", num(info.nutrition()))});
        if (saturation.get()) out.add(new String[]{"saturation", Tr.of("cobalmoon.food.line.saturation", num(info.saturation()))});
        if (health.get()) {
            float hp = info.effectHp() + (natural.get() ? naturalHealth(info.saturation()) : 0);
            if (hp > 0) out.add(new String[]{"health", Tr.of("cobalmoon.food.line.health", num(hp / 2f))});
            if (info.uncertainEffects()) out.add(new String[]{"note", Tr.of("cobalmoon.food.line.chance")});
        }
        return out;
    }

    /** Number of icons for a value: one per 2 points, a half icon for an odd point. */
    static int icons(float value) {
        return (int) Math.ceil(value / 2f);
    }

    final class Picture implements TooltipPicture {
        private final Info info;

        Picture(Info info) { this.info = info; }

        private int rowHeight() {
            return style.get() == Style.TEXT ? 10 : Math.max(10, height.intValue() + 2);
        }

        @Override
        public int[] size(int screenHeight) {
            var font = net.minecraft.client.Minecraft.getInstance().font;
            List<String[]> lines = lines(info);
            int w = 0;
            for (String[] l : lines) w = Math.max(w, rowWidth(l[0]) + font.width(l[1]));
            return new int[]{w, lines.size() * rowHeight() + 2};
        }

        private int rowWidth(String kind) {
            if (style.get() == Style.TEXT || kind.equals("note") || kind.equals("health")) return 0;
            int n = Math.min(10, icons(kind.equals("hunger") ? info.nutrition() : info.saturation()));
            if (n == 0) return 0;
            int step = width.intValue() + spacing.intValue();
            int w = n * step + 3;
            return style.get() == Style.BRACKETS ? w + 6 : w;
        }

        @Override
        public void draw(GuiCanvas c, int x, int y, int screenHeight) {
            int ry = y + 2;
            for (String[] l : lines(info)) {
                int tx = x;
                if (rowWidth(l[0]) > 0) {
                    boolean hungerRow = l[0].equals("hunger");
                    float value = hungerRow ? info.nutrition() : info.saturation();
                    tx = drawIcons(c, x, ry, value, hungerRow);
                }
                int color = l[0].equals("note") ? 0xFF8291B8 : l[0].equals("hunger") ? 0xFFF2C38B : l[0].equals("saturation") ? 0xFFFFE066 : 0xFFFF8A94;
                c.text(l[1], tx, ry + (rowHeight() - 9) / 2, color, true);
                ry += rowHeight();
            }
        }

        private int drawIcons(GuiCanvas c, int x, int y, float value, boolean hungerRow) {
            int n = Math.min(10, icons(value));
            int w = width.intValue(), h = height.intValue(), step = w + spacing.intValue();
            int ox = x + (style.get() == Style.BRACKETS ? 3 : 0);
            if (style.get() == Style.BRACKETS) {
                int b = border.get() ? borderColor.get() : 0xFFAFBCDD;
                int bx2 = ox + n * step + 1;
                c.fill(x, y, x + 1, y + h, b);
                c.fill(x, y, x + 3, y + 1, b);
                c.fill(x, y + h - 1, x + 3, y + h, b);
                c.fill(bx2, y, bx2 + 1, y + h, b);
                c.fill(bx2 - 2, y, bx2 + 1, y + 1, b);
                c.fill(bx2 - 2, y + h - 1, bx2 + 1, y + h, b);
            }
            for (int i = 0; i < n; i++) {
                int ix = ox + i * step;
                boolean half = i == n - 1 && value - i * 2 < 1.5f;
                if (style.get() == Style.BACKGROUND) {
                    int bg = background.get();
                    if (dynamic.get()) bg = dynamicColor(value, bg);
                    c.fill(ix, y, ix + w, y + h, bg);
                    if (border.get()) outline(c, ix, y, w, h, borderColor.get());
                }
                icon(c, ix, y, w, h, hungerRow, half);
            }
            return ox + n * step + (style.get() == Style.BRACKETS ? 5 : 3);
        }
    }

    /** Background tinted by how much the food gives: pale for little, full colour for a lot. */
    static int dynamicColor(float value, int base) {
        float t = Math.max(0.25f, Math.min(1f, value / 12f));
        int a = Math.round(((base >>> 24) & 0xFF) * t);
        return (a << 24) | (base & 0xFFFFFF);
    }

    private static void outline(GuiCanvas c, int x, int y, int w, int h, int col) {
        c.fill(x, y, x + w, y + 1, col);
        c.fill(x, y + h - 1, x + w, y + h, col);
        c.fill(x, y + 1, x + 1, y + h - 1, col);
        c.fill(x + w - 1, y + 1, x + w, y + h - 1, col);
    }

    /** A drumstick drawn with fills (hunger: meat colours; saturation: a golden outline), half when {@code half}. */
    private static void icon(GuiCanvas c, int x, int y, int w, int h, boolean hungerRow, boolean half) {
        int s = Math.max(1, Math.min(w, h) / 7);
        int cx = x + (w - 7 * s) / 2, cy = y + (h - 7 * s) / 2;
        String[] art = {
                "...MMM.",
                "..MMMMM",
                "..MMMMM",
                "...MMM.",
                "..B....",
                ".B.....",
                "BB....."};
        int meat = hungerRow ? 0xFFC4703A : 0xFFFFD34D, bone = hungerRow ? 0xFFF4EAD8 : 0xFFFFF3B0;
        for (int r = 0; r < 7; r++) {
            for (int col = 0; col < 7; col++) {
                char ch = art[r].charAt(col);
                if (ch == '.') continue;
                if (half && col >= 4) continue;
                int color = ch == 'M' ? meat : bone;
                if (!hungerRow && ch == 'M' && r > 0 && r < 3 && col > 2 && col < 6) color = 0x00000000; // hollow: saturation
                if ((color >>> 24) == 0) continue;
                c.fill(cx + col * s, cy + r * s, cx + (col + 1) * s, cy + (r + 1) * s, color);
            }
        }
    }

    /** A sample food for the panel's preview: a golden apple's real values. */
    public TooltipPicture sample() {
        return new Picture(new Info(4, 9.6f, 4, false));
    }
}
