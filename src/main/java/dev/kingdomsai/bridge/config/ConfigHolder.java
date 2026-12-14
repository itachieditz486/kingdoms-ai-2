package dev.kingdomsai.bridge.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kingdomsai.bridge.Log;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The one live BridgeConfig plus its file. Saving MERGES the editable settings into the existing JSON object, so every
 * other field (including ones this version does not know about) keeps its value. The API key is written to the file
 * as the user asked, and is never logged.
 */
public final class ConfigHolder {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().create();
    private static volatile BridgeConfig cfg = new BridgeConfig();
    private static volatile Path file;

    private ConfigHolder() {}

    public static synchronized BridgeConfig init(Path path) { file = path; cfg = BridgeConfig.load(path); return cfg; }
    public static BridgeConfig get() { return cfg; }
    public static Path file() { return file; }

    /** Persists the settings the config screen edits; applies them live (the running mod shares this object). */
    public static synchronized void save() throws IOException {
        Path f = file;
        if (f == null) throw new IOException("config path not initialised");
        BridgeConfig c = cfg;
        JsonObject root = null;
        if (Files.exists(f)) {
            try { JsonElement e = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)); if (e.isJsonObject()) root = e.getAsJsonObject(); }
            catch (Exception ignored) { /* unreadable file: handled below, never silently overwritten */ }
            if (root == null) throw new IOException("existing config is not valid JSON; not overwriting it (fix or delete " + f.getFileName() + ")");
            Files.copy(f, f.resolveSibling(f.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        }
        String text;
        if (root == null) text = PRETTY.toJson(c);
        else {
            root.addProperty("apiKey", c.apiKey == null ? "" : c.apiKey);
            root.addProperty("endpoint", c.endpoint);
            root.addProperty("model", c.model);
            root.addProperty("chatCommands", c.chatCommands);
            root.addProperty("debug", c.debug);
            text = PRETTY.toJson(root);
        }
        Files.createDirectories(f.getParent() == null ? Path.of(".") : f.getParent());
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        try { Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException e) { Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING); }
        Log.debug = c.debug;
        Log.info("Configuration saved ({}).", c);   // BridgeConfig#toString never contains the key
    }
}
