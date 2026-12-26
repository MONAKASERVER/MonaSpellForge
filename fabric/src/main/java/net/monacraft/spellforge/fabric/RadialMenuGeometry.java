package net.monacraft.spellforge.fabric;

final class RadialMenuGeometry {
    static double angle(int index, int count) { return -Math.PI / 2 + Math.PI * 2 * index / count; }
    static int radius(int width, int height) { return Math.max(62, Math.min(108, (Math.min(width, height) - 72) / 2)); }
    static int index(double mx, double my, int cx, int cy, int radius, int count) {
        double dx = mx - cx, dy = my - cy, distance = Math.hypot(dx, dy);
        if (count < 1 || distance < radius * .58 || distance > radius + 24) return -1;
        double step = Math.PI * 2 / count;
        return Math.floorMod((int)Math.floor((Math.atan2(dy, dx) + Math.PI / 2 + step / 2) / step), count);
    }
    private RadialMenuGeometry() {}
}
