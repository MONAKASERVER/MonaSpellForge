package net.monacraft.spellforge.fabric;

/** Cached antialiased ARGB annulus; transparent gaps keep the world visible. */
final class RingRasterizer {
    static int[] render(int size, int count, int selected) {
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int a = 0, r = 0, g = 0, b = 0;
            for (int sy = 0; sy < 2; sy++) for (int sx = 0; sx < 2; sx++) {
                int c = sample((x + (sx + .5) / 2) / size * 2 - 1, (y + (sy + .5) / 2) / size * 2 - 1, count, selected);
                int alpha = c >>> 24;
                a += alpha; r += ((c >>> 16) & 255) * alpha; g += ((c >>> 8) & 255) * alpha; b += (c & 255) * alpha;
            }
            pixels[y * size + x] = a == 0 ? 0 : ((a / 4) << 24) | ((r / a) << 16) | ((g / a) << 8) | (b / a);
        }
        return pixels;
    }
    static int sample(double x, double y, int count, int selected) {
        double radius = Math.hypot(x, y);
        if (radius > 1) return 0;
        if (radius < .50) return radius > .486 ? 0x807A8F89 : 0xCC111D22;
        if (radius < .64 || count < 1) return 0;
        double step = Math.PI * 2 / count;
        int index = Math.floorMod((int)Math.floor((Math.atan2(y, x) + Math.PI / 2 + step / 2) / step), count);
        double center = RadialMenuGeometry.angle(index, count);
        double diff = Math.abs(Math.atan2(Math.sin(Math.atan2(y, x) - center), Math.cos(Math.atan2(y, x) - center)));
        if (diff > step / 2 - .035 && count > 1) return 0;
        boolean border = radius > .982 || radius < .66 || (count > 1 && diff > step / 2 - .053);
        return index == selected ? (border ? 0xFFE7C778 : 0xD94B4937) : (border ? 0xA36D8E87 : 0xC6192B31);
    }
    private RingRasterizer() {}
}
