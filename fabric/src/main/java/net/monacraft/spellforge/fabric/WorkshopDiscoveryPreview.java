package net.monacraft.spellforge.fabric;

import java.io.File;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.*;
import net.monacraft.spellforge.model.SpellModel.CircuitLibrary;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/**
 * Regression replay: proxy backend changes without a client join event. No real server or funds.
 */
final class WorkshopDiscoveryPreview {
  static void initialize() {
    ClientPlatform.get()
        .onTick(
            new java.util.function.Consumer<Minecraft>() {
                  ForgeLibraryScreen library;
                  Frame probe, query;
                  int ticks, probes, queries, mutations;

                  void check(boolean v, String label) {
                    if (!v) throw new IllegalStateException(label);
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("WORKSHOP_DISCOVERY_PASS {}", label);
                  }

                  void receive(Minecraft c, Type type, UUID id, String token, String payload) {
                    MonaSpellForgeClient.receive(
                        c, SpellForgeProtocol.encode(new Frame(type, id, token, null, 0, payload)));
                  }

                  void click(Minecraft c, String label) {
                    var b =
                        c.screen.children().stream()
                            .filter(Button.class::isInstance)
                            .map(Button.class::cast)
                            .filter(x -> x.getMessage().getString().equals(label))
                            .findFirst()
                            .orElseThrow();
                    var event =
                        new MouseButtonEvent(b.getX() + 2, b.getY() + 2, new MouseButtonInfo(0, 0));
                    c.screen.mouseClicked(event, false);
                    c.screen.mouseReleased(event);
                  }

                  void shot(Minecraft c, String name) {
                    new File("workspace-preview/screenshots").mkdirs();
                    Screenshot.grab(
                        new File("workspace-preview"), name, c.getMainRenderTarget(), 1, x -> {});
                  }

                  public void accept(Minecraft c) {
                    try {
                      if (library == null) {
                        if (!(c.screen instanceof TitleScreen) || c.getOverlay() != null) return;
                        MonaSpellForgeClient.previewTransport(f -> {
                          if (f.type() == Type.HELLO) {
                            probe = f;
                            probes++;
                          }
                          if (f.type() == Type.WORKSHOP_REQ) {
                            query = f;
                            queries++;
                          }
                          if (f.type() == Type.WORKSHOP_ACTION) mutations++;
                        });
                        receive(c, Type.HELLO_ACK, UUID.randomUUID(), "hub-session", "1");
                        library =
                            new ForgeLibraryScreen(
                                null, new CircuitLibrary(List.of(), ""), "hub-session");
                        c.setScreen(library);
                        check(
                            !MonaSpellForgeClient.workshopAvailable,
                            "initial Hub reports no workshop");
                        return;
                      }
                      ticks++;
                      if (ticks == 10) {
                        click(c, "欠片工房");
                        check(
                            probe != null && probes == 1,
                            "cached Hub result triggers fresh HELLO to current backend");
                        click(c, "欠片管理");
                        check(probes == 1, "repeated clicks keep one pending discovery");
                      }
                      if (ticks == 15) {
                        receive(c, Type.HELLO_ACK, UUID.randomUUID(), "hub-session", "1");
                        check(
                            c.screen == library,
                            "unrelated acknowledgement cannot complete discovery");
                      }
                      if (ticks == 20) {
                        receive(
                            c, Type.HELLO_ACK, probe.requestId(), "main-session", "1;workshop=1");
                        check(
                            c.screen instanceof ForgeWorkshopScreen,
                            "Main capability opens workshop without reconnecting");
                      }
                      if (ticks == 30) {
                        check(
                            query != null && query.sessionToken().equals("main-session"),
                            "workshop uses freshly confirmed backend token");
                        receive(
                            c,
                            Type.WORKSHOP_DATA,
                            query.requestId(),
                            "main-session",
                            "{\"page\":0,\"message\":\"Mainの欠片工房へ接続しました\",\"proceeds\":\"0.00\",\"recipes\":[],\"circuits\":[],\"templates\":[],\"listings\":[],\"orders\":[]}");
                      }
                      if (ticks == 40) shot(c, "alpha42-main-discovery.png");
                      if (ticks == 45) click(c, "戻る");
                      if (ticks == 50) {
                        click(c, "欠片管理");
                        check(
                            probes == 2,
                            "cached Main success is also rechecked on another backend");
                      }
                      if (ticks == 55) {
                        receive(c, Type.HELLO_ACK, probe.requestId(), "resource-session", "1");
                        check(
                            c.screen == library && queries == 1,
                            "unsupported backend stays in library and receives no new protocol"
                                + " request");
                      }
                      if (ticks == 60) shot(c, "alpha42-unsupported-backend.png");
                      if (ticks == 65) click(c, "欠片工房");
                      if (ticks == 70) {
                        var old = probe;
                        c.setScreen(new TitleScreen());
                        MonaSpellForgeClient.tickWorkshopProbe(c);
                        receive(c, Type.HELLO_ACK, old.requestId(), "main-session", "1;workshop=1");
                        check(
                            c.screen instanceof TitleScreen,
                            "late reply cannot reopen a closed library");
                        c.setScreen(library);
                      }
                      if (ticks == 75) click(c, "欠片工房");
                      if (ticks == 80) {
                        var f =
                            MonaSpellForgeClient.class.getDeclaredField("pendingWorkshopDeadline");
                        f.setAccessible(true);
                        f.setLong(null, 0);
                        MonaSpellForgeClient.tickWorkshopProbe(c);
                        check(c.screen == library, "timeout preserves library");
                        click(c, "欠片工房");
                        check(probes == 5, "timeout permits a new read-only probe");
                      }
                      if (ticks == 85) {
                        receive(
                            c, Type.HELLO_ACK, probe.requestId(), "main-session", "1;workshop=1");
                        check(
                            c.screen instanceof ForgeWorkshopScreen && mutations == 0,
                            "retry succeeds without any sale or purchase action");
                      }
                      if (ticks == 95) {
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("WORKSHOP_DISCOVERY_COMPLETE");
                        c.stop();
                      }
                    } catch (Throwable e) {
                      org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                          .error("WORKSHOP_DISCOVERY_FAILED", e);
                      c.stop();
                    }
                  }
                }
                ::accept);
  }
}
