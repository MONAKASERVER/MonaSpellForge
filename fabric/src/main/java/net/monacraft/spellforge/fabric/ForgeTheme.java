package net.monacraft.spellforge.fabric;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Shared workshop shell for library, equipment, circuit and ArcSys screens. */
final class ForgeTheme {
    static final int BACKDROP = 0x65050D18, PANEL = 0xCF0B2936, INSET = 0xB6071926;
    static final int LINE = 0xAA69CCE5, TEXT = 0xFFF0FBFF, MUTED = 0xFF9EBBC7;
    static final int ACCENT = 0xFF8DE2F6, SUCCESS = 0xFF8EC8A7, ERROR = 0xFFF08D85;
    static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL);
        g.fill(x, y, x + w, y + 1, LINE);
        g.fill(x, y + h - 1, x + w, y + h, LINE);
        g.fill(x, y, x + 1, y + h, LINE);
        g.fill(x + w - 1, y, x + w, y + h, LINE);
    }
    static void title(GuiGraphicsExtractor g, Font font, String text, String hint, int x, int y, int w) {
        g.fill(x, y, x + w, y + 42, INSET);
        g.fill(x + 12, y + 10, x + 15, y + 31, ACCENT);
        g.text(font, Component.literal(text), x + 23, y + 9, TEXT, false);
        g.text(font, Component.literal(fit(font, hint, w - 40)), x + 23, y + 24, MUTED, false);
    }
    static String fit(Font font, String value, int pixels) {
        if (pixels <= 0) return "";
        if (font.width(value) <= pixels) return value;
        return font.plainSubstrByWidth(value, Math.max(0, pixels - font.width("…"))) + "…";
    }
    private ForgeTheme() {}
}
