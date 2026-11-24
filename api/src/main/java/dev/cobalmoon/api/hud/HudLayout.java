/*
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */
package dev.cobalmoon.api.hud;

import dev.cobalmoon.api.setting.ColorSetting;
import dev.cobalmoon.api.theme.DefaultTokens;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where and how a HUD element is drawn: anchor + offset, scale, opacity and style.
 * Everything here is editable in the HUD editor and saved per element.
 */
public final class HudLayout {
    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 3.0f;

    public Anchor anchor;
    /** Offset from the anchor in GUI pixels; positive values move towards the screen centre. */
    public int offsetX;
    public int offsetY;
    public float scale = 1f;
    /** 0..1, multiplies every colour of the element. */
    public float opacity = 1f;
    public boolean background = true;
    public int backgroundColor = (0x99 << 24) | (DefaultTokens.NIGHT & 0xFFFFFF);
    public int textColor = DefaultTokens.STONE;
    public int accentColor = DefaultTokens.ACCENT;
    public boolean shadow = true;
    /** RGB mode: the accent colour cycles smoothly through the rainbow (alpha is kept). */
    public boolean rgb = false;
    /** In RGB mode, the text colour cycles too. */
    public boolean rgbText = false;
    /** Seconds for a full turn of the rainbow in RGB mode. */
    public float rgbSpeed = 6f;
    public static final float MIN_RGB_SECONDS = 1f, MAX_RGB_SECONDS = 20f;

    // ---- the element's own appearance (used only with customStyle; otherwise the shared HUD Appearance) ----
    /** True: this element uses its own appearance below (and its own colours above) instead of the shared one. */
    public boolean customStyle = false;
    public HudStyle.Base styleBase = HudStyle.Base.COBALT_GLASS;
    public float radius = 4f;
    /** Edge colour with its opacity, and its width in screen pixels (0 = none). */
    public int borderColor = 0x665B86FF;
    public float borderWidth = 1f;
    /** Shadow strength 0..1 and how far it spreads (GUI pixels). */
    public float shadowStrength = 0.5f;
    public float shadowBlur = 3f;
    public HudStyle.Font font = HudStyle.Font.INTER_BOLD;
    public float textScale = 1f;
    public int padding = 4;
    public int lineSpacing = 2;
    public int iconSize = 16;
    public boolean animate = true;

    public HudLayout(Anchor anchor, int offsetX, int offsetY) {
        this.anchor = anchor;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
    }

    public HudLayout copy() {
        HudLayout c = new HudLayout(anchor, offsetX, offsetY);
        c.copyFrom(this);
        return c;
    }

    public void copyFrom(HudLayout o) {
        anchor = o.anchor;
        offsetX = o.offsetX;
        offsetY = o.offsetY;
        scale = o.scale;
        opacity = o.opacity;
        background = o.background;
        backgroundColor = o.backgroundColor;
        textColor = o.textColor;
        accentColor = o.accentColor;
        shadow = o.shadow;
        rgb = o.rgb;
        rgbText = o.rgbText;
        rgbSpeed = o.rgbSpeed;
        copyStyleFrom(o);
    }

    /** Copies only the appearance (not position, scale or RGB mode). */
    public void copyStyleFrom(HudLayout o) {
        customStyle = o.customStyle;
        styleBase = o.styleBase;
        radius = o.radius;
        borderColor = o.borderColor;
        borderWidth = o.borderWidth;
        shadowStrength = o.shadowStrength;
        shadowBlur = o.shadowBlur;
        font = o.font;
        textScale = o.textScale;
        padding = o.padding;
        lineSpacing = o.lineSpacing;
        iconSize = o.iconSize;
        animate = o.animate;
        background = o.background;
        backgroundColor = o.backgroundColor;
        textColor = o.textColor;
        accentColor = o.accentColor;
        shadow = o.shadow;
    }

    /** Takes the values of an appearance as this element's own (when it starts overriding the shared one). */
    public void setStyle(HudStyle s) {
        styleBase = s.base();
        radius = s.radius();
        backgroundColor = s.background();
        background = s.panel();
        borderColor = s.border();
        borderWidth = s.borderWidth();
        shadowStrength = s.shadow();
        shadowBlur = s.shadowBlur();
        textColor = s.text();
        accentColor = s.accent();
        font = s.font();
        textScale = s.textScale();
        shadow = s.textShadow();
        padding = s.padding();
        lineSpacing = s.lineSpacing();
        iconSize = s.iconSize();
        animate = s.animate();
    }

    /** This element's own appearance (meaningful with {@link #customStyle}). */
    public HudStyle ownStyle() {
        HudStyle.Base base = background ? styleBase : HudStyle.Base.MINIMAL;
        return new HudStyle(base, radius, backgroundColor, borderColor, borderWidth, shadowStrength, shadowBlur,
                textColor, accentColor, font, textScale, shadow, padding, lineSpacing, iconSize, animate);
    }

    public void setRgbSpeed(float seconds) {
        rgbSpeed = Math.round(Math.max(MIN_RGB_SECONDS, Math.min(MAX_RGB_SECONDS, seconds)) * 4f) / 4f;
    }

    public void setScale(float s) {
        scale = Math.round(Math.max(MIN_SCALE, Math.min(MAX_SCALE, s)) * 20f) / 20f;
    }

    public void setOpacity(float o) {
        opacity = Math.round(Math.max(0.1f, Math.min(1f, o)) * 20f) / 20f;
    }

    /**
     * Top-left corner on screen for an element of the given scaled size, kept inside the screen.
     * The element is aligned to its anchor (a right anchor right-aligns it, etc.).
     */
    public int x(int screenW, int scaledW) {
        int dir = anchor.ax == 1 ? -1 : 1;
        int x = Math.round(anchor.ax * (screenW - scaledW)) + dir * offsetX;
        return clamp(x, 0, Math.max(0, screenW - scaledW));
    }

    public int y(int screenH, int scaledH) {
        int dir = anchor.ay == 1 ? -1 : 1;
        int y = Math.round(anchor.ay * (screenH - scaledH)) + dir * offsetY;
        return clamp(y, 0, Math.max(0, screenH - scaledH));
    }

    /**
     * Re-anchors the element so its top-left corner lands at (x, y): picks the anchor of the
     * screen third holding the element's centre, then derives offsets from it.
     */
    public void moveTo(int x, int y, int scaledW, int scaledH, int screenW, int screenH) {
        x = clamp(x, 0, Math.max(0, screenW - scaledW));
        y = clamp(y, 0, Math.max(0, screenH - scaledH));
        anchor = Anchor.nearest(x + scaledW / 2.0, y + scaledH / 2.0, screenW, screenH);
        int baseX = Math.round(anchor.ax * (screenW - scaledW));
        int baseY = Math.round(anchor.ay * (screenH - scaledH));
        offsetX = anchor.ax == 1 ? baseX - x : x - baseX;
        offsetY = anchor.ay == 1 ? baseY - y : y - baseY;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("anchor", anchor.name());
        m.put("x", offsetX);
        m.put("y", offsetY);
        m.put("scale", scale);
        m.put("opacity", opacity);
        m.put("background", background);
        m.put("backgroundColor", ColorSetting.toHex(backgroundColor));
        m.put("textColor", ColorSetting.toHex(textColor));
        m.put("accentColor", ColorSetting.toHex(accentColor));
        m.put("shadow", shadow);
        m.put("rgb", rgb);
        m.put("rgbText", rgbText);
        m.put("rgbSpeed", rgbSpeed);
        m.put("customStyle", customStyle);
        m.put("styleBase", styleBase.name());
        m.put("radius", radius);
        m.put("borderColor", ColorSetting.toHex(borderColor));
        m.put("borderWidth", borderWidth);
        m.put("shadowStrength", shadowStrength);
        m.put("shadowBlur", shadowBlur);
        m.put("font", font.name());
        m.put("textScale", textScale);
        m.put("padding", padding);
        m.put("lineSpacing", lineSpacing);
        m.put("iconSize", iconSize);
        m.put("animate", animate);
        return m;
    }

    /** Applies saved values on top of the current ones; unknown or invalid entries are ignored. */
    public void fromJson(Map<?, ?> m) {
        if (m == null) return;
        if (m.get("anchor") instanceof String s) {
            for (Anchor a : Anchor.values()) if (a.name().equals(s)) anchor = a;
        }
        if (m.get("x") instanceof Number n) offsetX = n.intValue();
        if (m.get("y") instanceof Number n) offsetY = n.intValue();
        if (m.get("scale") instanceof Number n) setScale(n.floatValue());
        if (m.get("opacity") instanceof Number n) setOpacity(n.floatValue());
        if (m.get("background") instanceof Boolean b) background = b;
        if (m.get("shadow") instanceof Boolean b) shadow = b;
        if (m.get("rgb") instanceof Boolean b) rgb = b;
        if (m.get("rgbText") instanceof Boolean b) rgbText = b;
        if (m.get("rgbSpeed") instanceof Number n) setRgbSpeed(n.floatValue());
        Integer c;
        if ((c = color(m.get("backgroundColor"))) != null) backgroundColor = c;
        if ((c = color(m.get("textColor"))) != null) textColor = c;
        if ((c = color(m.get("accentColor"))) != null) accentColor = DefaultTokens.migrateAccent(c);
        if (m.get("customStyle") instanceof Boolean b) customStyle = b;
        if (m.get("styleBase") instanceof String s) for (HudStyle.Base b : HudStyle.Base.values()) if (b.name().equals(s)) styleBase = b;
        if (m.get("font") instanceof String s) for (HudStyle.Font f : HudStyle.Font.values()) if (f.name().equals(s)) font = f;
        if (m.get("radius") instanceof Number n) radius = clampF(n.floatValue(), 0, 12);
        if ((c = color(m.get("borderColor"))) != null) borderColor = c;
        if (m.get("borderWidth") instanceof Number n) borderWidth = clampF(n.floatValue(), 0, 4);
        if (m.get("shadowStrength") instanceof Number n) shadowStrength = clampF(n.floatValue(), 0, 1);
        if (m.get("shadowBlur") instanceof Number n) shadowBlur = clampF(n.floatValue(), 0, 10);
        if (m.get("textScale") instanceof Number n) textScale = clampF(n.floatValue(), 0.75f, 1.5f);
        if (m.get("padding") instanceof Number n) padding = clamp(n.intValue(), 0, 12);
        if (m.get("lineSpacing") instanceof Number n) lineSpacing = clamp(n.intValue(), 0, 10);
        if (m.get("iconSize") instanceof Number n) iconSize = clamp(n.intValue(), 8, 32);
        if (m.get("animate") instanceof Boolean b) animate = b;
    }

    /** Whether a saved layout predates the shared appearance (it has no "customStyle" entry). */
    public static boolean savedBeforeAppearance(Map<?, ?> saved) {
        return saved != null && !saved.containsKey("customStyle");
    }

    /** Whether the classic colours, panel or text shadow differ from {@code defaults}: the player changed them. */
    public boolean classicLookDiffers(HudLayout defaults) {
        return background != defaults.background || backgroundColor != defaults.backgroundColor
                || textColor != defaults.textColor || accentColor != defaults.accentColor || shadow != defaults.shadow;
    }

    private static float clampF(float v, float lo, float hi) {
        return Float.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
    }

    private static Integer color(Object o) {
        return o instanceof String s ? ColorSetting.parseHex(s) : null;
    }
}
