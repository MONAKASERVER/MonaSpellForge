package net.monacraft.spellforge.fabric;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.model.SpellModel.CircuitLibrary;
import net.monacraft.spellforge.model.SpellModel.CircuitSummary;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Searchable library with a dedicated selection inspector and persistent toolbar. */
final class ForgeLibraryScreen extends Screen {
    private final Screen parent;
    private final String token;
    private CircuitLibrary library;
    private String query = "", status = "魔術を有効化して、Rで選択・右クリックで発動できます";
    private boolean activeOnly;
    private int page;
    private UUID selected, deleteArmed;
    private long deleteDeadline;
    private EditBox search;
    ForgeLibraryScreen(Screen parent, CircuitLibrary library, String token) {
        super(Component.literal("魔術工房")); this.parent = parent; this.library = library; this.token = token;
        if (!library.message().isBlank()) status = library.message();
    }
    Screen parentScreen() { return parent; }
    void accept(SpellForgeProtocol.Frame frame) {
        if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_LIBRARY) {
            library = MonaSpellForgeClient.fromJson(frame.payload(), CircuitLibrary.class);
            if (!library.message().isBlank()) status = library.message();
            rebuildWidgets();
        } else if (frame.type() == SpellForgeProtocol.Type.ERROR) status = frame.payload().equals("INVALID_SESSION") ? "接続を更新しています。少し待って、もう一度操作してください" : "操作できませんでした: " + frame.payload();
    }
    private ForgeLibraryLayout layout() { return ForgeLibraryLayout.fit(width, height); }
    private int pw() { return layout().width(); }
    private int ph() { return layout().height(); }
    private int left() { return layout().x(); }
    private int top() { return layout().y(); }
    private boolean wide() { return layout().wide(); }
    private int listWidth() { return layout().listWidth(); }
    private int rows() { return layout().rows(); }
    private List<CircuitSummary> filtered() {
        return library.circuits().stream().filter(c -> !activeOnly || c.active())
                .filter(c -> c.name().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))).toList();
    }
    @Override protected void init() {
        int x = left(), y = top(), w = pw();
        var searchBounds = layout().search();
        search = new EditBox(font, searchBounds.x(), searchBounds.y(), searchBounds.width(), searchBounds.height(), Component.literal("魔術を検索"));
        search.setHint(Component.literal("名前で検索")); search.setValue(query); search.setMaxLength(64);
        search.setResponder(value -> { if (!value.equals(query)) { query = value; page = 0; rebuildWidgets(); if (search != null) { setFocused(search); search.setFocused(true); } } });
        addRenderableWidget(search);
        button(activeOnly ? "有効のみ" : "すべて", layout().filter(), () -> { activeOnly = !activeOnly; page = 0; rebuildWidgets(); });
        List<CircuitSummary> visible = filtered();
        int pages = Math.max(1, (visible.size() + rows() - 1) / rows()); page = Math.min(page, pages - 1);
        for (int i = 0, start = page * rows(); i < rows() && start + i < visible.size(); i++) {
            CircuitSummary entry = visible.get(start + i);
            String label = (entry.circuitId().equals(selected) ? "▶ " : "") + (entry.active() ? "● " : "") + entry.name();
            button(ForgeTheme.fit(font, label, listWidth() - 68), layout().rowSelect(i), () -> { selected = entry.circuitId(); deleteArmed = null; rebuildWidgets(); });
            button("命名", layout().rowRename(i), () -> MonaSpellForgeClient.requestRename(entry.circuitId(), this, token));
        }
        button("<", layout().pagination(0), () -> { page--; rebuildWidgets(); }).active = page > 0;
        button(">", layout().pagination(1), () -> { page++; rebuildWidgets(); }).active = page + 1 < pages;
        button("全文",layout().statusDetails(),()->minecraft.setScreen(new TextReportScreen(this,"操作結果・エラー全文",status)));
        button("新しい魔術", layout().footer(0), () -> MonaSpellForgeClient.requestCreate(this, token));
        button("R操作案内",layout().footer(1),()->{status="最大32件を有効化 / Rで選択 / R＋1〜4でページ切替 / 右クリックで発動";rebuildWidgets();});
        button("更新", layout().footer(2), () -> send(SpellForgeProtocol.Type.CIRCUIT_LIBRARY_REQ, null));
        button("閉じる", layout().footer(3), this::onClose);
        button("欠片工房",layout().footer(4),()->openWorkshop(0));
        button("ショップ",layout().footer(5),()->openWorkshop(3));
        button(wide() ? "選んだ魔術を編集" : "編集", layout().action(0),
                () -> send(SpellForgeProtocol.Type.CIRCUIT_OPEN_REQ, selected)).active = summary() != null;
        String toggle = wide() ? summary() != null && summary().active() ? "自動発動を無効化" : "自動発動を有効化" : "有効 / 無効";
        button(toggle, layout().action(1), () -> send(SpellForgeProtocol.Type.CIRCUIT_TOGGLE_REQ, selected)).active = summary() != null;
        button(deleteArmed != null ? "もう一度押して削除" : "魔術を削除", layout().action(2), this::delete).active = summary() != null;
        if (wide()) button("VS Code連携", layout().action(3), this::developer);
    }
    private void openWorkshop(int tab){MonaSpellForgeClient.requestWorkshop(this,token,tab);}
    void workshopStatus(String message){status=message;}
    private Button button(String text, ForgeLibraryLayout.Rect rect, Runnable action) {
        Button result = addRenderableWidget(Button.builder(Component.literal(ForgeTheme.fit(font, text, rect.width() - 8)), b -> action.run())
                .bounds(rect.x(), rect.y(), rect.width(), rect.height()).build());
        result.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(text)));
        return result;
    }

    private CircuitSummary summary() { return library.circuits().stream().filter(c -> c.circuitId().equals(selected)).findFirst().orElse(null); }
    private void delete() {
        if (selected == null) return;
        if (!selected.equals(deleteArmed) || System.currentTimeMillis() > deleteDeadline) {
            deleteArmed = selected; deleteDeadline = System.currentTimeMillis() + 5000; status = "5秒以内にもう一度押すと削除します"; rebuildWidgets(); return;
        }
        send(SpellForgeProtocol.Type.CIRCUIT_DELETE_REQ, selected); deleteArmed = null;
    }
    private void developer() {
        String code = ArcSysDeveloperBridge.start(minecraft, token);
        minecraft.keyboardHandler.setClipboard(code); status = "VS Code接続コード: " + code;
    }
    private void send(SpellForgeProtocol.Type type, UUID id) { MonaSpellForgeClient.send(new SpellForgeProtocol.Frame(type, UUID.randomUUID(), token, id, 0, "")); }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = left(), y = top(), w = pw(), h = ph();
        g.fill(0, 0, width, height, ForgeTheme.BACKDROP); ForgeTheme.panel(g, x, y, w, h);
        ForgeTheme.title(g, font, "魔術工房 / 術式ライブラリ", "作る → 有効化 → Rで選択 → 右クリックで発動", x, y, w);
        if (wide()) {
            int dx = x + w - 210;
            g.fill(dx - 8, y + 50, x + w - 12, y + h - 86, ForgeTheme.INSET);
            CircuitSummary entry = summary();
            text(g, entry == null ? "魔術を選択" : entry.name(), dx + 7, y + 65, 184, ForgeTheme.ACCENT);
            text(g, entry == null ? "左の一覧から選んでください" : "ノード " + entry.nodeCount() + " / 配線 " + entry.edgeCount(), dx + 7, y + 90, 184, ForgeTheme.TEXT);
            text(g, entry == null ? "" : "Revision " + entry.revision(), dx + 7, y + 109, 184, ForgeTheme.MUTED);
            text(g, entry == null ? "" : entry.active() ? "自動発動: 有効" : "自動発動: 無効", dx + 7, y + 128, 184, ForgeTheme.SUCCESS);
        }
        if (filtered().isEmpty()) text(g, "該当する魔術がありません", x + 22, y + 94, listWidth() - 20, ForgeTheme.MUTED);
        text(g, filtered().size() + " 件 / " + (page + 1) + " ページ", x + 76, layout().paginationY() + 6, listWidth() - 76, ForgeTheme.MUTED);
        text(g, status, x + 12, y + h - 22, w - 86, ForgeTheme.MUTED);
        super.extractRenderState(g, mx, my, delta);
    }
    private void text(GuiGraphicsExtractor g, String text, int x, int y, int w, int color) { g.text(font, Component.literal(ForgeTheme.fit(font, text.replaceAll("\\R"," "), w)), x, y, color, false); }
    void requestRefresh() { send(SpellForgeProtocol.Type.CIRCUIT_LIBRARY_REQ, null); }
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event) { return MovementWhileEditing.consumes(event) || super.keyPressed(event); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
