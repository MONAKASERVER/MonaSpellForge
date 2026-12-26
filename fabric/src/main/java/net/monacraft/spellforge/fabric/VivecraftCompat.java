package net.monacraft.spellforge.fabric;

import java.lang.reflect.Method;

/** Optional use of Vivecraft's public 1.3.x API; no VR classes are linked without Vivecraft. */
final class VivecraftCompat {
    private static Method instance, active, keyboard;
    private static Object focusContext;
    private static boolean initialized;
    private static void initialize() {
        if (initialized) return; initialized = true;
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("vivecraft")) return;
        try {
            Class<?> api = Class.forName("org.vivecraft.api.client.VRClientAPI");
            Class<?> context = Class.forName("org.vivecraft.api.client.data.OpenKeyboardContext");
            instance = api.getMethod("instance"); active = api.getMethod("isVRActive");
            keyboard = api.getMethod("openKeyboard", context);
            for (Object value : context.getEnumConstants()) if (((Enum<?>)value).name().equals("FOCUS")) focusContext = value;
        } catch (ReflectiveOperationException | LinkageError error) {
            org.slf4j.LoggerFactory.getLogger("MonaSpellForge").warn("Vivecraft API integration unavailable: {}", error.toString());
        }
    }
    static boolean active() {
        initialize();
        try { return instance != null && active != null && Boolean.TRUE.equals(active.invoke(instance.invoke(null))); }
        catch (ReflectiveOperationException | LinkageError ignored) { return false; }
    }
    static void focusTextInput() {
        if (!active() || keyboard == null || focusContext == null) return;
        try { keyboard.invoke(instance.invoke(null), focusContext); }
        catch (ReflectiveOperationException | LinkageError ignored) { }
    }
    private VivecraftCompat() {}
}
