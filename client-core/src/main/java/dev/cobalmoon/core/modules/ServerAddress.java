/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.EnumSetting;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.Arrays;
import java.util.Locale;

/**
 * Server Address: the server you are connected to, on the HUD. Only what Minecraft itself knows about the connection
 * is used: the entry from your server list (its name, the address as you typed it, and the icon the server sent when
 * the list pinged it). No lookups of any kind are made, and the resolved IP, tokens or paths are never shown. Behind a
 * proxy the address shown is the one you connected to, which may not be the final server.
 */
public final class ServerAddress extends Module {
    public enum Show { NAME, ADDRESS, BOTH }

    private static final String ICON_PATH = "dynamic/server_icon";
    private static final Identifier ICON = Identifier.fromNamespaceAndPath("cobalmoon", ICON_PATH);

    final EnumSetting<Show> show = setting(new EnumSetting<>("show", "cobalmoon.server.show", Show.ADDRESS,
            v -> "cobalmoon.server.show." + v.name().toLowerCase(Locale.ROOT)));
    final BooleanSetting icon = setting(new BooleanSetting("icon", "cobalmoon.server.icon", true));
    final BooleanSetting hideSingleplayer = setting(new BooleanSetting("hide_singleplayer", "cobalmoon.server.hide_singleplayer", true));

    private byte[] iconBytes;
    private boolean iconReady;

    public ServerAddress() {
        super("server_address", "cobalmoon.module.server_address", "cobalmoon.module.server_address.desc", Category.HUD);
        hud(new Label(new HudLayout(Anchor.TOP_LEFT, 4, 110)));
    }

    /** The text for a connection: name, address or both ("Hypixel · mc.hypixel.net"). Tested. */
    static String text(Show show, String name, String address) {
        boolean hasName = name != null && !name.isBlank(), hasAddress = address != null && !address.isBlank();
        return switch (show) {
            case NAME -> hasName ? name : hasAddress ? address : "";
            case ADDRESS -> hasAddress ? address : hasName ? name : "";
            case BOTH -> hasName && hasAddress && !name.equalsIgnoreCase(address) ? name + " · " + address : hasName ? name : address;
        };
    }

    /** What the label says now; null when hidden (no world, or single player with that option). */
    String current() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (mc.isLocalServer()) return hideSingleplayer.get() ? null : Tr.of("cobalmoon.server.singleplayer");
        ServerData d = mc.getCurrentServer();
        if (d == null) return Tr.of("cobalmoon.server.unknown");
        if (d.isRealm()) return StreamerMode.serverLabel(Tr.of("cobalmoon.server.realms", d.name), d);
        if (d.isLan()) return StreamerMode.serverLabel(Tr.of("cobalmoon.server.lan", text(show.get(), d.name, d.ip)), d);
        return StreamerMode.serverLabel(text(show.get(), d.name, d.ip), d);
    }

    /** The server's own icon, as saved in your server list; uploaded once per icon. Null when there is none. */
    private String icon() {
        if (!icon.get() || StreamerMode.hidesServerIcon()) return null;
        Minecraft mc = Minecraft.getInstance();
        ServerData d = mc.isLocalServer() ? null : mc.getCurrentServer();
        byte[] bytes = d == null ? null : d.getIconBytes();
        if (bytes == null) return null;
        if (!Arrays.equals(bytes, iconBytes)) {
            iconBytes = bytes;
            iconReady = false;
            try {
                NativeImage img = NativeImage.read(bytes);
                if (img.getWidth() == 64 && img.getHeight() == 64) { // what Minecraft accepts as a server icon
                    mc.getTextureManager().register(ICON, new DynamicTexture(() -> "Cobalmoon server icon", img));
                    iconReady = true;
                } else {
                    img.close();
                }
            } catch (Exception e) {
                iconReady = false; // not a valid icon: show none rather than a broken one
            }
        }
        return iconReady ? ICON_PATH : null;
    }

    private static final int PAD = 4, ICON_SIZE = 9, GAP = 3;

    private final class Label extends HudElement {
        Label(HudLayout l) {
            super("server_address", "cobalmoon.module.server_address", l);
        }

        private String line(boolean preview) {
            String s = current();
            return s == null && preview ? "play.example.net" : s;
        }

        @Override
        protected boolean shouldRender() { return current() != null; }

        private boolean withIcon(boolean preview) { return !preview && icon() != null; }

        /** The icon beside one line of text: 9 units at the default icon size of 16. */
        private int iconPx(HudCanvas c) { return Math.max(6, Math.round(c.style().iconSize() * 9 / 16f)); }

        @Override
        public int width(HudCanvas c, boolean preview) {
            String s = line(preview);
            return c.styledWidth(s == null ? "" : s) + c.style().padding() * 2 + (withIcon(preview) ? iconPx(c) + GAP : 0);
        }

        @Override
        public int height(HudCanvas c, boolean preview) {
            return Math.max(c.lineHeight(), withIcon(preview) ? iconPx(c) : 0) + c.style().padding() * 2;
        }

        @Override
        public void render(HudCanvas c, boolean preview) {
            String s = line(preview);
            if (s == null) return;
            HudLayout l = layout();
            int pad = c.style().padding(), h = height(c, preview), icon = iconPx(c);
            int x = pad;
            String ic = preview ? null : icon();
            if (ic != null && c instanceof GuiCanvas g) {
                g.image(ic, x, (h - icon) / 2, icon, icon, 64, 64, 0xFFFFFFFF);
                x += icon + GAP;
            }
            c.styledText(s, x, (h - c.lineHeight()) / 2, l.textColor, l.shadow);
        }
    }
}
