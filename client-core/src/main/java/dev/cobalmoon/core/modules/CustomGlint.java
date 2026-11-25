/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.core.glint.GlintPainter;
import dev.cobalmoon.core.glint.GlintPainter.Style;
import dev.cobalmoon.core.glint.GlintRender;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Custom Glint: your own animated enchantment shine on the items held in first person, on any item if you
 * want (not only enchanted ones), separately for each hand. Drawing only: enchantments and item data are
 * never touched, and items on the ground, in the inventory, armour and other players keep vanilla's glint.
 * The version hooks ask {@link #vanillaFoil} and {@link #extraGlint} while drawing a first-person item; with
 * the module off both answer at once with "as vanilla".
 */
public final class CustomGlint extends Module {
    public enum Mode { REPLACE, OVERLAY }

    /** One hand's look. */
    public final class Hand {
        public final InteractionHand hand;
        public final BooleanSetting enabled;
        public final EnumSetting<Style> style;
        public final BooleanSetting gradient;
        public final ColorSetting color, color2;
        public final NumberSetting opacity, intensity, speed, direction, scale;
        final List<Setting<?>> all = new ArrayList<>();

        Hand(InteractionHand hand, String p) {
            this.hand = hand;
            enabled = add(new BooleanSetting(p + "enabled", "cobalmoon.glint.hand_enabled", true));
            style = add(new EnumSetting<>(p + "style", "cobalmoon.glint.style", Style.COBALT,
                    s -> "cobalmoon.glint.style." + s.name().toLowerCase(Locale.ROOT)));
            gradient = add(new BooleanSetting(p + "gradient", "cobalmoon.glint.gradient", true));
            color = add(new ColorSetting(p + "color", "cobalmoon.glint.color", 0xFF3D6BFF));
            color2 = add(new ColorSetting(p + "color2", "cobalmoon.glint.color2", 0xFFA9C1FF));
            opacity = add(new NumberSetting(p + "opacity", "cobalmoon.glint.opacity", 0.85, 0.05, 1, 0.05));
            intensity = add(new NumberSetting(p + "intensity", "cobalmoon.glint.intensity", 1, 0.2, 3, 0.1));
            speed = add(new NumberSetting(p + "speed", "cobalmoon.glint.speed", 1, 0, 5, 0.1));
            direction = add(new NumberSetting(p + "direction", "cobalmoon.glint.direction", 10, 0, 360, 5));
            scale = add(new NumberSetting(p + "scale", "cobalmoon.glint.scale", 1, 0.25, 4, 0.05));
            for (Setting<?> s : all) {
                s.setHidden(true); // drawn by the glint editor, per hand
                s.onChange(v -> GlintRender.markDirty(hand));
            }
        }

        private <S extends Setting<?>> S add(S s) {
            all.add(setting(s));
            return s;
        }

        /** Colours are not used by Vanilla (its own texture) or Prism (the rainbow). */
        public boolean usesColours() { return style.get() != Style.VANILLA && style.get() != Style.PRISM; }

        public List<Setting<?>> settings() { return all; }

        public GlintPainter.Spec spec() {
            return new GlintPainter.Spec(style.get(), gradient.get(), color.get(), color2.get(),
                    opacity.get().floatValue(), intensity.get().floatValue());
        }
    }

    private final EnumSetting<Mode> mode;
    private final BooleanSetting enchantedOnly, allItems, shaderSafe;
    private final Map<SwingAnimations.ItemKind, BooleanSetting> kinds = new EnumMap<>(SwingAnimations.ItemKind.class);
    public final Hand main, off;
    /** Glow Outline: its own settings, separate from the enchantment glint. */
    public final dev.cobalmoon.core.glint.GlowOutline glow;

    private static volatile CustomGlint instance;
    private static long drawn;

    /** How many first-person items got the custom glint so far (lets the game tests see it ran). */
    public static long drawn() { return drawn; }

    public CustomGlint() {
        super("custom_glint", "cobalmoon.module.custom_glint", "cobalmoon.module.custom_glint.desc", Category.VISUAL);
        setting(new InfoSetting("general_title", () -> Tr.of("cobalmoon.attack.general")));
        mode = setting(new EnumSetting<>("mode", "cobalmoon.glint.mode", Mode.REPLACE,
                m -> "cobalmoon.glint.mode." + m.name().toLowerCase(Locale.ROOT)));
        enchantedOnly = setting(new BooleanSetting("enchanted_only", "cobalmoon.glint.enchanted_only", false));
        shaderSafe = setting(new BooleanSetting("shader_safe", "cobalmoon.glint.shader_safe", true));
        setting(new InfoSetting("items_title", () -> Tr.of("cobalmoon.glint.items")));
        allItems = setting(new BooleanSetting("all_items", "cobalmoon.glint.all_items", true));
        for (SwingAnimations.ItemKind k : SwingAnimations.ItemKind.values()) {
            BooleanSetting b = setting(new BooleanSetting("kind_" + k.name().toLowerCase(Locale.ROOT),
                    "cobalmoon.swing.kind." + k.name().toLowerCase(Locale.ROOT), true));
            b.setHidden(true);
            kinds.put(k, b);
        }
        setting(new InfoSetting("pots_title", () -> Tr.of("cobalmoon.glint.pots_title")));
        shinyPots = setting(new BooleanSetting("shiny_pots", "cobalmoon.glint.shiny_pots", false));
        setting(new InfoSetting("pots_info", () -> Tr.of("cobalmoon.glint.pots_info")));
        allItems.onChange(v -> kinds.values().forEach(b -> b.setHidden(v)));
        kinds.values().forEach(b -> b.setHidden(allItems.get()));
        main = new Hand(InteractionHand.MAIN_HAND, "main_");
        off = new Hand(InteractionHand.OFF_HAND, "off_");
        glow = new dev.cobalmoon.core.glint.GlowOutline(new dev.cobalmoon.core.glint.GlowOutline.Registrar() {
            @Override public <S extends Setting<?>> S add(S s) { return setting(s); }
        });
        instance = this;
    }

    public static CustomGlint module() { return instance; }

    /** Shiny Pots: potions get Minecraft's enchantment shine everywhere (inventory, hotbar, hand, ground). */
    private BooleanSetting shinyPots;

    /** Whether a potion is drawn with the shine (only its look; the potion is not changed). */
    public static boolean shinyPot(ItemStack stack) {
        CustomGlint m = instance;
        if (m == null || !m.isEnabled() || m.shinyPots == null || !m.shinyPots.get()) return false;
        return stack.is(net.minecraft.world.item.Items.POTION) || stack.is(net.minecraft.world.item.Items.SPLASH_POTION)
                || stack.is(net.minecraft.world.item.Items.LINGERING_POTION);
    }

    /** True while a shader pack runs and "leave shader packs alone" is on: then nothing of ours is drawn. */
    public boolean blockedByShaders() { return shaderSafe.get() && GlintRender.shaderPackInUse(); }

    public Hand hand(InteractionHand h) { return h == InteractionHand.MAIN_HAND ? main : off; }

    public Mode mode() { return mode.get(); }

    // ---- what to draw ---------------------------------------------------------------------------------

    /** The hand a first-person display context belongs to, or null for any other context. */
    static InteractionHand handOf(ItemDisplayContext ctx, HumanoidArm mainArm) {
        boolean right;
        if (ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND) right = true;
        else if (ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) right = false;
        else return null;
        return right == (mainArm == HumanoidArm.RIGHT) ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
    }

    /** The hand whose custom glint applies to this item draw, or null (then vanilla draws as usual). */
    static Hand active(ItemDisplayContext ctx) {
        CustomGlint m = instance;
        if (m == null || !m.isEnabled()) return null; // the cheap path when the module is off
        if (ctx != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND && ctx != ItemDisplayContext.FIRST_PERSON_LEFT_HAND) return null;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return null;
        if (m.shaderSafe.get() && GlintRender.shaderPackInUse()) return null;
        InteractionHand h = handOf(ctx, p.getMainArm());
        Hand hand = m.hand(h);
        if (!hand.enabled.get()) return null;
        ItemStack stack = p.getItemInHand(h);
        if (h == InteractionHand.MAIN_HAND) stack = ViewModel.drawnMainHand(stack);
        return m.appliesTo(stack, stack.isEmpty() ? null : SwingAnimations.kindOf(stack), !stack.isEmpty() && stack.hasFoil()) ? hand : null;
    }

    /** Whether the glint goes on this item: not empty, enchanted if asked, and of a chosen kind. Tested. */
    boolean appliesTo(ItemStack stack, SwingAnimations.ItemKind kind, boolean hasFoil) {
        if (stack == null || stack.isEmpty() || kind == null) return false;
        if (enchantedOnly.get() && !hasFoil) return false;
        return allItems.get() || kinds.get(kind).get();
    }

    /**
     * The foil vanilla should draw for a first-person item: none when we replace it, unchanged otherwise.
     * {@code foil} is vanilla's FoilType; returns {@code none} to switch vanilla's glint off.
     */
    public static <F> F vanillaFoil(ItemDisplayContext ctx, F foil, F none) {
        Hand h = active(ctx);
        if (h == null || instance.mode.get() != Mode.REPLACE) return foil;
        return none;
    }

    /** The hand whose glint pass to add for this item draw, or null. */
    public static InteractionHand extraGlint(ItemDisplayContext ctx) {
        Hand h = active(ctx);
        if (h == null || !GlintRender.ready(h.hand)) return null;
        drawn++;
        return h.hand;
    }

    @Override
    protected void onEnable() {
        GlintRender.markDirty(InteractionHand.MAIN_HAND);
        GlintRender.markDirty(InteractionHand.OFF_HAND);
    }
}
