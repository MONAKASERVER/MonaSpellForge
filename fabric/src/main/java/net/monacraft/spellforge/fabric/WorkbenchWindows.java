package net.monacraft.spellforge.fabric;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Pure window geometry, stacking and pointer capture; shared by desktop and VR GUI input. */
final class WorkbenchWindows {
    enum Panel {
        CANVAS("回路"), PALETTE("欠片"), STATUS("状態"), INSPECTOR("詳細"), CONTROLS("操作");
        final String title;
        Panel(String title) { this.title = title; }
    }
    record Box(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean contains(double px, double py) { return px >= x && px < right() && py >= y && py < bottom(); }
    }
    record Saved(double x, double y, double width, double height, boolean visible, boolean collapsed, boolean pinned) {}
    record Snapshot(Map<Panel, Saved> windows, List<Panel> order) {}
    static final int DOCK_HEIGHT = 30;
    private final Map<Panel, Window> windows = new EnumMap<>(Panel.class);
    private final List<Panel> order = new ArrayList<>();
    private int width, height;
    private final boolean vr;
    private Panel captured;
    private boolean resizing;
    private double startX, startY;
    private Box startBox;

    WorkbenchWindows(int width, int height, boolean vr) {
        this.width = Math.max(200, width); this.height = Math.max(160, height); this.vr = vr; reset();
    }
    int titleHeight() { return vr ? 28 : 22; }
    int gripSize() { return vr ? 18 : 12; }
    boolean vr() { return vr; }
    List<Panel> order() { return List.copyOf(order); }
    Window window(Panel panel) { return windows.get(panel); }
    void reset() {
        captured = null; windows.clear(); order.clear();
        int paletteWidth = Math.min(260, Math.max(180, width / 3));
        add(Panel.CANVAS, paletteWidth + 14, 66, width - paletteWidth - 20, height - 72, false, false);
        add(Panel.PALETTE, 6, 66, paletteWidth, height - 72, false, false);
        add(Panel.STATUS, width - 286, height - 122, 280, 116, false, true);
        add(Panel.INSPECTOR, paletteWidth + 14, height - 28, 254, vr ? 174 : 150, true, false);
        add(Panel.CONTROLS, 6, 34, width - 12, vr ? 164 : 138, true, false);
    }
    private void add(Panel id, int x, int y, int w, int h, boolean collapsed, boolean pinned) {
        Window window = new Window(x, y, w, h, true, collapsed, pinned);
        windows.put(id, window); order.add(id); clamp(id);
    }
    final class Window {
        int x, y, width, height;
        boolean visible, collapsed, pinned;
        private Window(int x, int y, int width, int height, boolean visible, boolean collapsed, boolean pinned) {
            this.x = x; this.y = y; this.width = width; this.height = height;
            this.visible = visible; this.collapsed = collapsed; this.pinned = pinned;
        }
        Box frame() { return new Box(x, y, width, collapsed ? titleHeight() : height); }
        Box content() { return new Box(x + 4, y + titleHeight(), Math.max(1, width - 8), Math.max(1, height - titleHeight() - 4)); }
    }
    Panel hit(double x, double y) {
        for (int i = order.size() - 1; i >= 0; i--) {
            Panel panel = order.get(i); Window window = window(panel);
            if (window.visible && window.frame().contains(x, y)) return panel;
        }
        return null;
    }
    void front(Panel panel) { order.remove(panel); order.add(panel); }
    void show(Panel panel) { window(panel).visible = true; front(panel); }
    void toggle(Panel panel) { window(panel).visible = !window(panel).visible; if (window(panel).visible) front(panel); }
    void collapse(Panel panel) { window(panel).collapsed = !window(panel).collapsed; clamp(panel); }
    void pin(Panel panel) { window(panel).pinned = !window(panel).pinned; }
    boolean begin(Panel panel, double px, double py) {
        Window window = window(panel); Box frame = window.frame();
        if (!window.visible || !frame.contains(px, py)) return false;
        boolean resize = !window.collapsed && px >= frame.right() - gripSize() && py >= frame.bottom() - gripSize();
        if (!resize && py >= window.y + titleHeight()) return false;
        captured = panel; resizing = resize; startX = px; startY = py;
        startBox = new Box(window.x, window.y, window.width, window.height); front(panel); return true;
    }
    boolean drag(double px, double py) {
        if (captured == null) return false;
        Window window = window(captured);
        int dx = (int)Math.round(px - startX), dy = (int)Math.round(py - startY);
        if (resizing) { window.width = startBox.width + dx; window.height = startBox.height + dy; }
        else { window.x = startBox.x + dx; window.y = startBox.y + dy; }
        clamp(captured); return true;
    }
    boolean release() { boolean active = captured != null; captured = null; return active; }
    boolean captured() { return captured != null; }
    void viewport(int newWidth, int newHeight) {
        if (newWidth == width && newHeight == height) return;
        Snapshot normalized = snapshot(); width = Math.max(200, newWidth); height = Math.max(160, newHeight); restore(normalized);
    }
    private void clamp(Panel id) {
        Window window = window(id);
        int minWidth = id == Panel.CANVAS ? 180 : id == Panel.CONTROLS ? 260 : 180;
        int minHeight = switch (id) { case CONTROLS -> vr ? 164 : 138; case INSPECTOR -> vr ? 174 : 150; case STATUS -> 116; default -> 156; };
        window.width = Math.max(Math.min(width - 8, minWidth), Math.min(width - 8, window.width));
        window.height = Math.max(Math.min(height - DOCK_HEIGHT - 4, minHeight), Math.min(height - DOCK_HEIGHT - 4, window.height));
        window.x = Math.max(4, Math.min(width - window.width - 4, window.x));
        window.y = Math.max(DOCK_HEIGHT, Math.min(height - window.frame().height() - 4, window.y));
    }
    Snapshot snapshot() {
        Map<Panel, Saved> result = new EnumMap<>(Panel.class);
        windows.forEach((id, w) -> result.put(id, new Saved((double)w.x / width, (double)w.y / height,
                (double)w.width / width, (double)w.height / height, w.visible, w.collapsed, w.pinned)));
        return new Snapshot(result, order());
    }
    void restore(Snapshot snapshot) {
        if (snapshot == null || snapshot.windows == null) return;
        snapshot.windows.forEach((id, saved) -> {
            if (id == null || saved == null || !Double.isFinite(saved.x) || !Double.isFinite(saved.y)
                    || !Double.isFinite(saved.width) || !Double.isFinite(saved.height)) return;
            windows.put(id, new Window((int)Math.round(saved.x * width), (int)Math.round(saved.y * height),
                    (int)Math.round(saved.width * width), (int)Math.round(saved.height * height), saved.visible, saved.collapsed, saved.pinned));
            clamp(id);
        });
        if (snapshot.order != null) {
            order.clear();
            for (Panel id : snapshot.order) if (id != null && !order.contains(id)) order.add(id);
            for (Panel id : Panel.values()) if (!order.contains(id)) order.add(id);
        }
    }
}
