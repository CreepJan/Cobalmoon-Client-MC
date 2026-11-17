package dev.cobalmoon.core.targetring;

import dev.cobalmoon.core.targetring.RingShapes.Geometry;
import dev.cobalmoon.core.targetring.RingShapes.Quad;
import dev.cobalmoon.core.targetring.RingShapes.Shape;
import dev.cobalmoon.core.targetring.ShapeEditor.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TargetRingTest {
    @Test
    void everyPresetHasAStrokeAndStaysInside() {
        for (Shape s : Shape.values()) {
            if (s == Shape.CUSTOM) continue;
            Geometry g = RingShapes.preset(s, 0.1f, true);
            assertFalse(g.stroke().isEmpty(), s + " has a stroke");
            assertTrue(g.stroke().size() < 1500, s + " stays light: " + g.stroke().size() + " quads");
            for (Quad q : g.stroke()) {
                assertTrue(q.x0() >= -1 && q.x1() <= 1 && q.y0() >= -1 && q.y1() <= 1);
                assertTrue(q.alpha() > 0 && q.alpha() <= 1);
            }
            assertFalse(g.fill().isEmpty(), s + " has an inside to fill");
        }
    }

    @Test
    void circleCentreIsEmptyButFilled() {
        Geometry g = RingShapes.preset(Shape.CIRCLE, 0.1f, false);
        assertFalse(covers(g.stroke(), 0, 0), "the stroke is a ring, not a disc");
        assertTrue(covers(g.fill(), 0, 0), "the fill covers the middle");
        assertTrue(covers(g.stroke(), 0.88f, 0), "the stroke sits on the radius");
        assertFalse(covers(g.fill(), 0.97f, 0), "nothing is filled outside");
    }

    @Test
    void thickerIsBigger() {
        assertTrue(area(RingShapes.preset(Shape.HEXAGON, 0.3f, false).stroke()) > area(RingShapes.preset(Shape.HEXAGON, 0.05f, false).stroke()) * 3);
    }

    @Test
    void smoothingSoftensEdges() {
        assertTrue(RingShapes.preset(Shape.STAR, 0.1f, false).stroke().stream().allMatch(q -> q.alpha() == 1f), "hard edges: full or nothing");
        assertTrue(RingShapes.preset(Shape.STAR, 0.1f, true).stroke().stream().anyMatch(q -> q.alpha() < 1f), "smooth edges: partial cover");
    }

    @Test
    void drawingFillsWhatItEncloses() {
        ShapeEditor ed = new ShapeEditor(); // a ring by default
        Geometry g = RingShapes.custom(ed.grid(), false);
        assertTrue(covers(g.stroke(), 0.84f, 0));
        assertTrue(covers(g.fill(), 0, 0), "the inside of the drawn ring");
        assertFalse(covers(g.fill(), 0.98f, 0.98f), "the outside is not filled");
        Geometry soft = RingShapes.custom(ed.grid(), true);
        assertTrue(soft.stroke().stream().anyMatch(q -> q.alpha() < 1f), "rounded edges");
    }

    @Test
    void pencilEraserLineAndHistory() {
        ShapeEditor ed = new ShapeEditor();
        ed.clear();
        ed.begin(2, 2);
        ed.drag(6, 2);
        assertTrue(ed.end());
        for (int x = 2; x <= 6; x++) assertTrue(ed.get(x, 2), "a dragged pencil leaves no gaps");
        ed.setTool(Tool.ERASER);
        ed.begin(4, 2);
        ed.end();
        assertFalse(ed.get(4, 2));
        ed.setTool(Tool.LINE);
        ed.setBrush(1);
        ed.begin(0, 10);
        ed.drag(5, 5);
        ed.drag(9, 10); // only the final line stays
        ed.end();
        assertTrue(ed.get(0, 10) && ed.get(9, 10) && ed.get(5, 10));
        assertFalse(ed.get(5, 5), "the line preview was replaced");
        assertTrue(ed.undo());
        assertFalse(ed.get(5, 10));
        assertTrue(ed.redo());
        assertTrue(ed.get(5, 10));
        assertFalse(ed.redo());
    }

    @Test
    void biggerBrushesAndStorage() {
        ShapeEditor ed = new ShapeEditor();
        ed.clear();
        ed.setBrush(3);
        ed.begin(10, 10);
        ed.end();
        assertTrue(ed.get(9, 10) && ed.get(11, 10) && ed.get(10, 9) && ed.get(10, 11));
        String code = ed.encode();
        ShapeEditor copy = new ShapeEditor();
        assertTrue(copy.decode(code));
        assertArrayEquals(ed.grid(), copy.grid());
        assertFalse(copy.decode("not base64!"));
        assertArrayEquals(ed.grid(), copy.grid(), "a bad code leaves the drawing alone");
    }

    private static boolean covers(List<Quad> qs, float x, float y) {
        return qs.stream().anyMatch(q -> x >= q.x0() && x < q.x1() && y >= q.y0() && y < q.y1() && q.alpha() >= 0.5f);
    }

    private static double area(List<Quad> qs) {
        return qs.stream().mapToDouble(q -> (q.x1() - q.x0()) * (q.y1() - q.y0()) * q.alpha()).sum();
    }

    @Test
    void rightButtonErasesWithAnyTool() {
        ShapeEditor ed = new ShapeEditor();
        ed.clear();
        ed.begin(5, 5);
        ed.end();
        assertTrue(ed.get(5, 5));
        ed.begin(5, 5, true); // pencil still chosen, right button
        ed.end();
        assertFalse(ed.get(5, 5));
        assertEquals(Tool.PENCIL, ed.tool(), "the chosen tool stays");
    }

    @Test
    void hexagramIsTwoInterlacedTriangles() {
        Geometry g = RingShapes.preset(Shape.HEXAGRAM, 0.08f, false);
        assertTrue(covers(g.stroke(), 0, -0.9f + 0.03f), "the upper tip");
        assertTrue(covers(g.stroke(), 0, 0.9f - 0.03f), "the lower tip (the second triangle)");
        assertFalse(covers(g.stroke(), 0, 0), "the middle stays open");
        assertTrue(covers(g.fill(), 0, 0), "the inner hexagon is inside");
        assertFalse(covers(g.fill(), 0.85f, 0), "beside the star is outside");
    }
}
