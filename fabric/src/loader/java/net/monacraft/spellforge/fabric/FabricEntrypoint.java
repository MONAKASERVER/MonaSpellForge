package net.monacraft.spellforge.fabric;

import java.nio.file.Path;
import java.util.function.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

public final class FabricEntrypoint extends ClientPlatform implements ClientModInitializer {
  @Override
  public void onInitializeClient() {
    ClientPlatform.install(this);
    new MonaSpellForgeClient().onInitializeClient();
  }

  public String loader() {
    return "fabric";
  }

  public boolean development() {
    return FabricLoader.getInstance().isDevelopmentEnvironment();
  }

  public boolean modLoaded(String id) {
    return FabricLoader.getInstance().isModLoaded(id);
  }

  public Path configDirectory() {
    return FabricLoader.getInstance().getConfigDir();
  }

  public KeyMapping registerKey(KeyMapping key) {
    return KeyMappingHelper.registerKeyMapping(key);
  }

  public void onTick(Consumer<Minecraft> c) {
    ClientTickEvents.END_CLIENT_TICK.register(c::accept);
  }

  public void onJoin(Runnable c) {
    ClientPlayConnectionEvents.JOIN.register((h, s, m) -> c.run());
  }

  public void onDisconnect(Runnable c) {
    ClientPlayConnectionEvents.DISCONNECT.register((h, m) -> c.run());
  }

  public void onStop(Consumer<Minecraft> c) {
    ClientLifecycleEvents.CLIENT_STOPPING.register(c::accept);
  }

  public void onHud(BiConsumer<GuiGraphicsExtractor, DeltaTracker> c) {
    HudElementRegistry.addLast(
        Identifier.fromNamespaceAndPath("monaspellforge", "workspace"), c::accept);
  }

  public void registerReceiver(Consumer<byte[]> c) {
    PayloadTypeRegistry.serverboundPlay().register(BridgePayload.TYPE, BridgePayload.CODEC);
    PayloadTypeRegistry.clientboundPlay().register(BridgePayload.TYPE, BridgePayload.CODEC);
    ClientPlayNetworking.registerGlobalReceiver(BridgePayload.TYPE, (p, x) -> c.accept(p.data()));
  }

  public boolean canSend() {
    return ClientPlayNetworking.canSend(BridgePayload.TYPE);
  }

  public void send(byte[] data) {
    ClientPlayNetworking.send(new BridgePayload(data));
  }

  public void initializeUpdater() {
    net.monacraft.spellforge.fabric.update.ClientAutoUpdater.initialize();
  }

  public void updaterPreview() {
    net.monacraft.spellforge.fabric.update.UpdaterLifecyclePreview.initialize();
  }
}
