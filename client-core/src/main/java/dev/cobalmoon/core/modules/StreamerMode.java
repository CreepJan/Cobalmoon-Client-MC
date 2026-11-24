/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.api.setting.Setting;
import dev.cobalmoon.api.setting.StringSetting;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Streamer Mode: one switch that hides what you would not want on a stream — your coordinates (the coordinates HUD,
 * the F3 screen, Waila and waypoints), the server you are on (Server Address, the menu and the address in chat) and
 * names (yours as an alias everywhere, other players' name tags and tab names if you like, your account in the menu).
 * It works on top of Nick Hider and Server Address, whatever their own settings are.
 *
 * <p>It can switch itself on only while a streaming program (OBS, Streamlabs…) is open: the list of running programs
 * is read on this computer every few seconds and nothing is sent anywhere. Only your screen changes; the server, other
 * players and your account are untouched.
 */
public final class StreamerMode extends Module {
    public enum When { ALWAYS, WHILE_STREAMING }

    public enum Coords { MASK, HIDE }

    public enum ServerShow { NAME, CUSTOM, NOTHING }

    public enum Indicator { NONE, DOT, BADGE }

    private static volatile StreamerMode instance;

    // activation
    final EnumSetting<When> when = setting(new EnumSetting<>("when", "cobalmoon.streamer.when", When.ALWAYS,
            v -> "cobalmoon.streamer.when." + v.name().toLowerCase(Locale.ROOT)));
    final StringSetting apps = setting(new StringSetting("apps", "cobalmoon.streamer.apps",
            "obs64, obs32, obs, streamlabs obs, streamlabs, xsplit.core, twitchstudio, prismlivestudio, vmix64", 300));
    final EnumSetting<Indicator> indicator = setting(new EnumSetting<>("indicator", "cobalmoon.streamer.indicator", Indicator.DOT,
            v -> "cobalmoon.streamer.indicator." + v.name().toLowerCase(Locale.ROOT)));
    final ColorSetting indicatorColor = setting(new ColorSetting("indicator_color", "cobalmoon.streamer.indicator_color", 0xFFFF4D6D));
    // coordinates
    final BooleanSetting hideCoords = setting(new BooleanSetting("hide_coords", "cobalmoon.streamer.hide_coords", true));
    final EnumSetting<Coords> coordsStyle = setting(new EnumSetting<>("coords_style", "cobalmoon.streamer.coords_style", Coords.MASK,
            v -> "cobalmoon.streamer.coords_style." + v.name().toLowerCase(Locale.ROOT)));
    final StringSetting mask = setting(new StringSetting("mask", "cobalmoon.streamer.mask", "•••", 12));
    final BooleanSetting hideF3 = setting(new BooleanSetting("hide_f3", "cobalmoon.streamer.hide_f3", true));
    final BooleanSetting hideWaila = setting(new BooleanSetting("hide_waila", "cobalmoon.streamer.hide_waila", true));
    final BooleanSetting hideWaypoints = setting(new BooleanSetting("hide_waypoints", "cobalmoon.streamer.hide_waypoints", true));
    // server
    final BooleanSetting hideServer = setting(new BooleanSetting("hide_server", "cobalmoon.streamer.hide_server", true));
    final EnumSetting<ServerShow> serverShow = setting(new EnumSetting<>("server_show", "cobalmoon.streamer.server_show", ServerShow.NAME,
            v -> "cobalmoon.streamer.server_show." + v.name().toLowerCase(Locale.ROOT)));
    final StringSetting serverText = setting(new StringSetting("server_text", "cobalmoon.streamer.server_text", "Server", 32));
    final BooleanSetting maskChatAddress = setting(new BooleanSetting("mask_chat_address", "cobalmoon.streamer.mask_chat_address", true));
    // names
    final BooleanSetting hideOwn = setting(new BooleanSetting("hide_own", "cobalmoon.streamer.hide_own", true));
    final StringSetting alias = setting(new StringSetting("alias", "cobalmoon.streamer.alias", "Player", 16));
    final BooleanSetting hideOthersTags = setting(new BooleanSetting("hide_others_tags", "cobalmoon.streamer.hide_others_tags", false));
    final BooleanSetting hideOthersTab = setting(new BooleanSetting("hide_others_tab", "cobalmoon.streamer.hide_others_tab", false));
    final StringSetting othersText = setting(new StringSetting("others_text", "cobalmoon.streamer.others_text", "Player", 16));
    final BooleanSetting hideAccount = setting(new BooleanSetting("hide_account", "cobalmoon.streamer.hide_account", true));
    final BooleanSetting hideOwnSkin = setting(new BooleanSetting("hide_own_skin", "cobalmoon.streamer.hide_own_skin", false));

    private volatile boolean streaming;
    private ScheduledExecutorService watcher;
    private ScheduledFuture<?> watch;

    public StreamerMode() {
        super("streamer_mode", "cobalmoon.module.streamer_mode", "cobalmoon.module.streamer_mode.desc", Category.OTHER);
        instance = this;
        for (Setting<?> s : List.of(when, indicator, hideCoords, coordsStyle, hideServer, serverShow, hideOwn, hideOthersTab)) {
            s.onChange(v -> refresh());
        }
        when.onChange(v -> rewatch());
        refresh();
        hud(new Badge(new HudLayout(Anchor.TOP_RIGHT, 4, 4)));
    }

    private void refresh() {
        apps.setHidden(when.get() != When.WHILE_STREAMING);
        indicatorColor.setHidden(indicator.get() == Indicator.NONE);
        coordsStyle.setHidden(!hideCoords.get());
        mask.setHidden(!hideCoords.get() || coordsStyle.get() != Coords.MASK);
        serverShow.setHidden(!hideServer.get());
        maskChatAddress.setHidden(!hideServer.get());
        serverText.setHidden(!hideServer.get() || serverShow.get() != ServerShow.CUSTOM);
        alias.setHidden(!hideOwn.get());
        othersText.setHidden(!hideOthersTab.get());
    }

    public static StreamerMode module() { return instance; }

    public List<List<Setting<?>>> sections() {
        refresh();
        return List.of(List.of(when, apps, indicator, indicatorColor),
                List.of(hideCoords, coordsStyle, mask, hideF3, hideWaila, hideWaypoints),
                List.of(hideServer, serverShow, serverText, maskChatAddress),
                List.of(hideOwn, alias, hideOwnSkin, hideOthersTags, hideOthersTab, othersText, hideAccount));
    }

    // ---- activation -------------------------------------------------------------------------------------------

    @Override
    protected void onEnable() { rewatch(); }

    @Override
    protected void onDisable() {
        if (watch != null) watch.cancel(false);
        watch = null;
        streaming = false;
    }

    private void rewatch() {
        if (watch != null) watch.cancel(false);
        watch = null;
        if (!isEnabled() || when.get() != When.WHILE_STREAMING) return;
        if (watcher == null) {
            watcher = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "Cobalmoon streamer watch");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        watch = watcher.scheduleWithFixedDelay(this::look, 0, 4, TimeUnit.SECONDS);
    }

    /** Looks at this computer's running programs for a streaming program. */
    private void look() {
        try {
            List<String> list = appList(apps.get());
            streaming = ProcessHandle.allProcesses().anyMatch(ph -> ph.info().command().map(c -> isApp(c, list)).orElse(false));
        } catch (RuntimeException e) {
            streaming = false; // not allowed to list programs: treated as not streaming
        }
    }

    /** The program names of the setting, lower case, without ".exe". Tested. */
    static List<String> appList(String text) {
        List<String> out = new ArrayList<>();
        for (String s : text.split(",")) {
            String n = s.trim().toLowerCase(Locale.ROOT);
            if (n.endsWith(".exe")) n = n.substring(0, n.length() - 4);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    /** Whether a program's path is one of the names (its file name, any case, with or without ".exe"). Tested. */
    static boolean isApp(String command, List<String> names) {
        String f = command.replace('\\', '/');
        f = f.substring(f.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (f.endsWith(".exe")) f = f.substring(0, f.length() - 4);
        return names.contains(f);
    }

    /** Whether Streamer Mode is hiding things right now. */
    public static boolean active() {
        StreamerMode m = instance;
        return m != null && m.isEnabled() && (m.when.get() == When.ALWAYS || m.streaming);
    }

    /** For the panel: on, waiting for a streaming program, or off. */
    public String status() {
        if (!isEnabled()) return Tr.of("cobalmoon.streamer.status.off");
        if (when.get() == When.ALWAYS || streaming) return Tr.of("cobalmoon.streamer.status.on");
        return Tr.of("cobalmoon.streamer.status.waiting");
    }

    // ---- coordinates ------------------------------------------------------------------------------------------

    public static boolean coordsHidden() { return active() && instance.hideCoords.get(); }

    /** The coordinates HUD shows nothing at all. */
    public static boolean hideCoordsElement() { return coordsHidden() && instance.coordsStyle.get() == Coords.HIDE; }

    public static String maskText() {
        String s = instance == null ? "" : instance.mask.get().trim();
        return s.isEmpty() ? "•••" : s;
    }

    public static boolean hidesWailaCoords() { return coordsHidden() && instance.hideWaila.get(); }

    public static boolean hidesWaypointCoords() { return coordsHidden() && instance.hideWaypoints.get(); }

    /** An F3 line with its position values masked (block, chunk, target…); other lines unchanged. */
    public static String f3Line(String line) {
        if (line == null || !coordsHidden() || !instance.hideF3.get()) return line;
        return maskF3(line, maskText());
    }

    private static final String[] F3_POSITION = {"xyz", "block", "chunk", "targeted block", "targeted fluid",
            "looking at block", "looking at fluid", "looking at liquid", "chunk-relative"};

    /** Masks the value of a position line ("XYZ: 1 2 3" → "XYZ: •••"). Tested. */
    static String maskF3(String line, String mask) {
        String l = line.toLowerCase(Locale.ROOT).trim();
        for (String p : F3_POSITION) {
            if (l.startsWith(p) && line.indexOf(':') > 0 && line.chars().anyMatch(Character::isDigit)) {
                return line.substring(0, line.indexOf(':') + 1) + " " + mask;
            }
        }
        return line;
    }

    // ---- server -----------------------------------------------------------------------------------------------

    private static boolean hidesServer() { return active() && instance.hideServer.get(); }

    /**
     * What Server Address shows for a server instead of {@code shown}: the list name (when it is not itself the
     * address), your own text, or nothing (null). Unchanged when not hiding.
     */
    public static String serverLabel(String shown, ServerData d) {
        if (!hidesServer() || d == null) return shown;
        return serverLabel(instance.serverShow.get(), d.name, d.ip, instance.serverText.get());
    }

    /** Tested. */
    static String serverLabel(ServerShow show, String name, String ip, String custom) {
        String text = custom == null || custom.isBlank() ? "Server" : custom.trim();
        return switch (show) {
            case NOTHING -> null;
            case CUSTOM -> text;
            case NAME -> name == null || name.isBlank() || looksLikeAddress(name, ip) ? text : name;
        };
    }

    /** Whether a list name gives the address away (it is, or contains, the address or its host). Tested. */
    static boolean looksLikeAddress(String name, String ip) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        if (ip != null && !ip.isBlank()) {
            String a = ip.toLowerCase(Locale.ROOT).trim(), host = a.contains(":") && !a.startsWith("[") ? a.substring(0, a.indexOf(':')) : a;
            if (n.contains(a) || n.contains(host)) return true;
        }
        return n.matches(".*\\d+\\.\\d+\\.\\d+\\.\\d+.*") || n.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+(:\\d+)?");
    }

    public static boolean hidesServerIcon() { return hidesServer() && instance.serverShow.get() != ServerShow.NAME; }

    /** The menu's "where you are" line. */
    public static String menuServer(String name, ServerData d) {
        if (!hidesServer()) return name;
        String s = serverLabel(name, d);
        return s == null ? Tr.of("cobalmoon.streamer.hidden") : s;
    }

    /** A chat line with the current server's address replaced by the mask. */
    public static Component chat(Component line) {
        if (!hidesServer() || !instance.maskChatAddress.get()) return line;
        ServerData d = Minecraft.getInstance().getCurrentServer();
        if (d == null || d.ip == null || d.ip.isBlank()) return line;
        String ip = d.ip.trim();
        Component out = NickHider.replaceName(line, ip, maskText());
        int colon = ip.lastIndexOf(':');
        if (colon > 0 && !ip.startsWith("[")) out = NickHider.replaceName(out, ip.substring(0, colon), maskText());
        return out;
    }

    // ---- names ------------------------------------------------------------------------------------------------

    public static boolean hidesOwnName() { return active() && instance.hideOwn.get(); }

    public static String alias() {
        String a = instance == null ? "" : instance.alias.get().trim();
        return a.isEmpty() ? "Player" : a;
    }

    public static boolean hidesOthersTags() { return active() && instance.hideOthersTags.get(); }

    public static boolean hidesOthersTab() { return active() && instance.hideOthersTab.get(); }

    public static String othersText() {
        String a = instance == null ? "" : instance.othersText.get().trim();
        return a.isEmpty() ? "Player" : a;
    }

    public static boolean hidesOwnSkin() { return active() && instance.hideOwnSkin.get(); }

    /** Your account name in the menu, or the alias. */
    public static String account(String name) {
        return active() && instance.hideAccount.get() ? (instance.hideOwn.get() ? alias() : maskText()) : name;
    }

    // ---- indicator --------------------------------------------------------------------------------------------

    private final class Badge extends HudElement {
        Badge(HudLayout l) {
            super("streamer_badge", "cobalmoon.streamer.badge", l);
        }

        @Override
        protected boolean shouldRender() { return indicator.get() != Indicator.NONE && active(); }

        @Override
        public boolean supportsBackground() { return indicator.get() == Indicator.BADGE; }

        private String label() { return Tr.of("cobalmoon.streamer.badge_text"); }

        @Override
        public int width(HudCanvas c, boolean preview) {
            int dot = Math.max(4, c.lineHeight() / 2);
            if (indicator.get() == Indicator.DOT) return dot;
            return c.style().padding() * 2 + dot + 4 + c.styledWidth(label());
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            int dot = Math.max(4, c.lineHeight() / 2);
            return indicator.get() == Indicator.DOT ? dot : c.lineHeight() + c.style().padding() * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            int dot = Math.max(4, c.lineHeight() / 2);
            // a slow breath, so it is noticed without pulling the eye
            float k = dev.cobalmoon.core.CobalmoonClient.reduceMotion() ? 1f : 0.7f + 0.3f * (float) Math.sin(System.nanoTime() / 4e8);
            int a = Math.round(((indicatorColor.get() >>> 24) & 0xFF) * k);
            int col = (a << 24) | (indicatorColor.get() & 0xFFFFFF);
            if (indicator.get() == Indicator.DOT) {
                c.fill(0, 0, dot, dot, col);
                return;
            }
            int pad = c.style().padding();
            c.fill(pad, pad + (c.lineHeight() - dot) / 2, pad + dot, pad + (c.lineHeight() - dot) / 2 + dot, col);
            c.styledText(label(), pad + dot + 4, pad, layout().textColor, layout().shadow);
        }
    }
}
