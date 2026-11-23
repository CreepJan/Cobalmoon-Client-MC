/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.skin3d;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BbModelTest {
    static String verity() throws Exception {
        try (var in = BbModelTest.class.getResourceAsStream("/assets/cobalmoon/skin3d/verity.bbmodel")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void verityLoadsCompletely() throws Exception {
        BbModel m = BbModel.parse(verity(), null);
        assertEquals("Verity", m.name);
        assertEquals(26, m.cubes);
        assertEquals(0, m.skippedMeshes);
        assertEquals(22, m.bones);
        assertEquals(1, m.textures.size());
        assertEquals(128, m.textures.get(0).width());
        assertEquals(0f, m.minY);
        assertEquals(84f, m.maxY);
        assertTrue(m.hasPose, "its static pose is used");
        int quads = countQuads(m.root);
        assertEquals(26 * 6, quads, "every face of every cube");
        assertNotNull(m.bone("Head"));
        assertEquals(-22.5f, m.bone("Head").rotation[0], 1e-4, "pose rotation X is reversed like Blockbench shows it");
    }

    static int countQuads(BbModel.Bone b) {
        int n = b.quads.size();
        for (BbModel.Bone c : b.children) n += countQuads(c);
        return n;
    }

    @Test
    void invalidModelsAreRefusedWithAMessage() {
        var e = assertThrows(BbModel.InvalidModel.class, () -> BbModel.parse("not json", null));
        assertTrue(e.getMessage().contains("JSON"));
        assertThrows(BbModel.InvalidModel.class, () -> BbModel.parse("{\"meta\":{},\"elements\":[]}", null));
        assertThrows(BbModel.InvalidModel.class, () -> BbModel.parse(
                "{\"meta\":{},\"elements\":[{\"type\":\"cube\",\"uuid\":\"a\",\"from\":[0,0,0],\"to\":[1,1,1]}],\"textures\":[{\"name\":\"t\",\"source\":\"\"}]}", null),
                "a texture that is neither embedded nor beside the file");
    }

    @Test
    void tooLargeFilesAreRefused(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path big = dir.resolve("big.bbmodel");
        Files.write(big, new byte[(int) BbModel.MAX_FILE_BYTES + 1]);
        assertThrows(BbModel.InvalidModel.class, () -> BbModel.load(big));
    }

    @Test
    void facesMapLikeBlockbench() {
        float[][] north = BbModel.corners("north", 0, 0, 0, 1, 2, 3);
        assertArrayEquals(new float[]{1, 2, 0}, north[0], "north top-left is on +X (seen from the front)");
        float[][] up = BbModel.corners("up", 0, 0, 0, 1, 2, 3);
        assertEquals(2f, up[0][1]);
    }
}
