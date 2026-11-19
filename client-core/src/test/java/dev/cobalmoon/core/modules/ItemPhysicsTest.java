package dev.cobalmoon.core.modules;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ItemPhysicsTest {
    // a flat item sprite and a block model, roughly as the ground display transforms leave them
    private static final AABB SWORD = new AABB(-0.25, 0, -0.016, 0.25, 0.5, 0.016);
    private static final AABB BLOCK = new AABB(-0.125, 0, -0.125, 0.125, 0.25, 0.125);

    /** The lowest point of the box once turned by {@code angle} about X through its centre and lifted. */
    private static double lowest(AABB b, float angle, int copies) {
        double cy = (b.minY + b.maxY) / 2, cz = (b.minZ + b.maxZ) / 2, low = Double.MAX_VALUE;
        double maxZ = ItemPhysics.isFlat(b) && copies > 1 ? b.minZ + b.getZsize() * (1 + 1.5 * (copies - 1)) : b.maxZ;
        for (double y : new double[]{b.minY, b.maxY}) {
            for (double z : new double[]{b.minZ, maxZ}) {
                low = Math.min(low, cy + (y - cy) * Math.cos(angle) - (z - cz) * Math.sin(angle));
            }
        }
        return low + ItemPhysics.lift(b, angle, copies);
    }

    @Test
    void alwaysRestsOnTheGroundNeverInIt() {
        for (AABB b : new AABB[]{SWORD, BLOCK}) {
            for (int copies : new int[]{1, 3, 5}) {
                for (float a = -7f; a <= 7f; a += 0.05f) {
                    double low = lowest(b, a, copies) - (!ItemPhysics.isFlat(b) && copies > 1 ? 0.15 : 0);
                    assertEquals(0.005, low, 1e-4, "box " + b + " copies " + copies + " angle " + a);
                }
            }
        }
    }

    @Test
    void flatOrSolid() {
        assertTrue(ItemPhysics.isFlat(SWORD));
        assertFalse(ItemPhysics.isFlat(BLOCK));
    }

    @Test
    void settlesOnTheNearestFace() {
        assertEquals(-Math.PI / 2, ItemPhysics.restAngle(-1.2f), 1e-5);
        assertEquals(Math.PI / 2, ItemPhysics.restAngle(1.4f), 1e-5);
        assertEquals(Math.PI * 1.5, ItemPhysics.restAngle(4.5f), 1e-5, "after a turn and a half: lying, no unwinding");
    }

    @Test
    void anglesTakeTheShortWay() {
        assertEquals(0.5f, ItemPhysics.lerpAngle(0f, 1f, 0.5f), 1e-6);
        float half = ItemPhysics.lerpAngle(0.1f, (float) (Math.PI * 2 - 0.1), 0.5f);
        assertEquals(0f, half, 1e-5, "across zero, not all the way round");
    }

    @Test
    void offByDefaultEverythingOn() {
        ItemPhysics p = new ItemPhysics();
        assertFalse(p.enabledByDefault());
        assertEquals(true, p.setting("lay_flat").get());
        assertEquals(true, p.setting("spin_in_air").get());
        assertEquals(true, p.setting("smooth").get());
        p.setting("spin_in_air").fromJson(false);
        assertTrue(p.setting("spin_speed").isHidden());
    }
}
