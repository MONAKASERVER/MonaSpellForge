package net.monacraft.spellforge.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Hold the configured key, point at a spell, and release to select it. */
final class RadialSpellScreen extends Screen {
    private static final int[] COLORS = {
            0xC8D95757, 0xC8DB8A52, 0xC8D5C354, 0xC878B86A,
            0xC858B8A8, 0xC85A9FCB, 0xC87E80D0, 0xC8B77BC4
    };
    private final Screen parent;
    private final String token;
    private String instanceId = "";
    private String equipmentName = "魔術装備";
    private List<Entry> entries = List.of();
    private int selected = -1;
    private boolean ready;
    private boolean sent;
    private final boolean clickToSelect = VivecraftCompat.active();

    RadialSpellScreen(Screen parent, String token) {
        super(Component.literal("魔術選択"));
        this.parent = parent;
        this.token = token;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        if (!clickToSelect && !MonaSpellForgeClient.radialKeyDown()) commit();
    }
    private void commit() {
            if (ready && selected >= 0 && !sent) {
                sent = true;
                JsonObject request = new JsonObject();
                request.addProperty("instanceId", instanceId);
                request.addProperty("circuitId", entries.get(selected).id());
                MonaSpellForgeClient.send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EQUIPMENT_RING_SELECT,
                        UUID.randomUUID(), token, null, 0, request.toString()));
            }
            onClose();
    }
    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (clickToSelect && event.button() == 0 && ready) {
            int radius = Math.min(142, Math.max(88, Math.min(width, height) / 3));
            int index = hoverIndex((int)event.x(), (int)event.y(), width / 2, height / 2, Math.max(42, radius / 3), radius);
            if (index >= 0) { selected = index; commit(); }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    void accept(SpellForgeProtocol.Frame frame) {
        if (frame.type() != SpellForgeProtocol.Type.EQUIPMENT_RING_DATA) return;
        try {
            JsonObject data = JsonParser.parseString(frame.payload()).getAsJsonObject();
            instanceId = data.get("instanceId").getAsString();
            equipmentName = data.get("equipmentName").getAsString();
            List<Entry> parsed = new ArrayList<>();
            for (var element : data.getAsJsonArray("spells")) {
                JsonObject spell = element.getAsJsonObject();
                parsed.add(new Entry(spell.get("circuitId").getAsString(), spell.get("name").getAsString()));
            }
            entries = List.copyOf(parsed);
            selected = Math.floorMod(data.has("selectedIndex") ? data.get("selectedIndex").getAsInt() : 0, Math.max(1, entries.size()));
            ready = !entries.isEmpty();
        } catch (RuntimeException ignored) {
            ready = false;
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0x38000000);
        int cx = width / 2, cy = height / 2;
        int radius = Math.min(142, Math.max(88, Math.min(width, height) / 3));
        int inner = Math.max(42, radius / 3);
        if (ready) {
            int hovered = hoverIndex(mouseX, mouseY, cx, cy, inner, radius);
            if (hovered >= 0) selected = hovered;
            for (int i = 0; i < entries.size(); i++) drawSector(graphics, cx, cy, inner, radius, i, entries.size(), i == selected);
            graphics.fill(cx - inner + 2, cy - inner + 2, cx + inner - 2, cy + inner - 2, 0xE91A2029);
            graphics.centeredText(font, Component.literal(selected >= 0 ? entries.get(selected).name() : equipmentName), cx, cy - 4, 0xFFFFFFFF);
            graphics.centeredText(font, Component.literal(equipmentName), cx, cy + 12, 0xFFB8C5D2);
            for (int i = 0; i < entries.size(); i++) {
                double angle = angleFor(i, entries.size());
                int tx = cx + (int)(Math.cos(angle) * (inner + radius) / 2);
                int ty = cy + (int)(Math.sin(angle) * (inner + radius) / 2);
                graphics.centeredText(font, Component.literal(ForgeTheme.fit(font, entries.get(i).name(), Math.max(45, radius - inner))), tx, ty - 4,
                        i == selected ? 0xFFFFFFFF : 0xFFE4E8ED);
            }
            graphics.centeredText(font, Component.literal(clickToSelect ? "トリガーで選択 / 戻るで閉じる" : "キーを離すと選択"), cx, Math.min(height - 18, cy + radius + 12), ForgeTheme.TEXT);
        } else {
            graphics.fill(cx - 86, cy - 28, cx + 86, cy + 28, 0xE91A2029);
            graphics.centeredText(font, Component.literal("複数の魔術を登録した装備をメインハンドに持ってください"), cx, cy - 4, 0xFFFFFFFF);
            graphics.centeredText(font, Component.literal(clickToSelect ? "戻る（Esc）で閉じます" : "キーを離すと閉じます"), cx, cy + 12, 0xFFB8C5D2);
        }
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private int hoverIndex(int mx, int my, int cx, int cy, int inner, int outer) {
        double dx = mx - cx, dy = my - cy;
        double distance = Math.sqrt(dx * dx + dy * dy);
        if (distance < inner || distance > outer) return -1;
        double angle = Math.atan2(dy, dx);
        double step = Math.PI * 2 / entries.size();
        return Math.floorMod((int)Math.floor((angle + Math.PI / 2 + step / 2) / step), entries.size());
    }

    private void drawSector(GuiGraphicsExtractor graphics, int cx, int cy, int inner, int outer,
                            int index, int count, boolean active) {
        double step = Math.PI * 2 / count;
        double center = angleFor(index, count);
        double half = step / 2 - 0.025;
        int startY = cy - outer, endY = cy + outer;
        int color = COLORS[index % COLORS.length];
        if (active) color |= 0x20000000;
        for (int y = startY; y <= endY; y += 2) {
            double dy = y - cy;
            double outerX = Math.sqrt(Math.max(0, outer * outer - dy * dy));
            int run = -1;
            for (int x = cx - (int)outerX; x <= cx + outerX; x += 2) {
                double dx = x - cx;
                double distance = dx * dx + dy * dy;
                double angle = Math.atan2(dy, dx);
                double diff = Math.atan2(Math.sin(angle - center), Math.cos(angle - center));
                boolean inside = distance >= inner * inner && distance <= outer * outer && Math.abs(diff) <= half;
                if (inside && run < 0) run = x;
                else if (!inside && run >= 0) { graphics.fill(run, y, x, y + 2, color); run = -1; }
            }
            if (run >= 0) graphics.fill(run, y, cx + (int)outerX + 1, y + 2, color);
        }
    }

    private static double angleFor(int index, int count) { return -Math.PI / 2 + Math.PI * 2 * index / count; }
    @Override public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }
    private record Entry(String id, String name) {}
}
