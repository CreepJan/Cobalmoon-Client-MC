/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Nick Hider: how names and skins appear on your own screen. Your name can be shown as a local alias (in name tags,
 * the tab list and chat, as you choose), other players' name tags can be hidden, and your skin or other players' skins
 * can be drawn as Minecraft's default skins. Players on your exception list are never changed.
 *
 * <p>It only affects your screen: your account name, what others see, messages, ranks, what is sent to the server and
 * sign-in are untouched. Same in 1.21.11 and 26.3.
 */
public final class NickHider extends Module {
    private static NickHider instance;

    final BooleanSetting hideOwn = setting(new BooleanSetting("hide_own", "cobalmoon.nick.hide_own", true));
    final StringSetting alias = setting(new StringSetting("alias", "cobalmoon.nick.alias", "You", 16));
    final BooleanSetting inNametags = setting(new BooleanSetting("in_nametags", "cobalmoon.nick.in_nametags", true));
    final BooleanSetting inTab = setting(new BooleanSetting("in_tab", "cobalmoon.nick.in_tab", true));
    final BooleanSetting inChat = setting(new BooleanSetting("in_chat", "cobalmoon.nick.in_chat", true));
    final BooleanSetting hideOthers = setting(new BooleanSetting("hide_others", "cobalmoon.nick.hide_others", false));
    final BooleanSetting hideOwnSkin = setting(new BooleanSetting("hide_own_skin", "cobalmoon.nick.hide_own_skin", false));
    final BooleanSetting hideOthersSkins = setting(new BooleanSetting("hide_others_skins", "cobalmoon.nick.hide_others_skins", false));
    final StringSetting exceptions = setting(new StringSetting("exceptions", "cobalmoon.nick.exceptions", "", 300));

    public NickHider() {
        super("nick_hider", "cobalmoon.module.nick_hider", "cobalmoon.module.nick_hider.desc", Category.OTHER);
        instance = this;
        hideOwn.onChange(v -> refresh());
        refresh();
    }

    private void refresh() {
        for (Setting<?> s : List.of(alias, inNametags, inTab, inChat)) s.setHidden(!hideOwn.get());
    }

    public static NickHider module() { return instance; }

    public List<List<Setting<?>>> sections() {
        return List.of(List.of(hideOwn, alias, inNametags, inTab, inChat), List.of(hideOthers),
                List.of(hideOwnSkin, hideOthersSkins), List.of(exceptions));
    }

    private static boolean on() {
        NickHider m = instance;
        return m != null && m.isEnabled();
    }

    private static String ownName() {
        var p = Minecraft.getInstance().player;
        return p == null ? null : p.getGameProfile().name();
    }

    /** Whether a name is on the exception list (comma separated, any case). Tested. */
    static boolean excepted(String name, String list) {
        for (String s : list.split(",")) if (!s.isBlank() && s.trim().equalsIgnoreCase(name)) return true;
        return false;
    }

    private boolean isException(String name) { return excepted(name, exceptions.get()); }

    private String aliasText() {
        String a = alias.get().trim();
        return a.isEmpty() ? "You" : a;
    }

    /** Your name replaced by the alias in a text, keeping every style (other text unchanged). */
    public static Component replaceName(Component text, String name, String alias) {
        if (!text.getString().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) return text;
        MutableComponent out = Component.empty();
        List<Object[]> parts = new ArrayList<>();
        text.visit((style, s) -> {
            parts.add(new Object[]{style, s});
            return Optional.empty();
        }, Style.EMPTY);
        for (Object[] p : parts) {
            Style style = (Style) p[0];
            String s = (String) p[1];
            out.append(Component.literal(replaceWord(s, name, alias)).withStyle(style));
        }
        return out;
    }

    /** Whole-word, case-insensitive replacement. Tested. */
    static String replaceWord(String s, String name, String alias) {
        StringBuilder b = new StringBuilder();
        String lower = s.toLowerCase(Locale.ROOT), n = name.toLowerCase(Locale.ROOT);
        int from = 0, i = lower.indexOf(n);
        while (i >= 0) {
            int end = i + n.length();
            boolean before = i == 0 || !isNameChar(s.charAt(i - 1));
            boolean after = end >= s.length() || !isNameChar(s.charAt(end));
            if (before && after) {
                b.append(s, from, i).append(alias);
                from = end;
            }
            i = lower.indexOf(n, i + 1);
        }
        return b.append(s.substring(from)).toString();
    }

    private static boolean isNameChar(char c) { return Character.isLetterOrDigit(c) || c == '_'; }

    // ---- where names show ---------------------------------------------------------------------------------

    /** A name tag: your alias, or hidden for other players (Minecraft decides whether it shows at all). */
    public static Component nameTag(Entity entity, Component tag) {
        if (tag == null || !(entity instanceof Player p)) return tag;
        boolean nick = on(), stream = StreamerMode.active();
        if (!nick && !stream) return tag;
        NickHider m = instance;
        String name = p.getGameProfile().name();
        boolean self = p == Minecraft.getInstance().player;
        if (self && StreamerMode.hidesOwnName()) return replaceName(tag, name, StreamerMode.alias());
        if (!self && StreamerMode.hidesOthersTags()) return null;
        if (!nick || m.isException(name)) return tag;
        if (self) return m.hideOwn.get() && m.inNametags.get() ? replaceName(tag, name, m.aliasText()) : tag;
        return m.hideOthers.get() ? null : tag;
    }

    /** A tab list name. */
    public static Component tabName(Component shown, String name) {
        if (shown == null) return shown;
        String own = ownName();
        boolean self = own != null && own.equalsIgnoreCase(name);
        if (self && StreamerMode.hidesOwnName()) return replaceName(shown, own, StreamerMode.alias());
        if (!self && name != null && StreamerMode.hidesOthersTab()) return Component.literal(StreamerMode.othersText());
        if (!on()) return shown;
        NickHider m = instance;
        if (!m.hideOwn.get() || !m.inTab.get() || !self || m.isException(name)) return shown;
        return replaceName(shown, own, m.aliasText());
    }

    /** A chat line: your name shown as the alias (the message itself is not changed). */
    public static Component chat(Component line) {
        line = StreamerMode.chat(line);
        String own = ownName();
        if (own != null && StreamerMode.hidesOwnName()) return replaceName(line, own, StreamerMode.alias());
        if (!on()) return line;
        NickHider m = instance;
        if (!m.hideOwn.get() || !m.inChat.get() || own == null || m.isException(own)) return line;
        return replaceName(line, own, m.aliasText());
    }

    /** Whether a player's skin is drawn as Minecraft's default skin. */
    public static boolean defaultSkin(Entity e) {
        if (e instanceof Player sp && sp == Minecraft.getInstance().player && StreamerMode.hidesOwnSkin()) return true;
        if (!on() || !(e instanceof Player p)) return false;
        NickHider m = instance;
        if (m.isException(p.getGameProfile().name())) return false;
        return p == Minecraft.getInstance().player ? m.hideOwnSkin.get() : m.hideOthersSkins.get();
    }
}
