package dev.cobalmoon.core;

import dev.cobalmoon.core.modules.ViewModel;
import dev.cobalmoon.core.modules.ViewModel.Transform;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ViewModelTest {
    /** Roughly where vanilla puts a held item in front of the camera. */
    private static Matrix4f held() { return new Matrix4f().translation(0.56f, -0.52f, -0.72f); }

    private static Vector3f anchor(Transform t) {
        Matrix4f m = held();
        ViewModel.compose(m, t);
        return m.transformPosition(new Vector3f());
    }

    @Test
    void defaultsChangeNothing() {
        Matrix4f m = held();
        ViewModel.compose(m, new Transform());
        assertTrue(m.equals(held(), 1e-5f));
    }

    @Test
    void positionMovesOnScreenAxes() {
        Transform t = new Transform();
        t.x = 0.3f;
        t.y = -0.2f;
        t.z = 0.5f; // away from you
        Vector3f a = anchor(t);
        assertEquals(0.86f, a.x, 1e-4);
        assertEquals(-0.72f, a.y, 1e-4);
        assertEquals(-1.22f, a.z, 1e-4);
    }

    @Test
    void perspectiveKeepsTheItemInPlaceOnScreen() {
        Vector3f base = anchor(new Transform());
        Transform t = new Transform();
        t.fov = 35f; // flatter: seen from farther, made bigger to match
        Vector3f a = anchor(t);
        assertTrue(a.length() > base.length() * 1.5f, "moved away");
        assertEquals(base.x / base.z, a.x / a.z, 1e-4, "same direction from the camera");
        assertEquals(base.y / base.z, a.y / a.z, 1e-4);
        Transform d = new Transform();
        d.depth = 1f;
        Vector3f b = anchor(d);
        assertEquals(base.length() + 1f, b.length(), 1e-4, "depth moves along the line of sight");
    }

    @Test
    void valuesStaySafe() {
        Transform t = new Transform();
        t.x = Float.NaN;
        t.scale = 1e9f;
        t.scaleX = -5f;
        t.fov = Float.POSITIVE_INFINITY;
        t.rotY = 540f;
        t.rotZ = -190f;
        t.depth = 99f;
        t.clamp();
        assertEquals(0f, t.x);
        assertEquals(Transform.SCALE_MAX, t.scale);
        assertEquals(Transform.SCALE_MIN, t.scaleX);
        assertTrue(t.fov >= Transform.FOV_MIN && t.fov <= Transform.FOV_MAX);
        assertEquals(180f, Math.abs(t.rotY), 1e-4);
        assertEquals(170f, t.rotZ, 1e-4);
        assertEquals(Transform.DEPTH, t.depth);
        Matrix4f m = held();
        ViewModel.compose(m, t);
        assertTrue(m.isFinite(), "never produces an invalid matrix");
    }

    @Test
    void mirrorFlipsLeftRight() {
        Transform t = new Transform();
        t.x = 0.4f;
        t.rotY = 30f;
        t.rotZ = -20f;
        t.y = 0.1f;
        Transform m = t.mirrored();
        assertEquals(-0.4f, m.x);
        assertEquals(-30f, m.rotY);
        assertEquals(20f, m.rotZ);
        assertEquals(0.1f, m.y);
    }

    @Test
    void stateSurvivesSaveAndLoad() {
        ViewModel.State s = new ViewModel.State();
        s.link = ViewModel.Link.INDEPENDENT;
        s.general.main.rotX = 45f;
        s.general.off.scale = 2f;
        var tools = s.kinds.get(dev.cobalmoon.core.modules.SwingAnimations.ItemKind.TOOLS);
        tools.enabled = true;
        tools.main.fov = 90f;
        ViewModel.State b = ViewModel.State.fromJson(s.toJson());
        assertEquals(ViewModel.Link.INDEPENDENT, b.link);
        assertEquals(45f, b.general.main.rotX);
        assertEquals(2f, b.general.off.scale);
        assertTrue(b.kinds.get(dev.cobalmoon.core.modules.SwingAnimations.ItemKind.TOOLS).enabled);
        assertSame(b.kinds.get(dev.cobalmoon.core.modules.SwingAnimations.ItemKind.TOOLS),
                b.handsFor(dev.cobalmoon.core.modules.SwingAnimations.ItemKind.TOOLS));
        assertSame(b.general, b.handsFor(dev.cobalmoon.core.modules.SwingAnimations.ItemKind.FOOD)); // not enabled: general
        assertNotNull(ViewModel.State.fromJson("{broken"));
    }

    @Test
    void linkDecidesTheOffHand() {
        ViewModel.State s = new ViewModel.State();
        s.general.main.x = 0.5f;
        s.link = ViewModel.Link.MIRROR;
        assertEquals(-0.5f, s.resolve(s.general, net.minecraft.world.InteractionHand.OFF_HAND).x);
        s.link = ViewModel.Link.SAME;
        assertEquals(0.5f, s.resolve(s.general, net.minecraft.world.InteractionHand.OFF_HAND).x);
        s.link = ViewModel.Link.INDEPENDENT;
        assertEquals(0f, s.resolve(s.general, net.minecraft.world.InteractionHand.OFF_HAND).x);
    }

    @Test
    void undoGoesBack() {
        ViewModel vm = new ViewModel();
        vm.checkpoint();
        vm.state().general.main.z = 1.5f;
        vm.save();
        assertTrue(vm.canUndo());
        vm.undo();
        assertEquals(0f, vm.state().general.main.z);
    }
}
