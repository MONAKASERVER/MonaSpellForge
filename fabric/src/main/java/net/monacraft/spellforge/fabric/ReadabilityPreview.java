package net.monacraft.spellforge.fabric;

import java.io.File;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.*;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/** Explicit development replay of compact tooltips, authorized graph data, and long errors. */
final class ReadabilityPreview {
  static void initialize() {
    ClientPlatform.get()
        .onTick(
            new java.util.function.Consumer<Minecraft>() {
                  int ticks = -1, scale;
                  SpellForgeScreen editor;
                  Frame pending;
                  UUID instance = UUID.randomUUID();
                  Circuit body;
                  String error =
                      "魔術回路が無効です（保存済み rev.9）：入力端子への複数の配線があります → 余分な配線を削除してください。\n".repeat(80)
                          + "最後のエラー：接続先 exec_in の配線IDを確認してください【全文末尾】";

                  void check(boolean ok, String text) {
                    if (!ok) throw new IllegalStateException(text);
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("READABILITY_PASS {}", text);
                  }

                  void shot(Minecraft c, String file) {
                    new File("workspace-preview/screenshots").mkdirs();
                    Screenshot.grab(
                        new File("workspace-preview"), file, c.getMainRenderTarget(), 1, x -> {});
                  }

                  void receive(Minecraft c, Frame f) {
                    MonaSpellForgeClient.receive(
                        c, net.monacraft.spellforge.protocol.SpellForgeProtocol.encode(f));
                  }

                  void click(Minecraft c, String label) {
                    var button =
                        c.screen.children().stream()
                            .filter(Button.class::isInstance)
                            .map(Button.class::cast)
                            .filter(b -> b.getMessage().getString().equals(label))
                            .findFirst()
                            .orElseThrow();
                    var e =
                        new MouseButtonEvent(
                            button.getX() + 2, button.getY() + 2, new MouseButtonInfo(0, 0));
                    c.screen.mouseClicked(e, false);
                    c.screen.mouseReleased(e);
                  }

                  public void accept(Minecraft c) {
                    try {
                      if (ticks < 0) {
                        if (!(c.screen instanceof TitleScreen) || c.getOverlay() != null) return;
                        scale = c.options.guiScale().get();
                        c.options.guiScale().set(2);
                        MonaSpellForgeClient.previewTransport(f -> pending = f);
                        var nodes = new ArrayList<CircuitNode>();
                        var edges = new ArrayList<CircuitEdge>();
                        for (int i = 0; i < 25; i++) {
                          var n =
                              new CircuitNode(
                                  UUID.randomUUID(),
                                  i,
                                  UUID.randomUUID(),
                                  i == 0 ? "RIGHT_CLICK" : i == 24 ? "BEAM" : "FIRE",
                                  1,
                                  Map.of("設定", "内部ノード " + i),
                                  i % 5,
                                  i / 5);
                          nodes.add(n);
                          if (i > 0)
                            edges.add(
                                new CircuitEdge(
                                    UUID.randomUUID(),
                                    nodes.get(i - 1).nodeId(),
                                    "exec_out",
                                    n.nodeId(),
                                    "exec_in"));
                        }
                        body = Circuit.empty(UUID.randomUUID()).withContent(nodes, edges);
                        var outer =
                            Circuit.empty(body.ownerId())
                                .withContent(
                                    List.of(
                                        new CircuitNode(
                                            UUID.randomUUID(),
                                            0,
                                            instance,
                                            "CUSTOM_FRAGMENT",
                                            1,
                                            Map.of(),
                                            2,
                                            1)),
                                    List.of());
                        receive(
                            c,
                            new Frame(
                                Type.OPEN_EDITOR,
                                UUID.randomUUID(),
                                "preview",
                                outer.circuitId(),
                                0,
                                MonaSpellForgeClient.json(outer)));
                        editor = (SpellForgeScreen) c.screen;
                        var info =
                            new CustomFragmentInfo(
                                "DPS19200",
                                "保存した回路",
                                1,
                                25,
                                1200,
                                19200,
                                16,
                                83,
                                383,
                                true,
                                true,
                                "");
                        receive(
                            c,
                            new Frame(
                                Type.EDITOR_DATA,
                                UUID.randomUUID(),
                                "preview",
                                outer.circuitId(),
                                0,
                                MonaSpellForgeClient.json(
                                    Map.of(
                                        "fragments",
                                        List.of(new OwnedFragment(instance, "CUSTOM_FRAGMENT", 1)),
                                        "customInfo",
                                        Map.of(instance.toString(), info)))));
                        c.setScreen(
                            new Screen(Component.literal("Compact hover preview")) {
                              @Override
                              protected void init() {
                                editor.resize(width, height);
                              }

                              @Override
                              public void extractRenderState(
                                  GuiGraphicsExtractor g, int mx, int my, float d) {
                                editor.extractRenderState(g, mx, my, d);
                                try {
                                  var m =
                                      SpellForgeScreen.class.getDeclaredMethod(
                                          "drawFragmentTooltip",
                                          GuiGraphicsExtractor.class,
                                          int.class,
                                          int.class,
                                          String.class,
                                          int.class,
                                          UUID.class,
                                          ValidationIssue.class);
                                  m.setAccessible(true);
                                  m.invoke(
                                      editor,
                                      g,
                                      width / 2,
                                      height / 3,
                                      "CUSTOM_FRAGMENT",
                                      1,
                                      instance,
                                      null);
                                } catch (Exception e) {
                                  throw new RuntimeException(e);
                                }
                              }
                            });
                        ticks = 0;
                        return;
                      }
                      ticks++;
                      if (pending != null) {
                        Frame req = pending;
                        pending = null;
                        if (req.type() == Type.HELLO)
                          receive(
                              c,
                              new Frame(
                                  Type.HELLO_ACK,
                                  req.requestId(),
                                  "preview",
                                  null,
                                  0,
                                  "1;custom-view=1"));
                        else if (req.type() == Type.CUSTOM_CIRCUIT_REQ)
                          receive(
                              c,
                              new Frame(
                                  Type.CUSTOM_CIRCUIT_DATA,
                                  req.requestId(),
                                  "preview",
                                  null,
                                  1,
                                  MonaSpellForgeClient.json(
                                      new CustomCircuitView(instance, "DPS19200", 1, body))));
                      }
                      if (ticks == 10) shot(c, "alpha50-tooltip-scale2.png");
                      if (ticks == 15) c.options.guiScale().set(3);
                      if (ticks == 20) shot(c, "alpha50-tooltip-scale3.png");
                      if (ticks == 25) {
                        c.options.guiScale().set(2);
                        c.setScreen(new CustomCircuitScreen(editor, "preview", instance));
                      }
                      if (ticks == 35) {
                        check(
                            c.screen instanceof CustomCircuitScreen,
                            "internal graph screen receives server view");
                        check(
                            c.screen.children().stream()
                                .filter(Button.class::isInstance)
                                .map(Button.class::cast)
                                .noneMatch(b ->
                                    Set.of("保存", "検証", "収納").contains(b.getMessage().getString())),
                            "viewer has no mutation controls");
                        shot(c, "alpha50-internal-circuit.png");
                      }
                      if (ticks == 40)
                        c.setScreen(new TextReportScreen(editor, "操作結果・エラー全文", error));
                      if (ticks == 45) {
                        click(c, "全文コピー");
                        check(
                            c.keyboardHandler.getClipboard().equals(error),
                            "copy preserves every error and the final characters");
                        shot(c, "alpha50-errors-start.png");
                      }
                      if (ticks == 50) {
                        for (int i = 0; i < 10; i++) click(c, "次");
                      }
                      if (ticks == 55) shot(c, "alpha50-errors-end.png");
                      if (ticks == 60)
                        c.setScreen(
                            new ForgeLibraryScreen(
                                null, new CircuitLibrary(List.of(), error), "preview"));
                      if (ticks == 65) {
                        shot(c, "alpha50-library-error.png");
                        click(c, "全文");
                        check(
                            c.screen instanceof TextReportScreen,
                            "library exposes full error reader");
                      }
                      if (ticks == 70) {
                        c.options.guiScale().set(scale);
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("READABILITY_COMPLETE");
                        c.stop();
                      }
                    } catch (Throwable e) {
                      org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                          .error("READABILITY_FAILED", e);
                      c.options.guiScale().set(scale);
                      c.stop();
                    }
                  }
                }
                ::accept);
  }
}
