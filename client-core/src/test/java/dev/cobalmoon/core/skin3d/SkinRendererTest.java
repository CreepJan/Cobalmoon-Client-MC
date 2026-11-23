/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.skin3d;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkinRendererTest {
    @Test
    void bonesByName() {
        assertEquals("head", SkinRenderer.part("Head"));
        assertEquals("leftarm", SkinRenderer.part("left_arm"));
        assertEquals("rightleg", SkinRenderer.part("RightLeg"));
        assertNull(SkinRenderer.part("LowerLeftArm"), "only the top bone of a limb swings");
    }

    @Test
    void fittedToPlayerHeightAndFacingTheBody() throws Exception {
        BbModel m = BbModel.parse(BbModelTest.verity(), null);
        var pose = new SkinRenderer.Pose(0, 0, 0, 0, 0, 0, 0);
        var fit = new SkinRenderer.Fit(1, 0, 0, 0, 0, true, true, true);
        var base = SkinRenderer.base(m, pose, fit);
        Vector3f top = base.transformPosition(new Vector3f(0, 84, 0));
        assertEquals(1.8f, top.y, 1e-4, "84 px tall model fits 1.8 blocks");
        Vector3f front = base.transformDirection(new Vector3f(0, 0, -1)).normalize();
        assertEquals(1f, front.z, 1e-4, "the model's front (north) faces where the body faces (+Z at yaw 0)");
    }

    @Test
    void stillWhenStanding() {
        var p = new SkinRenderer.Pose(0, 0, 0, 0, 0, 0, 0);
        var f = new SkinRenderer.Fit(1, 0, 0, 0, 0, true, true, true);
        assertArrayEquals(new float[]{0, 0}, SkinRenderer.motion("leftleg", p, f), 1e-6f);
    }
}
