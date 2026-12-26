package net.monacraft.spellforge.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class ForgeEquipmentScreen extends Screen {
    private final Screen parent;
    private final String token;
    private JsonObject equipment;
    private String query = "", status = "装備を読み込んでいます…";
    private int page;
    private boolean requested, pending, stoneTab;
    private long requestedAt;
    ForgeEquipmentScreen(Screen parent, String token) { super(Component.literal("魔術装備")); this.parent = parent; this.token = token; }
    private int pw() { return Math.min(800, width - 16); }
    private int ph() { return Math.min(530, height - 16); }
    private int x() { return (width - pw()) / 2; }
    private int y() { return (height - ph()) / 2; }
    private int rows() { return Math.max(1, (ph() - 199) / 25); }
    @Override protected void init() {
        int x = x(), y = y(), w = pw();
        button("戻る", x + w - 64, y + ph() - 30, 52, this::onClose).active = true;
        button("装備を再読込", x + 12, y + ph() - 30, 100, this::request).active = true;
        if (!requested) { requested = true; request(); }
        if (equipment == null || value("instanceId").isBlank()) return;
        int bw = Math.min(160, (w - 28) / 3);
        if (value("kind").equals("PHILOSOPHERS_STONE")) {
            button(stoneTab ? "術式管理" : "魔力・属性", x + w - 112, y + 50, 100, () -> { stoneTab = !stoneTab; rebuildWidgets(); }).active = true;
        }
        if (value("kind").equals("PHILOSOPHERS_STONE") && stoneTab) {
            button("100MP貯蔵", x + 12, y + 83, bw, () -> action("deposit", ""));
            button("100MP取出", x + 16 + bw, y + 83, bw, () -> action("withdraw", ""));
            button("属性を変更", x + 20 + bw * 2, y + 83, bw, () -> action("element", ""));
            return;
        }
        int boundY = y + 81;
        int i = 0;
        for (var e : equipment.getAsJsonArray("bound")) {
            JsonObject entry = e.getAsJsonObject(); int slot = i++;
            int rowW = (w - 24) / Math.max(1, equipment.getAsJsonArray("bound").size());
            button(ForgeTheme.fit(font, (slot + 1) + ". " + entry.get("name").getAsString() + " ×", rowW - 8), x + 12 + slot * rowW, boundY, rowW - 3,
                    () -> action("remove", entry.get("circuitId").getAsString()));
        }
        EditBox search = new EditBox(font, x + 12, y + 111, w - 24, 20, Component.literal("登録する術式を検索"));
        search.setHint(Component.literal("登録する術式を名前で検索")); search.setValue(query);
        search.setResponder(value -> { if (!value.equals(query)) { query = value; page = 0; rebuildWidgets();
            for (var widget : children()) if (widget instanceof EditBox next) { setFocused(next); next.setFocused(true); break; }
        } });
        addRenderableWidget(search);
        List<JsonObject> available = new ArrayList<>();
        for (var e : equipment.getAsJsonArray("available")) {
            JsonObject entry = e.getAsJsonObject();
            if (entry.get("name").getAsString().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) available.add(entry);
        }
        int pages = Math.max(1, (available.size() + rows() - 1) / rows()); page = Math.min(page, pages - 1);
        for (i = 0; i < rows() && page * rows() + i < available.size(); i++) {
            JsonObject entry = available.get(page * rows() + i);
            button(ForgeTheme.fit(font, "+ " + entry.get("name").getAsString(), w - 40), x + 12, y + 139 + i * 25, w - 24,
                    () -> action("bind", entry.get("circuitId").getAsString()));
        }
        button("<", x + 122, y + ph() - 30, 24, () -> { page--; rebuildWidgets(); }).active = page > 0 && !pending;
        button(">", x + 150, y + ph() - 30, 24, () -> { page++; rebuildWidgets(); }).active = page + 1 < pages && !pending;
    }
    private Button button(String label, int x, int y, int w, Runnable run) {
        Button b = addRenderableWidget(Button.builder(Component.literal(label), ignored -> run.run()).bounds(x, y, w, 20).build());
        b.active = !pending; return b;
    }
    private void request() { pending = true; requestedAt = System.currentTimeMillis(); send(SpellForgeProtocol.Type.EQUIPMENT_MANAGE_REQ, ""); }
    private void action(String action, String circuit) {
        if (pending || equipment == null) return;
        JsonObject request = new JsonObject(); request.addProperty("instanceId", value("instanceId"));
        request.addProperty("action", action); request.addProperty("circuitId", circuit);
        pending = true; requestedAt = System.currentTimeMillis(); send(SpellForgeProtocol.Type.EQUIPMENT_MANAGE_ACTION, request.toString()); rebuildWidgets();
    }
    @Override public void tick() { if (pending && System.currentTimeMillis() - requestedAt > 8000) { pending = false; status = "応答がありません。装備を再読込してください"; rebuildWidgets(); } }
    private void send(SpellForgeProtocol.Type type, String payload) { MonaSpellForgeClient.send(new SpellForgeProtocol.Frame(type, UUID.randomUUID(), token, null, 0, payload)); }
    void accept(SpellForgeProtocol.Frame frame) {
        if (frame.type() == SpellForgeProtocol.Type.EQUIPMENT_MANAGE_DATA) {
            equipment = JsonParser.parseString(frame.payload()).getAsJsonObject(); status = value("message"); pending = false; rebuildWidgets();
        } else if (frame.type() == SpellForgeProtocol.Type.ERROR) { pending = false; status = frame.payload(); rebuildWidgets(); }
    }
    private String value(String key) { return equipment != null && equipment.has(key) ? equipment.get(key).getAsString() : ""; }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = x(), y = y(), w = pw(), h = ph();
        g.fill(0, 0, width, height, ForgeTheme.BACKDROP); ForgeTheme.panel(g, x, y, w, h);
        ForgeTheme.title(g, font, "魔術工房 / 装備管理", "登録済みの枠を押すと解除。下の術式を押すと登録・更新します", x, y, w);
        text(g, equipment == null ? "読み込み中" : value("equipmentName") + "  術式枠 " + (equipment.has("bound") ? equipment.getAsJsonArray("bound").size() : 0) + "/" + value("capacity"), x + 12, y + 55, w - 24, ForgeTheme.ACCENT);
        if (value("kind").equals("PHILOSOPHERS_STONE")) text(g, "段階 " + value("stage") + " / MP " + value("storedMana") + "/" + value("manaCapacity") + " / " + value("element"), x + 12, y + 70, w - 24, ForgeTheme.MUTED);
        text(g, status, x + 12, y + h - 51, w - 24, ForgeTheme.MUTED);
        super.extractRenderState(g, mx, my, delta);
    }
    private void text(GuiGraphicsExtractor g, String s, int x, int y, int w, int color) { g.text(font, Component.literal(ForgeTheme.fit(font, s, w)), x, y, color, false); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event) { return MovementWhileEditing.consumes(event) || super.keyPressed(event); }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
