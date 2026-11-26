/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.modules;

import dev.cobalmoon.api.event.Events;
import dev.cobalmoon.api.hud.Anchor;
import dev.cobalmoon.api.hud.HudCanvas;
import dev.cobalmoon.api.hud.HudElement;
import dev.cobalmoon.api.hud.HudLayout;
import dev.cobalmoon.api.module.Category;
import dev.cobalmoon.api.module.Module;
import dev.cobalmoon.api.setting.BooleanSetting;
import dev.cobalmoon.api.setting.InfoSetting;
import dev.cobalmoon.core.CobalmoonClient;
import dev.cobalmoon.core.music.NowPlaying;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.title.RoundRect;
import dev.cobalmoon.core.ui.Glass;
import dev.cobalmoon.core.ui.Tr;
import dev.cobalmoon.core.ui.UiFont;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** HUD modules for your inventory and for the music playing on your computer. */
public final class ExtraHudModules {
    private ExtraHudModules() {}

    // ---- inventory ------------------------------------------------------------------------------

    /**
     * Your 27 inventory slots (optionally the hotbar too) on a very light, see-through panel, so the world
     * behind stays visible.
     */
    public static final class Inventory extends Module {
        private static final int CELL = 18, PAD = 3;
        private final BooleanSetting hotbar = setting(new BooleanSetting("hotbar", "cobalmoon.setting.inventory.hotbar", false));
        private final BooleanSetting slots = setting(new BooleanSetting("slots", "cobalmoon.setting.inventory.slots", true));

        public Inventory() {
            super("inventory_hud", "cobalmoon.module.inventory_hud", "cobalmoon.module.inventory_hud.desc", Category.HUD);
            HudLayout l = new HudLayout(Anchor.CENTER_LEFT, 4, 0);
            l.backgroundColor = 0x26000000 | (dev.cobalmoon.api.theme.DefaultTokens.NIGHT & 0xFFFFFF); // ~15 % opaque
            l.opacity = 0.9f;
            hud(new Element(l));
        }

        private int rows() { return hotbar.get() ? 4 : 3; }

        /** Stack shown in a cell; preview shows a sample inventory when there is no player. */
        private ItemStack stack(int row, int col, boolean preview) {
            Player p = Minecraft.getInstance().player;
            if (p == null) return preview ? sample(row, col) : ItemStack.EMPTY;
            // main inventory is slots 9..35 (three rows above the hotbar); the hotbar is 0..8
            int slot = row < 3 ? 9 + row * 9 + col : col;
            return p.getInventory().getItem(slot);
        }

        private static ItemStack sample(int row, int col) {
            int i = row * 9 + col;
            return switch (i % 11) {
                case 0 -> new ItemStack(Items.GOLDEN_APPLE, 6);
                case 2 -> new ItemStack(Items.ENDER_PEARL, 16);
                case 4 -> new ItemStack(Items.COBBLESTONE, 64);
                case 7 -> new ItemStack(Items.ARROW, 32);
                case 9 -> new ItemStack(Items.DIAMOND_SWORD);
                default -> ItemStack.EMPTY;
            };
        }

        private final class Element extends HudElement {
            Element(HudLayout l) {
                super("inventory_hud", "cobalmoon.module.inventory_hud", l);
            }

            @Override public boolean supportsBackground() { return true; }

            @Override public int width(HudCanvas c, boolean preview) { return 9 * CELL + PAD * 2; }

            @Override public int height(HudCanvas c, boolean preview) { return rows() * CELL + PAD * 2 + (hotbar.get() ? 3 : 0); }

            @Override
            public void render(HudCanvas c, boolean preview) {
                HudLayout l = layout();
                int slotFill = (0x1C << 24) | 0xFFFFFF;
                for (int row = 0; row < rows(); row++) {
                    int y = PAD + row * CELL + (row == 3 ? 3 : 0);
                    for (int col = 0; col < 9; col++) {
                        int x = PAD + col * CELL;
                        if (slots.get()) c.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, slotFill);
                        ItemStack s = stack(row, col, preview);
                        if (!s.isEmpty() && c instanceof GuiCanvas g) g.item(s, x + 1, y + 1);
                    }
                }
                if (!(c instanceof GuiCanvas g)) return;
                g.nextLayer(); // counts and durability go on top of the item icons
                for (int row = 0; row < rows(); row++) {
                    int y = PAD + row * CELL + (row == 3 ? 3 : 0);
                    for (int col = 0; col < 9; col++) {
                        int x = PAD + col * CELL;
                        ItemStack s = stack(row, col, preview);
                        if (s.isEmpty()) continue;
                        if (s.getCount() > 1) {
                            String n = Integer.toString(s.getCount());
                            c.text(n, x + 17 - c.textWidth(n), y + 9, l.textColor, true);
                        }
                        if (s.isDamageableItem() && s.getDamageValue() > 0) {
                            float left = 1f - s.getDamageValue() / (float) s.getMaxDamage();
                            int w = Math.round(13 * left);
                            int col2 = 0xFF000000 | dev.cobalmoon.core.render.Rainbow.rgb(left / 3f, 1f, 1f); // red -> green
                            c.fill(x + 2, y + 14, x + 15, y + 16, 0xFF000000);
                            c.fill(x + 2, y + 14, x + 2 + w, y + 15, col2);
                        }
                    }
                }
            }
        }
    }

    // ---- music ----------------------------------------------------------------------------------

    /** The song playing in your music app (Spotify, a browser…), with the time it is at and how much is left. */
    public static final class Music extends Module {
        private static final int W = 200, H = 56;
        private static final net.minecraft.resources.Identifier COVER =
                net.minecraft.resources.Identifier.fromNamespaceAndPath("cobalmoon", "music/cover");

        private final BooleanSetting showCover = setting(new BooleanSetting("cover", "cobalmoon.setting.music.cover", true));
        private final BooleanSetting showRemaining = setting(new BooleanSetting("remaining", "cobalmoon.setting.music.remaining", true));
        private final BooleanSetting hidePaused = setting(new BooleanSetting("hide_paused", "cobalmoon.setting.music.hide_paused", false));

        /** Card look: frosted glass (light, see-through) or the dark panel of the other HUD elements. */
        public enum Style { GLASS, DARK }

        private final dev.cobalmoon.api.setting.EnumSetting<Style> style = setting(new dev.cobalmoon.api.setting.EnumSetting<>(
                "style", "cobalmoon.setting.music.style", Style.GLASS, st -> "cobalmoon.music.style." + st.name().toLowerCase(java.util.Locale.ROOT)));
        /** The card behind the text; drawn by the element itself (rounded), not by the generic HUD background. */
        private final BooleanSetting card = setting(new BooleanSetting("card", "cobalmoon.setting.music.card", true));
        /** Set while drawing the glass style: text gets a soft shadow so it reads on bright skies. */
        private boolean shadowText;

        private boolean hasCover;

        /** Whether the card shows on the HUD at all (off: only the floating lyrics, say). */
        public final BooleanSetting showCard = setting(new BooleanSetting("show_card", "cobalmoon.setting.music.show_card", true));

        // ---- Floating Lyrics ----
        public enum LyricsPlace { FRONT, ABOVE }

        public final BooleanSetting lyrics = setting(new BooleanSetting("lyrics", "cobalmoon.lyrics.enabled", false));
        public final dev.cobalmoon.api.setting.EnumSetting<LyricsPlace> lyricsPlace = setting(new dev.cobalmoon.api.setting.EnumSetting<>(
                "lyrics_place", "cobalmoon.lyrics.place", LyricsPlace.FRONT, v -> "cobalmoon.lyrics.place." + v.name().toLowerCase(java.util.Locale.ROOT)));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsDistance = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_distance", "cobalmoon.lyrics.distance", 3.5, 1.5, 8, 0.1));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsHeight = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_height", "cobalmoon.lyrics.height", 0.25, -1.5, 3, 0.05));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsSide = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_side", "cobalmoon.lyrics.side", 1.8, -3, 3, 0.05));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsGap = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_gap", "cobalmoon.lyrics.gap", 1.25, 0.8, 2.5, 0.05));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsFollow = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_follow", "cobalmoon.lyrics.follow", 3, 0.5, 12, 0.5));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsSize = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_size", "cobalmoon.lyrics.size", 1, 0.4, 2.5, 0.05));
        public final dev.cobalmoon.api.setting.ColorSetting lyricsColor = setting(new dev.cobalmoon.api.setting.ColorSetting("lyrics_color", "cobalmoon.lyrics.color", 0xFFF2EEFF));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsOpacity = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_opacity", "cobalmoon.lyrics.opacity", 1, 0.1, 1, 0.05));
        public final BooleanSetting lyricsShadow = setting(new BooleanSetting("lyrics_shadow", "cobalmoon.lyrics.shadow", true));
        public final BooleanSetting lyricsGlow = setting(new BooleanSetting("lyrics_glow", "cobalmoon.lyrics.glow", false));
        public final dev.cobalmoon.api.setting.ColorSetting lyricsGlowColor = setting(new dev.cobalmoon.api.setting.ColorSetting("lyrics_glow_color", "cobalmoon.lyrics.glow_color", 0xCC7B5CFF));
        public final BooleanSetting lyricsBackground = setting(new BooleanSetting("lyrics_background", "cobalmoon.lyrics.background", false));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsBackgroundOpacity = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_background_opacity", "cobalmoon.lyrics.background_opacity", 0.35, 0.05, 0.9, 0.05));
        public final BooleanSetting lyricsPrevious = setting(new BooleanSetting("lyrics_previous", "cobalmoon.lyrics.previous", false));
        public final BooleanSetting lyricsNext = setting(new BooleanSetting("lyrics_next", "cobalmoon.lyrics.next", false));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsSpeed = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_speed", "cobalmoon.lyrics.speed", 1, 0.3, 3, 0.05));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsOffset = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_offset", "cobalmoon.lyrics.offset", 0, -3000, 3000, 50));
        public final BooleanSetting lyricsMissing = setting(new BooleanSetting("lyrics_missing", "cobalmoon.lyrics.missing", true));
        // stacking: each new line stays, in its own place around you
        public final BooleanSetting lyricsStack = setting(new BooleanSetting("lyrics_stack", "cobalmoon.lyrics.stack", true));
        public final dev.cobalmoon.api.setting.EnumSetting<dev.cobalmoon.core.music.FloatingLyrics.Mode> lyricsMode = setting(new dev.cobalmoon.api.setting.EnumSetting<>(
                "lyrics_mode", "cobalmoon.lyrics.mode", dev.cobalmoon.core.music.FloatingLyrics.Mode.ALTERNATE, v -> "cobalmoon.lyrics.mode." + v.name().toLowerCase(java.util.Locale.ROOT)));
        public final dev.cobalmoon.api.setting.StringSetting lyricsOrder = setting(new dev.cobalmoon.api.setting.StringSetting(
                "lyrics_order", "cobalmoon.lyrics.order", "LEFT,RIGHT,UP_LEFT,UP_RIGHT", 160));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsMax = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_max", "cobalmoon.lyrics.max", 6, 1, 16, 1));
        public final dev.cobalmoon.api.setting.NumberSetting lyricsSpread = setting(new dev.cobalmoon.api.setting.NumberSetting("lyrics_spread", "cobalmoon.lyrics.spread", 0.45, 0.1, 3, 0.05));
        public final BooleanSetting lyricsFadeOld = setting(new BooleanSetting("lyrics_fade_old", "cobalmoon.lyrics.fade_old", true));
        public final BooleanSetting lyricsHighlight = setting(new BooleanSetting("lyrics_highlight", "cobalmoon.lyrics.highlight", true));
        /** Optional: look songs without a local file up on LRCLIB (off unless you switch it on). */
        public final BooleanSetting lyricsOnline = setting(new BooleanSetting("lyrics_online", "cobalmoon.lyrics.online", false));

        private final dev.cobalmoon.core.music.FloatingLyrics floating = new dev.cobalmoon.core.music.FloatingLyrics(
                net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("cobalmoon/lyrics"));
        private static Music instance;

        public static Music module() { return instance; }

        public dev.cobalmoon.core.music.FloatingLyrics floating() { return floating; }

        /** The Floating Lyrics settings, in the order the panel shows them. */
        public java.util.List<dev.cobalmoon.api.setting.Setting<?>> lyricsSettings() {
            return java.util.List.of(lyricsPlace, lyricsStack, lyricsMode, lyricsOrder, lyricsSpread, lyricsMax, lyricsFadeOld, lyricsHighlight,
                    lyricsDistance, lyricsHeight, lyricsSide, lyricsFollow, lyricsGap, lyricsPrevious, lyricsNext,
                    lyricsSize, lyricsColor, lyricsOpacity, lyricsShadow, lyricsGlow, lyricsGlowColor, lyricsBackground, lyricsBackgroundOpacity,
                    lyricsSpeed, lyricsOffset, lyricsMissing);
        }

        private void refreshLyrics() {
            boolean front = lyricsPlace.get() == LyricsPlace.FRONT;
            lyricsDistance.setHidden(!front);
            lyricsSide.setHidden(!front);
            lyricsFollow.setHidden(!front);
            lyricsGlowColor.setHidden(!lyricsGlow.get());
            lyricsShadow.setHidden(lyricsGlow.get());
            lyricsBackgroundOpacity.setHidden(!lyricsBackground.get());
            boolean stacked = lyricsStack.get();
            lyricsPrevious.setHidden(stacked);
            lyricsNext.setHidden(stacked);
            lyricsMode.setHidden(!stacked);
            lyricsMax.setHidden(!stacked);
            lyricsFadeOld.setHidden(!stacked);
            lyricsHighlight.setHidden(!stacked);
            lyricsSpread.setHidden(!stacked || lyricsMode.get() == dev.cobalmoon.core.music.FloatingLyrics.Mode.FIXED);
            lyricsOrder.setHidden(true); // its own editor in the panel
        }

        /** Restores Floating Lyrics' defaults, leaving the card alone. */
        public void resetLyrics() {
            lyrics.reset();
            lyricsOnline.reset();
            for (var s : lyricsSettings()) s.reset();
        }

        /** Whether the lyrics are drawn this frame. */
        public static boolean lyricsActive() {
            Music m = instance;
            return m != null && m.isEnabled() && m.lyrics.get() && !dev.cobalmoon.core.compat.Platform.hudHidden();
        }

        /** Draws the lyrics (called by each version's world render). */
        public static void renderLyrics(dev.cobalmoon.core.music.FloatingLyrics.Sink sink, com.mojang.blaze3d.vertex.PoseStack pose,
                                        net.minecraft.world.phys.Vec3 cam) {
            Music m = instance;
            if (!lyricsActive()) return;
            m.floating.render(sink, pose, cam, NowPlaying.get().track(), m.look());
        }

        private dev.cobalmoon.core.music.FloatingLyrics.Look look() {
            return new dev.cobalmoon.core.music.FloatingLyrics.Look(lyricsPlace.get() == LyricsPlace.ABOVE, lyricsDistance.get().floatValue(),
                    lyricsHeight.get().floatValue(), lyricsSide.get().floatValue(), lyricsGap.get().floatValue(), lyricsSize.get().floatValue(),
                    lyricsColor.get(), lyricsOpacity.get().floatValue(), lyricsShadow.get(), lyricsGlow.get(), lyricsGlowColor.get(),
                    lyricsBackground.get(), lyricsBackgroundOpacity.get().floatValue(), lyricsPrevious.get(), lyricsNext.get(),
                    lyricsSpeed.get().floatValue(), Math.round(lyricsOffset.get()), lyricsMissing.get(), lyricsFollow.get().floatValue(),
                    new dev.cobalmoon.core.music.FloatingLyrics.Stack(lyricsStack.get(), lyricsMode.get(), dev.cobalmoon.core.music.FloatingLyrics.parseOrder(lyricsOrder.get()),
                            (int) Math.round(lyricsMax.get()), lyricsFadeOld.get(), lyricsSpread.get().floatValue(), lyricsHighlight.get()));
        }

        public Music() {
            super("music_hud", "cobalmoon.module.music_hud", "cobalmoon.module.music_hud.desc", Category.HUD);
            setting(new InfoSetting("source", () -> NowPlaying.supported()
                    ? Tr.of("cobalmoon.music.source_windows")
                    : Tr.of("cobalmoon.music.unsupported")));
            HudLayout l = new HudLayout(Anchor.TOP_CENTER, 0, 6);
            l.backgroundColor = 0x8C000000 | (dev.cobalmoon.api.theme.DefaultTokens.NIGHT & 0xFFFFFF);
            l.shadow = false;
            hud(new Element(l));
            on(Events.ClientTick.class, e -> {
                NowPlaying.get().tick();
                if (lyrics.get()) floating.tick(NowPlaying.get().track(), lyricsOnline.get());
            });
            instance = this;
            showCard.setHidden(true);
            lyrics.setHidden(true);
            lyricsOnline.setHidden(true);
            lyricsOnline.onChange(v -> { if (v) floating.reload(); });
            for (var s : lyricsSettings()) {
                s.setHidden(true); // drawn by the Floating Lyrics section of the panel
                s.onChange(v -> refreshLyrics());
            }
            lyrics.onChange(v -> { if (!v) floating.reset(); });
            refreshLyrics();
        }

        @Override protected void onEnable() { NowPlaying.get().acquire(); }

        @Override protected void onDisable() {
            NowPlaying.get().release();
            floating.reset(); // nothing of the lyrics stays loaded
        }

        /** Uploads a new album cover on the render thread when the reader got one. */
        private void updateCover() {
            byte[] png = NowPlaying.get().takeCover();
            if (png == null) return;
            var textures = Minecraft.getInstance().getTextureManager();
            textures.release(COVER);
            hasCover = false;
            if (png.length == 0) return;
            try {
                var img = com.mojang.blaze3d.platform.NativeImage.read(png);
                textures.register(COVER, new net.minecraft.client.renderer.texture.DynamicTexture(() -> "Cobalmoon album cover", img));
                hasCover = true;
            } catch (Exception ex) {
                CobalmoonClient.LOG.debug("Music HUD: unreadable cover: {}", ex.getMessage());
            }
        }

        private final class Element extends HudElement {
            Element(HudLayout l) {
                super("music_hud", "cobalmoon.module.music_hud", l);
            }

            @Override public boolean supportsBackground() { return false; }

            @Override public int width(HudCanvas c, boolean preview) { return W; }

            @Override public int height(HudCanvas c, boolean preview) { return H; }

            @Override
            protected boolean shouldRender() {
                NowPlaying.Track t = NowPlaying.get().track();
                return showCard.get() && t != null && !t.title().isBlank() && (t.playing() || !hidePaused.get());
            }

            @Override
            public void render(HudCanvas c, boolean preview) {
                if (!(c instanceof GuiCanvas g)) return;
                updateCover();
                NowPlaying.Track t = NowPlaying.get().track();
                boolean sample = t == null || t.title().isBlank();
                long now = System.currentTimeMillis();
                String title = sample ? Tr.of("cobalmoon.music.sample_title") : t.title();
                String artist = sample ? Tr.of("cobalmoon.music.sample_artist") : (t.artist().isBlank() ? appName(t.app()) : t.artist());
                long dur = sample ? 215_000 : t.durationMs();
                long pos = sample ? 84_000 : t.positionAt(now);
                boolean playing = sample || t.playing();

                // Draw in real pixels so the Inter text is crisp: k = physical pixels per element unit.
                HudLayout l = layout();
                int gs = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
                float k = gs * l.scale;
                g.push(0, 0, 1f / k);
                try {
                    draw(g, k, l, title, artist, pos, dur, playing, sample);
                } finally {
                    g.pop();
                }
            }

            private void draw(GuiCanvas g, float k, HudLayout l, String title, String artist, long pos, long dur, boolean playing, boolean sample) {
                boolean glass = style.get() == Style.GLASS;
                int w = px(W, k), h = px(H, k), r = px(glass ? 13 : 9, k);
                shadowText = glass;
                if (card.get() && glass) {
                    // Frosted "liquid glass": soft shadow underneath, a faint night tint for contrast, white glass
                    // that is brighter at the top, a specular top edge and a thin bright rim.
                    RoundRect.glow(g, 0, px(2, k), w, h, r, 0xFF000000, 0.5f, Math.max(3, px(5, k)));
                    RoundRect.fill(g, 0, 0, w, h, r, 0x2A0C1428);
                    RoundRect.gradient(g, 0, 0, w, h, r, 0x52FFFFFF, 0x1EFFFFFF);
                    g.fill(r, 1, w - r, 2, 0x99FFFFFF);
                    g.fill(r + px(4, k), 2, w - r - px(4, k), 3, 0x26FFFFFF);
                    RoundRect.ring(g, 0, 0, w, h, r, 0x66FFFFFF);
                    RoundRect.ring(g, 1, 1, w - 2, h - 2, Math.max(0, r - 1), 0x1AFFFFFF);
                } else if (card.get()) {
                    RoundRect.fill(g, 0, 0, w, h, r, l.backgroundColor);
                    g.fill(r, 1, w - r, 2, 0x1FFFFFFF);
                    RoundRect.ring(g, 0, 0, w, h, r, Glass.BORDER);
                }
                int pad = px(7, k);
                int cover = px(42, k);
                int tx = pad;
                if (showCover.get()) {
                    int cy = (h - cover) / 2;
                    if (hasCover && !sample) {
                        g.image("music/cover", pad, cy, cover, cover, 96, 96, 0xFFFFFFFF);
                    } else {
                        RoundRect.fill(g, pad, cy, cover, cover, px(6, k), 0xFF2D55E0);
                        int ns = UiFont.snap(Math.max(10, 20 * k));
                        int nw = g.uiWidth("♪", ns, true);
                        text(g, "♪", pad + (cover - nw) / 2, cy + (cover - ns) / 2, ns, true, 0xFFFFFFFF);
                    }
                    RoundRect.ring(g, pad, cy, cover, cover, px(6, k), glass ? 0x59FFFFFF : 0x33FFFFFF);
                    tx = pad + cover + px(8, k);
                }
                int right = w - pad;
                int ts = UiFont.snap(Math.max(10, 10.5f * k)), as = UiFont.snap(Math.max(10, 8.5f * k)), ss = UiFont.snap(Math.max(10, 7.5f * k));
                int textCol = l.textColor, muted = (0xB4 << 24) | (l.textColor & 0xFFFFFF);

                // time at the top right: "1:24 / 3:35"
                String time = NowPlaying.clock(pos) + (dur > 0 ? " / " + NowPlaying.clock(dur) : "");
                int timeW = g.uiWidth(time, as, false);
                text(g, time, right - timeW, px(9, k), as, false, muted);

                // title (scrolls smoothly when it does not fit) and artist
                int titleY = px(8, k), titleMax = right - timeW - px(8, k) - tx;
                marquee(g, title, tx, titleY, titleMax, ts, true, textCol, k);
                text(g, Glass.ellipsize(g, artist, right - tx, as, false), tx, titleY + ts + px(3, k), as, false, muted);

                // progress bar
                int by = h - px(17, k), bh = Math.max(2, px(3, k)), bw = right - tx;
                float f = dur > 0 ? Math.min(1f, pos / (float) dur) : 0f;
                RoundRect.fill(g, tx, by, bw, bh, bh / 2, glass ? 0x4DFFFFFF : 0x33FFFFFF);
                int fw = Math.round(bw * f);
                if (fw > 0) RoundRect.fill(g, tx, by, fw, bh, bh / 2, l.accentColor);
                int knob = Math.max(4, px(5, k));
                RoundRect.fill(g, tx + fw - knob / 2, by + bh / 2 - knob / 2, knob, knob, knob / 2, 0xFFFFFFFF);

                // under the bar: state on the left, time left on the right
                int ly = by + bh + px(3, k);
                String state = Tr.of(playing ? "cobalmoon.music.playing" : "cobalmoon.music.paused");
                if (!playing) Glass.tag(g, tx, ly - px(1, k), state, ss, Glass.WARN);
                else text(g, state, tx, ly, ss, false, (0x80 << 24) | (l.textColor & 0xFFFFFF));
                if (showRemaining.get() && dur > 0) {
                    String left = "-" + NowPlaying.clock(dur - pos);
                    text(g, left, right - g.uiWidth(left, ss, false), ly, ss, false, muted);
                }
            }

            /** Inter text; in the glass style with a soft shadow underneath so it stays readable on light backgrounds. */
            private void text(GuiCanvas g, String s, int x, int y, int size, boolean bold, int color) {
                if (shadowText) {
                    int off = Math.max(1, size / 14);
                    g.uiText(s, x + off, y + off, size, bold, ((color >>> 24) * 0x50 / 0xFF) << 24);
                }
                g.uiText(s, x, y, size, bold, color);
            }

            /** Text that scrolls sideways (and loops) when wider than {@code max}; otherwise drawn as is. */
            private void marquee(GuiCanvas g, String text, int x, int y, int max, int size, boolean bold, int color, float k) {
                int tw = g.uiWidth(text, size, bold);
                if (tw <= max || max <= 0) {
                    text(g, text, x, y, size, bold, color);
                    return;
                }
                int gap = px(24, k);
                float speed = 22f * k; // pixels per second
                double cycle = tw + gap;
                double t = System.nanoTime() / 1e9 * speed;
                // pause a moment at the start of every loop so the title can be read
                double pauseLen = speed * 1.5;
                double phase = t % (cycle + pauseLen);
                int off = (int) Math.round(Math.max(0, phase - pauseLen));
                g.clip(x, y - px(2, k), x + max, y + size + px(4, k));
                text(g, text, x - off, y, size, bold, color);
                text(g, text, x - off + tw + gap, y, size, bold, color);
                g.endClip();
            }
        }

        private static int px(float units, float k) {
            return Math.round(units * k);
        }

        /** "Spotify" from "Spotify.exe" or "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify". */
        public static String appName(String app) {
            String a = app == null ? "" : app;
            int bang = a.lastIndexOf('!');
            if (bang >= 0) a = a.substring(bang + 1);
            if (a.toLowerCase(java.util.Locale.ROOT).endsWith(".exe")) a = a.substring(0, a.length() - 4);
            int dot = a.lastIndexOf('.');
            if (dot >= 0 && dot < a.length() - 1) a = a.substring(dot + 1);
            return a.isEmpty() ? "" : Character.toUpperCase(a.charAt(0)) + a.substring(1);
        }
    }
}
