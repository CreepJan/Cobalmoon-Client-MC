package dev.cobalmoon.core.glint;

import dev.cobalmoon.core.glint.GlintPainter.Spec;
import dev.cobalmoon.core.glint.GlintPainter.Style;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CustomGlintTest {
    private static final int N = 64;

    @Test
    void everyStyleTiles() {
        for (Style st : new Style[]{Style.COBALT, Style.NEBULA, Style.AURORA, Style.PRISM}) {
            int[] px = GlintPainter.paint(new Spec(st, true, 0xFF3D6BFF, 0xFFA9C1FF, 1f, 1f), N, null, 0, 0);
            // across the wrap (last column to first, last row to first) the jump is no bigger than between
            // neighbours inside the image: no visible seam when the texture repeats
            int inside = 0;
            for (int y = 0; y < N; y++) for (int x = 0; x + 1 < N; x++) inside = Math.max(inside, diff(px[y * N + x], px[y * N + x + 1]));
            for (int y = 0; y + 1 < N; y++) for (int x = 0; x < N; x++) inside = Math.max(inside, diff(px[y * N + x], px[(y + 1) * N + x]));
            for (int i = 0; i < N; i++) {
                assertTrue(diff(px[i * N + N - 1], px[i * N]) <= inside + 2, st + " seam at row " + i);
                assertTrue(diff(px[(N - 1) * N + i], px[i]) <= inside + 2, st + " seam at column " + i);
            }
        }
    }

    @Test
    void opacityDimsAndStaysOpaque() {
        int[] full = GlintPainter.paint(new Spec(Style.COBALT, false, 0xFFFFFFFF, 0, 1f, 1f), N, null, 0, 0);
        int[] dim = GlintPainter.paint(new Spec(Style.COBALT, false, 0xFFFFFFFF, 0, 0.25f, 1f), N, null, 0, 0);
        assertTrue(sum(dim) < sum(full) * 0.3, "a quarter of the opacity is about a quarter of the light");
        for (int p : dim) assertEquals(0xFF, p >>> 24, "alpha stays opaque (the glint shader drops faint alpha)");
    }

    @Test
    void singleColourKeepsTheHue() {
        int[] px = GlintPainter.paint(new Spec(Style.AURORA, false, 0xFF0000FF, 0xFFFF0000, 1f, 1f), N, null, 0, 0);
        for (int p : px) assertEquals(0, (p >> 16) & 0xFF, "blue only: no red from the unused second colour");
    }

    @Test
    void vanillaUsesTheGameTexture() {
        int[] vanilla = {0xFF804080, 0xFF000000};
        int[] px = GlintPainter.paint(new Spec(Style.VANILLA, false, 0, 0, 1f, 1f), N, vanilla, 2, 1);
        assertArrayEquals(new int[]{0xFF804080, 0xFF000000}, px);
    }

    @Test
    void matrixScrollsAlongTheDirection() {
        Vector4f a = GlintRender.matrix(1, 0, 1, 0).transform(new Vector4f(0, 0, 0, 1));
        Vector4f b = GlintRender.matrix(1, 0, 1, 1500).transform(new Vector4f(0, 0, 0, 1));
        assertEquals(-0.25f, b.x - a.x, 1e-4, "a quarter pass after 1.5 s at speed 1");
        assertEquals(0f, b.y - a.y, 1e-4);
        Matrix4f still = GlintRender.matrix(0, 45, 1, 123456);
        assertEquals(GlintRender.matrix(0, 45, 1, 0), still, "speed 0 does not move");
        Vector4f small = GlintRender.matrix(0, 0, 2, 0).transform(new Vector4f(1, 0, 0, 1));
        assertEquals(4f, small.x, 1e-4, "scale 2 halves the repeats (8 / 2)");
    }

    private static int diff(int a, int b) {
        int d = 0;
        for (int sh = 0; sh <= 16; sh += 8) d = Math.max(d, Math.abs(((a >> sh) & 0xFF) - ((b >> sh) & 0xFF)));
        return d;
    }

    private static long sum(int[] px) {
        long s = 0;
        for (int p : px) s += ((p >> 16) & 0xFF) + ((p >> 8) & 0xFF) + (p & 0xFF);
        return s;
    }
}
