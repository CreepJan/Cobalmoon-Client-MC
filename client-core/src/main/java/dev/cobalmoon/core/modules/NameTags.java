/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.ActionSetting;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.NumberSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.compat.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
import java.util.Optional;

/**
 * Name Tags: your own name drawn above your character when you look at yourself in third person, with the font, colour,
 * size and height you choose. Other players' name tags are never touched. The tag faces the camera like Minecraft's,
 * is hidden by walls (it is not drawn through blocks), is never drawn in first person, in menus or with the HUD hidden.
 *
 * <p>LARP Mode (a section of this module, only while it is on) shows another text instead of your name, on your screen
 * only. Nothing is sent anywhere: your account name, sign-in, the name the server knows, chat, the tab list, commands,
 * messages, stats and profiles are untouched, and turning LARP Mode off shows your real name again at once. The text is
 * cleaned (no control or formatting characters) and limited in length. Same in 1.21.11 and 26.3.
 */
public final class NameTags extends Module {
    /** Longest LARP text, in characters. */
    public static final int MAX_LARP = 24;
    /** Full-bright light for the tag, so it is readable at night like Minecraft's own tags. */
    public static final int FULL_BRIGHT = 0xF000F0;

    /** The fonts Cobalmoon already ships (nothing is downloaded). */
    public enum Font {
        MINECRAFT("minecraft", "default"),
        UNIFORM("minecraft", "uniform"),
        INTER("cobalmoon", "ui_regular_10"),
        INTER_BOLD("cobalmoon", "ui_bold_10");

        private final String ns, path;
        private FontDescription description;

        Font(String ns, String path) {
            this.ns = ns;
            this.path = path;
        }

        public FontDescription description() {
            if (description == null) description = new FontDescription.Resource(Identifier.fromNamespaceAndPath(ns, path));
            return description;
        }
    }

    private static NameTags instance;
    /** Set while your own tag is being submitted, so the draw hook makes it opaque without touching other tags. */
    private static boolean drawingOwn;

    final EnumSetting<Font> font = setting(new EnumSetting<>("font", "cobalmoon.nametags.font", Font.MINECRAFT,
            f -> "cobalmoon.nametags.font." + f.name().toLowerCase(java.util.Locale.ROOT)));
    final ColorSetting color = setting(new ColorSetting("color", "cobalmoon.nametags.color", 0xFFFFFFFF));
    final NumberSetting size = setting(new NumberSetting("size", "cobalmoon.nametags.size", 1, 0.5, 3, 0.05));
    final NumberSetting height = setting(new NumberSetting("height", "cobalmoon.nametags.height", 0, -1, 2, 0.05));
    final BooleanSetting larp = setting(new BooleanSetting("larp", "cobalmoon.nametags.larp", false));
    final StringSetting larpName = setting(new StringSetting("larp_name", "cobalmoon.nametags.larp_name", "", MAX_LARP));
    final ActionSetting realName = setting(new ActionSetting("real_name", "cobalmoon.nametags.real_name", () -> larp.set(false)));

    public NameTags() {
        super("name_tags", "cobalmoon.module.name_tags", "cobalmoon.module.name_tags.desc", Category.VISUAL);
        instance = this;
        larpName.onChange(v -> {
            String clean = strip(v);
            if (!clean.equals(v)) larpName.set(clean); // pasted or loaded text: forbidden characters removed at once
        });
        larp.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        larpName.setHidden(!larp.get());
        realName.setHidden(!larp.get());
    }

    public static NameTags module() { return instance; }

    /** The panel's sections: appearance, then LARP Mode. */
    public List<List<Setting<?>>> sections() {
        return List.of(List.of(font, color, size, height), List.of(larp, larpName, realName));
    }

    public BooleanSetting larpSetting() { return larp; }

    // ---- LARP text ------------------------------------------------------------------------------------------

    /** Whether a code point may appear in the LARP text: no control, formatting, private or unassigned characters. */
    private static boolean allowed(int cp) {
        if (cp == '§') return false; // Minecraft's formatting-code sign
        if (Character.isISOControl(cp)) return false;
        int t = Character.getType(cp);
        return t != Character.FORMAT && t != Character.SURROGATE && t != Character.PRIVATE_USE && t != Character.UNASSIGNED
                && t != Character.LINE_SEPARATOR && t != Character.PARAGRAPH_SEPARATOR;
    }

    /** Removes forbidden characters (kept while typing, so spaces are not trimmed yet) and cuts to the limit. Tested. */
    static String strip(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        int[] cps = s.codePoints().toArray();
        for (int i = 0; i < cps.length; i++) {
            if (cps[i] == '§') {
                i++; // a formatting code (§c, §k …): the sign and its letter
                continue;
            }
            if (allowed(cps[i])) b.appendCodePoint(cps[i]);
        }
        String out = b.toString();
        if (out.codePointCount(0, out.length()) > MAX_LARP) out = out.substring(0, out.offsetByCodePoints(0, MAX_LARP));
        return out;
    }

    /** The text shown: cleaned, spaces trimmed and collapsed; empty means "use the real name". Tested. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder();
        strip(s).codePoints().map(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp) ? ' ' : cp).forEach(b::appendCodePoint);
        return b.toString().trim().replaceAll(" {2,}", " ");
    }

    /** The LARP text in use, or null when LARP Mode is off or the text is empty (the real name then). */
    public String larpText() {
        if (!larp.get()) return null;
        String t = clean(larpName.get());
        return t.isEmpty() ? null : t;
    }

    // ---- styling ---------------------------------------------------------------------------------------------

    /** Every part of {@code text} in the chosen colour and font (bold, italic … kept). Tested. */
    static Component restyle(Component text, int rgb, FontDescription font) {
        MutableComponent out = Component.empty();
        text.visit((style, s) -> {
            out.append(Component.literal(s).withStyle(style.withColor(rgb & 0xFFFFFF).withFont(font)));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /** The tag shown for you: the LARP text or Minecraft's tag (your name), in the chosen colour and font. */
    public Component style(Component vanilla) {
        String l = larpText();
        Component base = l != null ? Component.literal(l) : vanilla;
        return restyle(base, color.get(), font.get().description());
    }

    /** The text the panel's preview shows: what would be drawn above you right now. */
    public Component previewText() {
        Minecraft mc = Minecraft.getInstance();
        Component real = mc.player != null ? mc.player.getDisplayName() : Component.literal(mc.getUser().getName());
        return style(real);
    }

    public float scale() { return size.get().floatValue(); }

    // ---- hooks (render thread) --------------------------------------------------------------------------------

    private static boolean on() {
        NameTags m = instance;
        return m != null && m.isEnabled();
    }

    /** Minecraft never shows your own tag; with the module on it does, in third person only. */
    public static boolean showOwn(LivingEntity e) {
        if (!on()) return false;
        Minecraft mc = Minecraft.getInstance();
        return e == mc.player && !e.isInvisible() && !Platform.firstPerson() && !MobSize.inGui() && !Platform.hudHidden();
    }

    /** Whether a render state is your own player's (and the module is on). */
    public static boolean isOwn(EntityRenderState s) {
        if (!on() || !(s instanceof AvatarRenderState a)) return false;
        var p = Minecraft.getInstance().player;
        return p != null && a.id == p.getId();
    }

    public static NameTags get() { return instance; }

    /** Extra height (blocks) above where Minecraft puts the tag. */
    public static double heightOffset() { return instance.height.get(); }

    public static void beginOwn() { drawingOwn = true; }

    public static void endOwn() { drawingOwn = false; }

    /** Whether the tag being added is yours (the draw hook makes its text opaque). */
    public static boolean drawingOwn() { return drawingOwn; }

    /** Vertical gap between the score line and the name (Minecraft's 9 px × 1.15 × 0.025). */
    public static final float SCORE_GAP = 9f * 1.15f * 0.025f;
}
