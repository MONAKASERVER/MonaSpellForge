package net.monacraft.spellforge.fabric;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Random;
import static net.monacraft.spellforge.fabric.WorkbenchWindows.Panel.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkbenchWindowsTest {
    @Test void draggingCapturedWindowAcrossAnotherKeepsMovingOriginalAndClampsToViewport() {
        var desktop = new WorkbenchWindows(960, 540, false);
        desktop.front(CANVAS); var originalPalette = desktop.window(PALETTE).frame(); var canvas = desktop.window(CANVAS).frame();
        assertTrue(desktop.begin(CANVAS, canvas.x() + 10, canvas.y() + 8));
        assertTrue(desktop.drag(-10000, 10000));
        assertEquals(originalPalette, desktop.window(PALETTE).frame());
        assertBounds(desktop, 960, 540);
        assertTrue(desktop.release()); assertFalse(desktop.drag(50, 50));
    }
    @Test void frontWindowReceivesPointerAndHiddenOrCollapsedContentCannotIntercept() {
        var desktop = new WorkbenchWindows(960, 540, false);
        var palette = desktop.window(PALETTE); var canvas = desktop.window(CANVAS);
        canvas.x = palette.x; canvas.y = palette.y; canvas.width = palette.width; canvas.height = palette.height;
        desktop.front(PALETTE);
        double px = palette.x + 30, py = palette.y + 70;
        assertEquals(PALETTE, desktop.hit(px, py));
        desktop.collapse(PALETTE); assertEquals(CANVAS, desktop.hit(px, py));
        desktop.toggle(PALETTE); assertEquals(CANVAS, desktop.hit(palette.x + 20, palette.y + 5));
        desktop.show(PALETTE); assertEquals(PALETTE, desktop.hit(palette.x + 20, palette.y + 5));
    }
    @Test void placementPinningAndStackingSurviveSerializationAndViewportChanges() {
        var desktop = new WorkbenchWindows(1280, 720, true);
        desktop.front(PALETTE); desktop.pin(PALETTE); desktop.collapse(PALETTE); desktop.toggle(INSPECTOR);
        var gson = new com.google.gson.Gson();
        var saved = gson.fromJson(gson.toJson(desktop.snapshot()), WorkbenchWindows.Snapshot.class);
        var restored = new WorkbenchWindows(960, 540, true); restored.restore(saved);
        assertTrue(restored.window(PALETTE).pinned); assertTrue(restored.window(PALETTE).collapsed);
        assertFalse(restored.window(INSPECTOR).visible); assertEquals(PALETTE, restored.order().getLast());
        assertBounds(restored, 960, 540);
        restored.collapse(PALETTE); assertBounds(restored, 960, 540);
    }
    @Test void arbitraryMoveResizeCollapseAndGuiScaleChangesKeepEveryTitleReachable() {
        for (boolean vr : new boolean[]{false, true}) for (int width : new int[]{320, 426, 640, 960, 1920}) {
            var desktop = new WorkbenchWindows(width, 360, vr); var random = new Random(184);
            for (int iteration = 0; iteration < 150; iteration++) {
                var id = WorkbenchWindows.Panel.values()[random.nextInt(5)];
                desktop.show(id); var window = desktop.window(id);
                if (window.collapsed) desktop.collapse(id);
                var frame = window.frame();
                assertTrue(desktop.begin(id, frame.right() - 3, frame.bottom() - 3));
                desktop.drag(random.nextInt(width * 3) - width, random.nextInt(1000) - 500); desktop.release();
                frame = window.frame();
                assertTrue(desktop.begin(id, frame.x() + 6, frame.y() + 5));
                desktop.drag(random.nextInt(width * 3) - width, random.nextInt(1000) - 500); desktop.release();
                desktop.collapse(id); desktop.viewport(width, 240); assertBounds(desktop, width, 240);
                desktop.collapse(id); assertBounds(desktop, width, 240);
                desktop.viewport(width, 360); assertBounds(desktop, width, 360);
            }
        }
    }
    @Test void damagedSavedCoordinatesAndDuplicateOrderDoNotBreakWindowRecovery() {
        var desktop = new WorkbenchWindows(640, 360, false); var before = desktop.window(CANVAS).frame();
        desktop.restore(new WorkbenchWindows.Snapshot(Map.of(CANVAS, new WorkbenchWindows.Saved(Double.NaN, 0, 1, 1, true, false, false)), List.of(CANVAS, CANVAS)));
        assertEquals(before, desktop.window(CANVAS).frame()); assertEquals(5, desktop.order().size());
        assertEquals(5, desktop.order().stream().distinct().count());
        desktop.reset(); assertTrue(desktop.window(STATUS).pinned); assertBounds(desktop, 640, 360);
    }
    private void assertBounds(WorkbenchWindows windows, int width, int height) {
        for (var panel : WorkbenchWindows.Panel.values()) {
            var frame = windows.window(panel).frame();
            assertTrue(frame.x() >= 0 && frame.right() <= width, panel + ": " + frame);
            assertTrue(frame.y() >= WorkbenchWindows.DOCK_HEIGHT && frame.bottom() <= height, panel + ": " + frame);
            assertTrue(frame.width() > 0 && frame.height() > 0, panel.toString());
        }
    }
}
