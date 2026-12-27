package net.monacraft.spellforge.fabric;

import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.CustomCircuitView;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/** Read-only graph. There is deliberately no save, edit, item, or embedding operation here. */
final class CustomCircuitScreen extends Screen {
  private final Screen parent;
  private final String token;
  private final UUID instance;
  private UUID request;
  private boolean probing;
  private long requestedAt;
  private CustomCircuitView view;
  private String status = "保存された内部回路を取得しています…";
  private double zoom = 1, panX, panY;
  private boolean dragging;
  private final Map<UUID, Box> boxes = new LinkedHashMap<>();

  record Box(double x, double y) {
    boolean hit(double px, double py) {
      return px >= x && px <= x + 136 && py >= y && py <= y + 66;
    }
  }

  CustomCircuitScreen(Screen parent, String token, UUID instance) {
    super(Component.literal("創造欠片の内部回路（閲覧専用）"));
    this.parent = parent;
    this.token = token;
    this.instance = instance;
  }

  @Override
  protected void init() {
    addRenderableWidget(
        Button.builder(Component.literal("全体表示"), b -> fit())
            .bounds(10, height - 31, 90, 21)
            .build());
    addRenderableWidget(
        Button.builder(
                Component.literal("状態の全文"),
                b -> minecraft.setScreen(new TextReportScreen(this, "内部回路の表示状態", status)))
            .bounds(106, height - 31, 94, 21)
            .build());
    addRenderableWidget(
        Button.builder(Component.literal("再取得"), b -> load())
            .bounds(206, height - 31, 70, 21)
            .build());
    addRenderableWidget(
        Button.builder(Component.literal("戻る"), b -> onClose())
            .bounds(width - 90, height - 31, 80, 21)
            .build());
    if (request == null) load();
    else if (view != null) fit();
  }

  private void load() {
    probing = true;
    request = UUID.randomUUID();
    requestedAt = System.currentTimeMillis();
    status = "接続先の内部回路表示機能を確認しています…";
    try {
      MonaSpellForgeClient.send(
          new Frame(
              Type.HELLO,
              request,
              MonaSpellForgeClient.currentSessionToken(token),
              null,
              0,
              ClientPlatform.get().loader() + "-26.1.2;fragments=210;magic-equipment=0"));
    } catch (RuntimeException e) {
      status = "内部回路を取得できません: " + e.getMessage();
    }
  }

  boolean accept(Frame frame) {
    if (request == null
        || !request.equals(frame.requestId())
        || frame.type() != Type.CUSTOM_CIRCUIT_DATA
            && frame.type() != Type.ERROR
            && frame.type() != Type.HELLO_ACK) return false;
    requestedAt = 0;
    if (frame.type() == Type.HELLO_ACK) {
      if (!probing) return true;
      probing = false;
      if (!frame.payload().contains("custom-view=1")) {
        status = "この接続先は内部回路の表示に未対応です。サーバー側alpha.50以降が必要です";
        return true;
      }
      request = UUID.randomUUID();
      requestedAt = System.currentTimeMillis();
      status = "保存された内部回路を取得しています…";
      MonaSpellForgeClient.send(
          new Frame(
              Type.CUSTOM_CIRCUIT_REQ,
              request,
              frame.sessionToken(),
              null,
              0,
              instance.toString()));
      return true;
    }
    if (frame.type() == Type.ERROR) {
      view = null;
      status = frame.payload();
      return true;
    }
    try {
      var data = MonaSpellForgeClient.fromJson(frame.payload(), CustomCircuitView.class);
      if (data == null
          || !instance.equals(data.instanceId())
          || data.circuit() == null
          || data.circuit().nodes().size() > 25) throw new IllegalArgumentException("表示データが一致しません");
      view = data;
      status =
          data.name()
              + " v"
              + data.revision()
              + " / "
              + data.circuit().nodes().size()
              + "ノード・"
              + data.circuit().edges().size()
              + "配線 / 閲覧専用";
      layout();
      fit();
    } catch (RuntimeException e) {
      view = null;
      status = "内部回路の表示データを確認できません: " + e.getMessage();
    }
    return true;
  }

  private void layout() {
    boxes.clear();
    if (view == null) return;
    var ns = view.circuit().nodes();
    boolean same = ns.stream().map(n -> n.uiX() + "," + n.uiY()).distinct().count() <= 1;
    for (var n : ns)
      boxes.put(
          n.nodeId(),
          new Box(
              same ? n.slotIndex() % 5 * 180 : n.uiX() * 180,
              same ? n.slotIndex() / 5 * 110 : n.uiY() * 110));
  }

  private void fit() {
    if (boxes.isEmpty()) return;
    double minX = boxes.values().stream().mapToDouble(Box::x).min().orElse(0),
        maxX = boxes.values().stream().mapToDouble(b -> b.x() + 136).max().orElse(136),
        minY = boxes.values().stream().mapToDouble(Box::y).min().orElse(0),
        maxY = boxes.values().stream().mapToDouble(b -> b.y() + 66).max().orElse(66);
    zoom =
        Math.clamp(
            Math.min((width - 44) / (maxX - minX), (height - 130) / (maxY - minY)), .02, 1.3);
    panX = width / 2. - (minX + maxX) / 2 * zoom;
    panY = 55 + (height - 110) / 2. - (minY + maxY) / 2 * zoom;
  }

  private double portY(CircuitNode n, String id) {
    var def = FragmentCatalog.defaults().get(n.fragmentId());
    if (def == null) return 33;
    var port = def.port(id);
    if (port == null) return 33;
    var same = def.ports().stream().filter(p -> p.direction() == port.direction()).toList();
    return 24 + (same.indexOf(port) + 1) * (38.0 / (same.size() + 1));
  }

  private void line(GuiGraphicsExtractor g, double x1, double y1, double x2, double y2, int color) {
    int steps = (int) Math.min(2048, Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)));
    for (int i = 0; i <= steps; i++) {
      double t = steps == 0 ? 0 : (double) i / steps;
      int x = (int) (panX + (x1 + (x2 - x1) * t) * zoom),
          y = (int) (panY + (y1 + (y2 - y1) * t) * zoom);
      g.fill(x, y, x + 2, y + 2, color);
    }
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    g.fill(0, 0, width, height, 0xFF0D1A22);
    g.text(font, title, 12, 10, ForgeTheme.ACCENT, false);
    g.text(font, ForgeTheme.fit(font, status, width - 24), 12, 25, ForgeTheme.TEXT, false);
    if (requestedAt > 0 && System.currentTimeMillis() - requestedAt > 10000) {
      requestedAt = 0;
      status = "応答がありません。サーバー側alpha.50以降と接続を確認し、再取得してください";
    }
    g.text(font, "クリック: ノード詳細 / ホイール: 拡大縮小 / 背景ドラッグ: 移動", 12, 39, ForgeTheme.MUTED, false);
    g.enableScissor(6, 55, width - 6, height - 40);
    if (view != null) {
      var circuit = view.circuit();
      var ns = new HashMap<UUID, CircuitNode>();
      circuit.nodes().forEach(n -> ns.put(n.nodeId(), n));
      for (var e : circuit.edges()) {
        var a = boxes.get(e.sourceNodeId());
        var b = boxes.get(e.targetNodeId());
        if (a == null || b == null) continue;
        line(
            g,
            a.x() + 136,
            a.y() + portY(ns.get(e.sourceNodeId()), e.sourcePortId()),
            b.x(),
            b.y() + portY(ns.get(e.targetNodeId()), e.targetPortId()),
            e.sourcePortId().startsWith("exec") ? 0xFFF1B35D : 0xFF72CFE0);
      }
      g.pose().pushMatrix();
      g.pose().translate((float) panX, (float) panY);
      g.pose().scale((float) zoom);
      for (var n : circuit.nodes()) {
        var b = boxes.get(n.nodeId());
        int x = (int) b.x(), y = (int) b.y();
        g.fill(x, y, x + 136, y + 66, 0xFF526D7A);
        g.fill(x + 2, y + 2, x + 134, y + 64, 0xFF24303C);
        g.fill(x + 2, y + 2, x + 134, y + 21, 0xFF30616D);
        g.text(
            font,
            ForgeTheme.fit(font, FragmentPresentation.get(n.fragmentId()).plainName(), 126),
            x + 5,
            y + 6,
            ForgeTheme.TEXT,
            false);
        g.text(
            font,
            "Lv." + n.level() + " / #" + (n.slotIndex() + 1),
            x + 6,
            y + 30,
            ForgeTheme.MUTED,
            false);
        g.text(
            font,
            ForgeTheme.fit(font, n.fragmentId(), 124),
            x + 6,
            y + 46,
            ForgeTheme.MUTED,
            false);
        var def = FragmentCatalog.defaults().get(n.fragmentId());
        if (def != null)
          for (var port : def.ports()) {
            int px = port.direction() == Direction.INPUT ? x : x + 136,
                py = y + (int) portY(n, port.id());
            g.fill(
                px - 2,
                py - 2,
                px + 3,
                py + 3,
                port.type() == PortType.EXEC ? 0xFFF1B35D : 0xFF72CFE0);
          }
      }
      g.pose().popMatrix();
    }
    g.disableScissor();
    super.extractRenderState(g, mx, my, delta);
  }

  private String details(CircuitNode n) {
    var sb =
        new StringBuilder(
            FragmentPresentation.get(n.fragmentId()).plainName()
                + "\nID: "
                + n.fragmentId()
                + " / Lv."
                + n.level()
                + "\n\n設定\n");
    n.parameters().forEach((k, v) -> sb.append(k).append(": ").append(v).append('\n'));
    sb.append("\n接続\n");
    for (var e : view.circuit().edges())
      if (e.sourceNodeId().equals(n.nodeId()) || e.targetNodeId().equals(n.nodeId()))
        sb.append(e.sourceNodeId())
            .append(" / ")
            .append(e.sourcePortId())
            .append(" → ")
            .append(e.targetNodeId())
            .append(" / ")
            .append(e.targetPortId())
            .append('\n');
    return sb.toString();
  }

  @Override
  public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
    if (super.mouseClicked(event, twice)) return true;
    if (event.y() < 55 || event.y() > height - 40) return false;
    if (event.button() == 0 && view != null) {
      double px = (event.x() - panX) / zoom, py = (event.y() - panY) / zoom;
      for (var n : view.circuit().nodes())
        if (boxes.get(n.nodeId()).hit(px, py)) {
          minecraft.setScreen(new TextReportScreen(this, "内部ノードの詳細", details(n)));
          return true;
        }
    }
    dragging = true;
    return true;
  }

  @Override
  public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
    if (dragging) {
      panX += dx;
      panY += dy;
      return true;
    }
    return super.mouseDragged(event, dx, dy);
  }

  @Override
  public boolean mouseReleased(MouseButtonEvent event) {
    dragging = false;
    return super.mouseReleased(event);
  }

  @Override
  public boolean mouseScrolled(double x, double y, double h, double v) {
    if (y < 55 || y > height - 40) return false;
    double old = zoom;
    zoom = Math.clamp(zoom * Math.pow(1.15, v), .02, 2.5);
    panX = x - (x - panX) * zoom / old;
    panY = y - (y - panY) * zoom / old;
    return true;
  }

  @Override
  public void onClose() {
    minecraft.setScreen(parent);
  }

  @Override
  public boolean isPauseScreen() {
    return false;
  }
}
