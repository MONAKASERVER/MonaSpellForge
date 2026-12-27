package net.monacraft.spellforge.fabric;

import java.nio.file.Path;
import java.util.function.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Loader boundary. The editor, protocol and input state remain shared across all loaders. */
public abstract class ClientPlatform {
  private static ClientPlatform instance;

  public static ClientPlatform get() {
    if (instance == null) throw new IllegalStateException("Client platform not initialized");
    return instance;
  }

  public static void install(ClientPlatform platform) {
    if (instance != null) throw new IllegalStateException("Client platform already initialized");
    instance = platform;
  }

  public abstract String loader();

  public abstract boolean development();

  public abstract boolean modLoaded(String id);

  public abstract Path configDirectory();

  public abstract KeyMapping registerKey(KeyMapping key);

  public abstract void onTick(Consumer<Minecraft> callback);

  public abstract void onJoin(Runnable callback);

  public abstract void onDisconnect(Runnable callback);

  public abstract void onStop(Consumer<Minecraft> callback);

  public abstract void onHud(BiConsumer<GuiGraphicsExtractor, DeltaTracker> callback);

  public abstract void registerReceiver(Consumer<byte[]> callback);

  public abstract boolean canSend();

  public abstract void send(byte[] data);

  public void initializeUpdater() {
    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
        .info("{} builds use manual updates from official Releases", loader());
  }

  public void updaterPreview() {
    throw new UnsupportedOperationException("Updater preview is Fabric-only");
  }
}
