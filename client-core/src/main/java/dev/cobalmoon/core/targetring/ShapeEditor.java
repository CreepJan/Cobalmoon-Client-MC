/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.cobalmoon.core.targetring;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.Deque;

/**
 * The custom shape: a {@value #SIZE}×{@value #SIZE} drawing with a pencil, an eraser and straight lines in a
 * few brush sizes, with undo and redo. Pure Java (unit-tested); the menu draws it and feeds it the pointer,
 * the module stores it as text.
 */
public final class ShapeEditor {
    public static final int SIZE = 32;
    private static final int HISTORY = 60;

    public enum Tool { PENCIL, ERASER, LINE }

    private boolean[] grid = new boolean[SIZE * SIZE];
    private final Deque<boolean[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private Tool tool = Tool.PENCIL;
    private int brush = 1;
    // the stroke in progress
    private boolean stroking, strokeErase;
    private boolean[] before;
    private int lastX, lastY, startX, startY;

    public ShapeEditor() {
        defaultShape();
    }

    /** A simple ring, so a new custom shape is never blank. */
    public void defaultShape() {
        Arrays.fill(grid, false);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double d = Math.hypot(x + 0.5 - SIZE / 2.0, y + 0.5 - SIZE / 2.0);
                grid[y * SIZE + x] = d > 12.2 && d < 14.6;
            }
        }
    }

    public boolean[] grid() { return grid; }

    public boolean get(int x, int y) { return x >= 0 && y >= 0 && x < SIZE && y < SIZE && grid[y * SIZE + x]; }

    public Tool tool() { return tool; }

    public void setTool(Tool t) { tool = t; }

    public int brush() { return brush; }

    public void setBrush(int b) { brush = Math.max(1, Math.min(4, b)); }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    // ---- strokes ---------------------------------------------------------------------------------------

    /** Pointer down on cell (x, y). */
    public void begin(int x, int y) { begin(x, y, false); }

    /** Pointer down; {@code erase} (the right button) erases with any tool for this stroke. */
    public void begin(int x, int y, boolean erase) {
        stroking = true;
        strokeErase = erase;
        before = grid.clone();
        startX = lastX = x;
        startY = lastY = y;
        if (strokeTool() != Tool.LINE) stamp(x, y, strokeTool() == Tool.PENCIL);
    }

    private Tool strokeTool() { return strokeErase ? Tool.ERASER : tool; }

    /** Pointer moved while down. Pencil and eraser draw a continuous line; the line tool shows a preview. */
    public void drag(int x, int y) {
        if (!stroking) return;
        if (strokeTool() == Tool.LINE) {
            grid = before.clone();
            line(startX, startY, x, y, true);
        } else {
            line(lastX, lastY, x, y, strokeTool() == Tool.PENCIL);
        }
        lastX = x;
        lastY = y;
    }

    /** Pointer up: the stroke goes into the history (if it changed anything). Returns whether it did. */
    public boolean end() {
        if (!stroking) return false;
        stroking = false;
        if (Arrays.equals(before, grid)) return false;
        push(before);
        return true;
    }

    public boolean stroking() { return stroking; }

    /** Line start while the line tool is dragging (for the preview), or null. */
    public int[] lineStart() { return stroking && strokeTool() == Tool.LINE ? new int[]{startX, startY} : null; }

    public void clear() {
        boolean[] was = grid.clone();
        Arrays.fill(grid, false);
        if (!Arrays.equals(was, grid)) push(was);
    }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(grid);
        grid = undo.pop();
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(grid);
        grid = redo.pop();
        return true;
    }

    private void push(boolean[] state) {
        undo.push(state);
        while (undo.size() > HISTORY) undo.removeLast();
        redo.clear();
    }

    private void line(int x0, int y0, int x1, int y1, boolean on) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
        while (true) {
            stamp(x0, y0, on);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }

    /** A round brush of the current size centred on (x, y). */
    private void stamp(int cx, int cy, boolean on) {
        float r = brush / 2f;
        int lo = -(brush - 1) / 2, hi = brush / 2;
        for (int y = cy + lo; y <= cy + hi; y++) {
            for (int x = cx + lo; x <= cx + hi; x++) {
                if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) continue;
                if (brush >= 3 && Math.hypot(x - cx - (hi + lo) / 2f, y - cy - (hi + lo) / 2f) > r + 0.1f) continue;
                grid[y * SIZE + x] = on;
            }
        }
    }

    // ---- storage ---------------------------------------------------------------------------------------

    public String encode() {
        byte[] b = new byte[SIZE * SIZE / 8];
        for (int i = 0; i < grid.length; i++) if (grid[i]) b[i >> 3] |= (byte) (1 << (i & 7));
        return Base64.getEncoder().encodeToString(b);
    }

    /** Loads a stored drawing; anything unreadable leaves the current one. Clears the history. */
    public boolean decode(String s) {
        if (s == null || s.isEmpty()) return false;
        try {
            byte[] b = Base64.getDecoder().decode(s);
            if (b.length != SIZE * SIZE / 8) return false;
            for (int i = 0; i < grid.length; i++) grid[i] = (b[i >> 3] & (1 << (i & 7))) != 0;
            undo.clear();
            redo.clear();
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
