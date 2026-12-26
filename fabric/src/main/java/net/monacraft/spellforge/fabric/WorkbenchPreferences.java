package net.monacraft.spellforge.fabric;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

final class WorkbenchPreferences {
    private static final Gson GSON = new Gson();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("monaspellforge-workspace.json");
    private record Data(Map<String, WorkbenchWindows.Snapshot> profiles) {}
    private static Data read() {
        try {
            if (Files.isRegularFile(FILE) && Files.size(FILE) < 64 * 1024) {
                Data data = GSON.fromJson(Files.readString(FILE), Data.class);
                if (data != null && data.profiles != null) return data;
            }
        } catch (Exception ignored) { }
        return new Data(new HashMap<>());
    }
    static void load(WorkbenchWindows windows) { windows.restore(read().profiles.get(windows.vr() ? "vivecraft" : "desktop")); }
    static void save(WorkbenchWindows windows) {
        try {
            Data data = read(); data.profiles.put(windows.vr() ? "vivecraft" : "desktop", windows.snapshot());
            Files.createDirectories(FILE.getParent()); Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(data));
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger("MonaSpellForge").warn("Could not save window layout: {}", error.getMessage());
        }
    }
    private WorkbenchPreferences() {}
}
