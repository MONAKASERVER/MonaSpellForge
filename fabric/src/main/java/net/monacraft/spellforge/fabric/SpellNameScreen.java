package net.monacraft.spellforge.fabric;

import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import java.util.UUID;

/** Names a complete draft using the existing revision-checked server save protocol. */
final class SpellNameScreen extends Screen {
    private final Screen parent;
    private final Circuit circuit;
    private final String token;
    private String value, status = "名前を入力して「保存」を押してください";
    private EditBox input;
    private Button save;
    private UUID request;
    private long sentAt;
    SpellNameScreen(Screen parent, Circuit circuit, String token) {
        super(Component.literal("魔術の命名・変更")); this.parent = parent; this.circuit = circuit; this.token = token; value = circuit.name();
    }
    @Override protected void init() {
        int w = Math.min(360, width - 24), x = (width - w) / 2, y = height / 2 - 32;
        input = new EditBox(font, x + 12, y, w - 24, 24, Component.literal("魔術名"));
        input.setMaxLength(64); input.setValue(value);
        input.setResponder(text -> { value = text; updateSave(); }); addRenderableWidget(input);
        save = addRenderableWidget(Button.builder(Component.literal("保存"), b -> submit()).bounds(x + 12, y + 42, (w - 30) / 2, 22).build());
        addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose()).bounds(x + 18 + (w - 30) / 2, y + 42, (w - 30) / 2, 22).build());
        setFocused(input); input.setHighlightPos(0); updateSave();
        VivecraftCompat.focusTextInput();
    }
    private void updateSave() { if (save != null) save.active = request == null && !value.isBlank() && value.codePoints().noneMatch(Character::isISOControl); }
    private void submit() {
        if (save == null || !save.active) return;
        if (!MonaSpellForgeClient.connected()) { status = "サーバーに接続されていないため保存できません"; return; }
        Circuit named = new Circuit(circuit.circuitId(), circuit.ownerId(), value.strip(), circuit.revision(), circuit.schemaVersion(), circuit.nodes(), circuit.edges(), circuit.createdAt(), circuit.updatedAt());
        request = UUID.randomUUID(); sentAt = System.currentTimeMillis(); updateSave(); status = "サーバーへ保存中…";
        MonaSpellForgeClient.send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.SAVE_REQ, request, token, circuit.circuitId(), circuit.revision(), MonaSpellForgeClient.json(named)));
    }
    boolean accept(SpellForgeProtocol.Frame frame) {
        if (request == null || !request.equals(frame.requestId())) return false;
        if (frame.type() == SpellForgeProtocol.Type.SAVE_RESULT) {
            try {
                var result = JsonParser.parseString(frame.payload()).getAsJsonObject();
                if (!result.has("saved") || !result.get("saved").getAsBoolean() || !result.has("circuit")) {
                    status = "保存できませんでした: " + (result.has("message") ? result.get("message").getAsString() : "応答を確認できません");
                    request = null; updateSave(); return true;
                }
                Circuit confirmed = MonaSpellForgeClient.gson().fromJson(result.get("circuit"), Circuit.class);
                if (confirmed == null || !circuit.circuitId().equals(confirmed.circuitId()) || !circuit.ownerId().equals(confirmed.ownerId())) {
                    request = null; status = "保存対象の応答が一致しません。一覧を更新して確認してください"; updateSave(); return true;
                }
                MonaSpellForgeClient.acceptNamedCircuit(frame);
                minecraft.setScreen(parent);
                if (parent instanceof ForgeLibraryScreen library) library.requestRefresh();
            } catch (RuntimeException e) { request = null; status = "保存結果を読み取れませんでした。一覧を更新して確認してください"; updateSave(); }
            return true;
        }
        if (frame.type() == SpellForgeProtocol.Type.CONFLICT || frame.type() == SpellForgeProtocol.Type.ERROR) {
            status = frame.type() == SpellForgeProtocol.Type.CONFLICT ? "更新が競合しました。取消後に開き直してください" : "保存できませんでした: " + frame.payload();
            request = null; updateSave(); return true;
        }
        return false;
    }
    @Override public void tick() { if (request != null && System.currentTimeMillis() - sentAt > 15000) { status = "応答待ちです。再保存せず、取消後に一覧を更新して確認できます"; } }
    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) { submit(); return true; }
        return super.keyPressed(event);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int w = Math.min(360, width - 24), x = (width - w) / 2, y = height / 2 - 72;
        g.fill(0, 0, width, height, 0x80080F14); ForgeTheme.panel(g, x, y, w, 156);
        text(g, "魔術の命名・変更", x + 12, y + 14, w - 24, ForgeTheme.ACCENT);
        text(g, value.length() + " / 64文字", x + 12, y + 70, w - 24, ForgeTheme.MUTED);
        text(g, status, x + 12, y + 122, w - 24, ForgeTheme.TEXT);
        super.extractRenderState(g, mx, my, delta);
    }
    private void text(GuiGraphicsExtractor g, String text, int x, int y, int w, int color) {
        g.pose().pushMatrix(); g.pose().translate(x, y); g.text(font, Component.literal(ForgeTheme.fit(font, text, w)), 0, 0, color, false); g.pose().popMatrix();
    }
    @Override public void onClose() { minecraft.setScreen(parent); if (request != null && parent instanceof ForgeLibraryScreen library) library.requestRefresh(); }
    @Override public boolean isPauseScreen() { return false; }
}
