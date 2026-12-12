// Java 21 | TBConfig.java | config/triggerbot.json
package dev.cipher.triggerbot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class TBConfig {
    public boolean enabled = false;
    public boolean players = true;
    public boolean hostile = true;
    public boolean passive = false;
    public boolean other = false;
    public boolean hud = true;
    public int hudPos = 0;
    public int theme = 0;
    public boolean debug = false; // Debug Mode: log to latest.log, CPS in HUD

    private static TBConfig instance;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("triggerbot.json");
    }

    public static TBConfig get() {
        if (instance == null) load();
        return instance;
    }

    public static void load() {
        try (Reader reader = Files.newBufferedReader(path())) {
            instance = GSON.fromJson(reader, TBConfig.class);
        } catch (Exception missing_or_broken) {
            instance = null;
        }
        if (instance == null) instance = new TBConfig();
        instance.theme = Math.max(0, Math.min(3, instance.theme));
        instance.hudPos = Math.max(0, Math.min(3, instance.hudPos));
    }

    public static void save() {
        if (instance == null) return;
        try (Writer writer = Files.newBufferedWriter(path())) {
            GSON.toJson(instance, writer);
        } catch (IOException e) {
            System.err.println("[triggerbot] config not saved: " + e.getMessage());
        }
    }
}
