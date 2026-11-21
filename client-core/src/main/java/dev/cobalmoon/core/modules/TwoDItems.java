/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.Setting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Locale;

/**
 * 2D Items: dropped items drawn as flat sprites facing you, the icon you see in the inventory, instead of a spinning 3D
 * model. Drawing only: the item entity (its box, pick-up, count, physics, what the server knows) and the inventory and
 * hand models are untouched.
 *
 * <p>Same in 1.21.11 and 26.3: the item's model is taken for the inventory ({@code ItemDisplayContext.GUI}) instead of
 * the ground, so textures, transparency, animated textures, enchantment glint, dynamic items (compass, clock) and the
 * resource pack's models are kept. It is drawn where the vanilla item is, as big as the vanilla item, facing the camera
 * so it never vanishes edge-on, and pressed flat so it never reaches further than the 3D model would.
 */
public final class TwoDItems extends Module {
    public enum RenderAs { VANILLA, SPRITE }

    public enum Facing { HORIZONTAL, FULL }

    /** The kinds of dropped items, each with its own switch. */
    public enum Kind { BLOCKS, FLAT, TOOLS, FOOD, SPECIAL }

    private static TwoDItems instance;

    final EnumSetting<RenderAs> renderAs = setting(new EnumSetting<>("render_as", "cobalmoon.items2d.render_as", RenderAs.SPRITE,
            v -> "cobalmoon.items2d.render_as." + v.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting blocks = setting(new BooleanSetting("blocks", "cobalmoon.items2d.blocks", true));
    final BooleanSetting flat = setting(new BooleanSetting("flat", "cobalmoon.items2d.flat", true));
    final BooleanSetting tools = setting(new BooleanSetting("tools", "cobalmoon.items2d.tools", true));
    final BooleanSetting food = setting(new BooleanSetting("food", "cobalmoon.items2d.food", true));
    final BooleanSetting special = setting(new BooleanSetting("special", "cobalmoon.items2d.special", false));
    final EnumSetting<Facing> facing = setting(new EnumSetting<>("facing", "cobalmoon.items2d.facing", Facing.HORIZONTAL,
            v -> "cobalmoon.items2d.facing." + v.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting singleCopy = setting(new BooleanSetting("single_copy", "cobalmoon.items2d.single_copy", false));
    final BooleanSetting bob = setting(new BooleanSetting("bob", "cobalmoon.items2d.bob", true));

    /** How thin the sprite is pressed, as a share of its size: thin enough to look flat, thick enough to keep faces apart. */
    public static final float DEPTH_SCALE = 0.04f;

    /** Carried on the dropped item's render state (a mixin), filled when the state is extracted. */
    public interface State {
        boolean cobalmoon$sprite();

        float cobalmoon$spriteScale();

        void cobalmoon$setSprite(boolean on, float scale);
    }

    public TwoDItems() {
        super("items_2d", "cobalmoon.module.items_2d", "cobalmoon.module.items_2d.desc", Category.VISUAL);
        instance = this;
        renderAs.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        boolean sprite = renderAs.get() == RenderAs.SPRITE;
        for (Setting<?> s : List.of(blocks, flat, tools, food, special, facing, singleCopy, bob)) s.setHidden(!sprite);
    }

    public static TwoDItems module() { return instance; }

    /** The panel's sections: mode, kinds of items, how sprites look. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(renderAs), List.of(blocks, flat, tools, food, special), List.of(facing, singleCopy, bob));
    }

    // ---- which items -------------------------------------------------------------------------------------

    /** The kind of a dropped stack; {@code flatModel} tells a flat sprite from a 3D model. Tested through {@link #kind}. */
    static Kind kind(ItemStack stack, boolean flatModel) {
        if (stack.is(Items.SHIELD) || stack.is(Items.TRIDENT)) return Kind.SPECIAL;
        if (stack.getItem() instanceof BlockItem bi && !flatModel) {
            return bi.getBlock() instanceof EntityBlock ? Kind.SPECIAL : Kind.BLOCKS; // chests, beds, heads, banners…
        }
        if (stack.has(DataComponents.TOOL) || stack.has(DataComponents.WEAPON)) return Kind.TOOLS;
        if (stack.has(DataComponents.FOOD)) return Kind.FOOD;
        return Kind.FLAT;
    }

    private boolean allowed(Kind k) {
        return switch (k) {
            case BLOCKS -> blocks.get();
            case FLAT -> flat.get();
            case TOOLS -> tools.get();
            case FOOD -> food.get();
            case SPECIAL -> special.get();
        };
    }

    /** Whether a dropped item is drawn as a sprite; {@code groundBox} is its vanilla ground model's box. */
    public static boolean applies(Entity entity, ItemStack stack, AABB groundBox) {
        TwoDItems m = instance;
        if (m == null || !m.isEnabled() || m.renderAs.get() != RenderAs.SPRITE) return false;
        if (!(entity instanceof ItemEntity) || stack.isEmpty()) return false;
        return m.allowed(kind(stack, ItemPhysics.isFlat(groundBox)));
    }

    // ---- the pose (pure, tested) ---------------------------------------------------------------------------

    /** The scale that makes the inventory model as big as the ground model (largest side to largest side). Tested. */
    public static float scale(AABB ground, AABB gui) {
        double g = Math.max(ground.getXsize(), ground.getYsize()), u = Math.max(gui.getXsize(), gui.getYsize());
        if (u <= 1e-6 || g <= 1e-6) return 0.5f;
        return (float) (g / u);
    }

    /**
     * The height Minecraft lifts the model by ({@code vanillaY}: the bob plus {@code 1/16 - minY} of the model it holds,
     * which is now the inventory model), redone for the scaled sprite, with or without the bob. Tested.
     */
    public static float lift(float vanillaY, AABB gui, float scale, boolean withBob) {
        float base = (float) -gui.minY + 0.0625f;
        float bobPart = vanillaY - base;
        return (withBob ? bobPart : 0.1f) + (float) -gui.minY * scale + 0.0625f;
    }

    /** The turn that makes the sprite face the camera: about Y only, or fully (like a name tag). */
    public static Quaternionf facing(Quaternionf camera) {
        TwoDItems m = instance;
        if (m != null && m.facing.get() == Facing.FULL) return new Quaternionf(camera);
        Vector3f look = camera.transform(new Vector3f(0, 0, -1));
        return new Quaternionf().rotationY((float) Math.atan2(-look.x, -look.z));
    }

    public static boolean singleCopy() {
        TwoDItems m = instance;
        return m != null && m.singleCopy.get();
    }

    public static boolean bob() {
        TwoDItems m = instance;
        return m == null || m.bob.get();
    }
}
