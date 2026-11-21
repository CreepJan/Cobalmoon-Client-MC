/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.title;

import dev.cobalmoon.api.Cobalmoon;
import dev.cobalmoon.core.compat.Platform;
import dev.cobalmoon.core.modules.TitleScreenModule;
import dev.cobalmoon.core.render.GuiCanvas;
import dev.cobalmoon.core.ui.Theme;
import dev.cobalmoon.core.ui.Tr;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * Version-independent Cobalmoon title screen: logo, a column of cobalt "glow" buttons, account and version in
 * the corners, and the area on the right where the screen places the player model. The per-version screen
 * draws the vanilla panorama behind it, adds the model widget and forwards input here.
 */
public final class TitleMenu {
    /** Cobalt glow of the main button and of hovered buttons. */
    static final int COBALT = 0xFF2F6BFF;
    static final int COBALT_SOFT = 0xFF5B8CFF;
    private static final int BUTTON_FILL = 0xF00A1222;

    static final String EMBLEM = "textures/gui/title_emblem.png";
    static final int EMBLEM_W = 385, EMBLEM_H = 270;
    static final String WORDMARK = "textures/gui/title_wordmark.png";
    static final int WORDMARK_W = 260, WORDMARK_H = 28;

    public enum Action { SINGLEPLAYER, MULTIPLAYER, REALMS, OPTIONS, QUIT, CREDITS, MODS }

    /** A clickable rounded button. */
    static final class Button {
        final Action action;
        final String key;
        final boolean primary;
        int x, y, w, h;
        float hover;
        boolean wasHovered;

        Button(Action action, String key, boolean primary) {
            this.action = action;
            this.key = key;
            this.primary = primary;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Button> buttons = new ArrayList<>();
    private final Button mods;
    private int width, height;
    private int emblemX, emblemY, emblemW, emblemH;
    private int wordX, wordY, wordW, wordH;
    private int creditsX, creditsY, creditsW;
    /** Area for the player model (0 width = no room, hide it). */
    private int modelX, modelY, modelW, modelH;
    private long lastNanos;
    private boolean primed;
    private float yaw, pitch;
    private boolean looked;

    public TitleMenu() {
        buttons.add(new Button(Action.SINGLEPLAYER, "menu.singleplayer", true));
        buttons.add(new Button(Action.MULTIPLAYER, "menu.multiplayer", false));
        buttons.add(new Button(Action.REALMS, "menu.online", false));
        buttons.add(new Button(Action.OPTIONS, "menu.options", false));
        buttons.add(new Button(Action.QUIT, "menu.quit", false));
        mods = FabricLoader.getInstance().isModLoaded("modmenu") ? new Button(Action.MODS, "cobalmoon.title.mods", false) : null;
    }

    // ---- layout ---------------------------------------------------------------------------------

    public void layout(int w, int h) {
        width = w;
        height = h;
        int btnW = Math.min(170, Math.max(120, w / 4));
        int btnH = h >= 300 ? 22 : 20;
        int gap = h >= 300 ? 7 : 5;
        int column = buttons.size() * btnH + (buttons.size() - 1) * gap;
        int bottomBar = 40;

        // Logo gets whatever height the buttons and the bottom bar leave free (within limits).
        int top = Math.max(6, h / 30);
        int room = h - bottomBar - column - top - 14;
        emblemH = Math.max(28, Math.min(Math.min(110, h / 4), room - 22));
        emblemW = emblemH * EMBLEM_W / EMBLEM_H;
        emblemX = (w - emblemW) / 2;
        emblemY = top;
        wordW = Math.min(btnW + 30, emblemW + 10);
        wordH = Math.max(6, wordW * WORDMARK_H / WORDMARK_W);
        wordX = (w - wordW) / 2;
        wordY = emblemY + emblemH + 2;

        int y = Math.max(wordY + wordH + 10, (h - bottomBar - column) / 2 + 12);
        int x = (w - btnW) / 2;
        for (Button b : buttons) {
            b.x = x;
            b.y = y;
            b.w = btnW;
            b.h = btnH;
            y += btnH + gap;
        }
        if (mods != null) {
            mods.w = 80;
            mods.h = 18;
            mods.x = w - mods.w - 8;
            mods.y = h - 44;
        }

        // Player model: centred in the free space right of the button column.
        int free = w - (x + btnW) - 16;
        modelH = Math.min(h - bottomBar - 24, Math.max(80, (int) (h * 0.62)));
        modelW = modelH * 6 / 10;
        if (free < modelW + 10) {
            modelW = 0; // narrow window: no model
        } else {
            modelX = x + btnW + (free - modelW) / 2 + 8;
            modelY = (h - bottomBar - modelH) / 2 + 8;
        }
    }

    public int modelX() { return modelX; }
    public int modelY() { return modelY; }
    public int modelW() { return modelW; }
    public int modelH() { return modelH; }

    // ---- drawing --------------------------------------------------------------------------------

    /**
     * Outer space: the nebula picture (slightly larger than the screen, drifting with the cursor), live
     * twinkling stars in two depth layers, an occasional shooting star, and a darker band at the bottom.
     */
    public void renderBackdrop(GuiCanvas c, int mx, int my) {
        Space.render(c, width, height, mx, my);
        int strips = 12;
        for (int i = 0; i < strips; i++) {
            float t = i / (float) (strips - 1);
            int alpha = (int) (t * t * 0x90);
            int y1 = height * 2 / 3 + height / 3 * i / strips, y2 = height * 2 / 3 + height / 3 * (i + 1) / strips;
            c.fill(0, y1, width, y2, (alpha << 24) | 0x040816);
        }
        // a soft cobalt glow behind the logo
        int cx = width / 2, cy = emblemY + emblemH / 2;
        for (int r = 5; r >= 1; r--) {
            int rw = emblemW * r / 4, rh = emblemH * r / 5;
            RoundRect.fill(c, cx - rw / 2, cy - rh / 2, rw, rh, rh / 2, (0x0C << 24) | (COBALT & 0xFFFFFF));
        }
    }

    public void render(GuiCanvas c, int mx, int my) {
        float dt = frameSeconds();
        c.image(EMBLEM, emblemX, emblemY, emblemW, emblemH, EMBLEM_W, EMBLEM_H, 0xFFFFFFFF);
        c.image(WORDMARK, wordX, wordY, wordW, wordH, WORDMARK_W, WORDMARK_H, 0xFFFFFFFF);

        boolean multiplayerOk = Minecraft.getInstance().allowsMultiplayer();
        for (Button b : buttons) {
            boolean enabled = b.action != Action.MULTIPLAYER || multiplayerOk;
            drawButton(c, b, enabled && b.contains(mx, my), enabled, dt);
        }
        if (mods != null) drawButton(c, mods, mods.contains(mx, my), true, dt);
        primed = true; // no sound for a button that is already under the cursor when the menu opens

        c.nextLayer();
        int muted = Theme.muted();
        // the "not official" notice, centred at the bottom between the buttons and the credits line
        String n1 = Tr.of("cobalmoon.title.not_affiliated"), n2 = Tr.of("cobalmoon.title.not_affiliated_2");
        c.text(n1, (width - c.textWidth(n1)) / 2, height - 36, muted, false);
        c.text(n2, (width - c.textWidth(n2)) / 2, height - 26, muted, false);

        String name = Minecraft.getInstance().getUser().getName();
        int pillW = c.textWidth(name) + 22;
        int pillY = height - 44;
        RoundRect.glow(c, 8, pillY, pillW, 18, 8, COBALT, 0.35f);
        RoundRect.fill(c, 8, pillY, pillW, 18, 8, Theme.withAlpha(Theme.accent(), 0xFF));
        RoundRect.fill(c, 9, pillY + 1, pillW - 2, 16, 7, BUTTON_FILL);
        c.nextLayer();
        c.fill(16, pillY + 7, 20, pillY + 11, Theme.accent()); // "online" dot
        c.text(name, 24, pillY + 5, Theme.text(), false);

        String credits = Tr.of("cobalmoon.title.copyright");
        creditsW = c.textWidth(credits);
        creditsX = 8;
        creditsY = height - 16;
        boolean overCredits = mx >= creditsX && mx < creditsX + creditsW && my >= creditsY - 2 && my < creditsY + 10;
        c.text(credits, creditsX, creditsY, overCredits ? Theme.text() : muted, false);
        if (overCredits) c.fill(creditsX, creditsY + 9, creditsX + creditsW, creditsY + 10, Theme.text());

        String version = Cobalmoon.find().map(a -> "Cobalmoon " + a.clientVersion() + " · Minecraft " + a.minecraftVersion()).orElse("");
        c.text(version, width - c.textWidth(version) - 8, height - 16, muted, false);
    }

    private void drawButton(GuiCanvas c, Button b, boolean hovered, boolean enabled, float dt) {
        if (hovered && !b.wasHovered && primed && TitleScreenModule.hoverSound()) HoverSound.play();
        b.wasHovered = hovered;
        float target = hovered ? 1f : 0f;
        b.hover += (target - b.hover) * (1f - (float) Math.exp(-dt * 14f));
        CobaltStyle.button(c, b.x, b.y, b.w, b.h, b.primary, enabled, b.hover, 1f);
        c.nextLayer();
        String label = Tr.of(b.key);
        int color = enabled ? Theme.text() : Theme.withAlpha(Theme.muted(), 0xAA);
        c.text(label, b.x + (b.w - c.textWidth(label)) / 2, b.y + (b.h - c.fontHeight()) / 2 + 1, color, true);
    }

    private float frameSeconds() {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        return dt;
    }

    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }

    // ---- player model look-at ---------------------------------------------------------------------

    /** The body stays still, turned a little towards the menu; only the head follows the cursor. */
    public static final float BODY_YAW = -20f, BODY_PITCH = -5f;
    /** Model-space directions of the head angles (checked against screenshots). */
    static final float HEAD_YAW_SIGN = -1f, HEAD_PITCH_SIGN = 1f;

    /** Points the model's head (a child of the model root) at the cursor; the body keeps its pose. */
    public void turnHead(net.minecraft.client.model.geom.ModelPart root, int mx, int my) {
        float[] look = look(mx, my);
        var head = root.getChild("head");
        head.yRot = (float) Math.toRadians(HEAD_YAW_SIGN * look[0]);
        head.xRot = (float) Math.toRadians(HEAD_PITCH_SIGN * look[1]);
    }

    /**
     * Smoothly eased head angles towards the cursor, relative to the body: {yaw, pitch} in degrees.
     * Yaw follows the horizontal offset from the head, pitch the vertical one.
     */
    float[] look(int mx, int my) {
        float dt = lookSeconds();
        float cx = modelX + modelW / 2f, cy = modelY + modelH * 0.18f;
        float targetYaw = clamp((mx - cx) / Math.max(1f, width * 0.45f) * 80f - BODY_YAW, -60f, 60f);
        float targetPitch = clamp((my - cy) / Math.max(1f, height * 0.5f) * 45f - BODY_PITCH, -35f, 30f);
        if (!looked) {
            yaw = targetYaw;
            pitch = targetPitch;
            looked = true;
        }
        float k = 1f - (float) Math.exp(-dt * 6f);
        yaw += (targetYaw - yaw) * k;
        pitch += (targetPitch - pitch) * k;
        return new float[]{yaw, pitch};
    }

    private long lastLook;

    private float lookSeconds() {
        long now = System.nanoTime();
        float dt = lastLook == 0 ? 0f : Math.min(0.1f, (now - lastLook) / 1e9f);
        lastLook = now;
        return dt;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---- input ----------------------------------------------------------------------------------

    /** Handles a click (button already normalized: 0 = left). Returns true when something was clicked. */
    public boolean click(Screen parent, double mx, double my, int button) {
        if (button != 0) return false;
        for (Button b : buttons) {
            if (b.contains(mx, my)) {
                if (b.action == Action.MULTIPLAYER && !Minecraft.getInstance().allowsMultiplayer()) return true;
                perform(parent, b.action);
                return true;
            }
        }
        if (mods != null && mods.contains(mx, my)) {
            perform(parent, Action.MODS);
            return true;
        }
        if (mx >= creditsX && mx < creditsX + creditsW && my >= creditsY - 2 && my < creditsY + 10) {
            perform(parent, Action.CREDITS);
            return true;
        }
        return false;
    }

    /** What each button opens: the same screens as the vanilla title screen. */
    public static void perform(Screen parent, Action action) {
        Minecraft mc = Minecraft.getInstance();
        switch (action) {
            case SINGLEPLAYER -> Platform.setScreen(new SelectWorldScreen(parent));
            case MULTIPLAYER -> Platform.setScreen(mc.options.skipMultiplayerWarning
                    ? new JoinMultiplayerScreen(parent) : new SafetyScreen(parent));
            case REALMS -> Platform.setScreen(new com.mojang.realmsclient.RealmsMainScreen(parent));
            case OPTIONS -> Platform.setScreen(new OptionsScreen(parent, mc.options));
            case QUIT -> mc.stop();
            case CREDITS -> Platform.setScreen(new CreditsAndAttributionScreen(parent));
            case MODS -> openModMenu(parent);
        }
    }

    /** Mod Menu is optional: open its list by reflection when it is installed. */
    private static void openModMenu(Screen parent) {
        try {
            Class<?> cls = Class.forName("com.terraformersmc.modmenu.gui.ModsScreen");
            Platform.setScreen((Screen) cls.getConstructor(Screen.class).newInstance(parent));
        } catch (ReflectiveOperationException | RuntimeException e) {
            dev.cobalmoon.core.CobalmoonClient.LOG.warn("Could not open Mod Menu", e);
        }
    }

    /** For tests: the main buttons in order. */
    public List<int[]> buttonBounds() {
        List<int[]> out = new ArrayList<>();
        for (Button b : buttons) out.add(new int[]{b.x, b.y, b.w, b.h});
        return out;
    }
}
