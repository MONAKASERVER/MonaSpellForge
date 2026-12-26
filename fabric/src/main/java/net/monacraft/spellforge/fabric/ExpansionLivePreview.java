package net.monacraft.spellforge.fabric;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Development-only connection to the disposable loopback integration server. */
final class ExpansionLivePreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<net.minecraft.client.Minecraft>() {
              boolean started, joined;
              int ticks, magicTicks, staffTicks;

              public void accept(net.minecraft.client.Minecraft client) {
                if (!started) {
                  if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                    return;
                  started = true;client.options.pauseOnLostFocus=false;
                  ConnectScreen.startConnecting(
                      client.screen,
                      client,
                      ServerAddress.parseString("127.0.0.1:25597"),
                      new ServerData(
                          "MonaSpellForge disposable tests",
                          "127.0.0.1:25597",
                          ServerData.Type.OTHER),
                      false,
                      null);
                  return;
                }
                ticks++;
                if (client.player != null) joined = true;
                if (client.player != null
                    && client.screen == null
                    && client
                        .player
                        .getMainHandItem()
                        .is(net.minecraft.world.item.Items.SPYGLASS)) {
                  staffTicks++;if(staffTicks==1)net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.getKey(client.options.keyUse.saveString()));
                  client.options.keyUse.setDown(staffTicks <= 64);
                } else if (staffTicks > 0) client.options.keyUse.setDown(false);
                if (client.screen instanceof MagicEquipmentScreen) client.getToastManager().clear();
                if (client.screen instanceof MagicEquipmentScreen screen && ++magicTicks == 30) {
                  screen.previewCheckBounds();
                  new java.io.File("workspace-preview/screenshots").mkdirs();
                  net.minecraft.client.Screenshot.grab(
                      new java.io.File("workspace-preview"),
                      "equipment-live3d-alpha29.png",
                      client.getMainRenderTarget(),
                      1,
                      result ->
                          org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                              .info("Live equipment screenshot: {}", result.getString()));
                }
                if (joined && client.player == null && ticks > 100 || ticks > 2200) client.stop();
              }
            }
            ::accept);
  }

  private ExpansionLivePreview() {}
}
