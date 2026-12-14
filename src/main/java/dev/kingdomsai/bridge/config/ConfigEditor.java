package dev.kingdomsai.bridge.config;

import dev.kingdomsai.bridge.ai.ApiCheck;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** MC-free model behind the config screen (so it can be tested without Minecraft). Edits are applied only on save(). */
public final class ConfigEditor {
    public String apiKey, endpoint, model;
    public boolean chatCommands, debug, showKey;

    public ConfigEditor(BridgeConfig c) {
        apiKey = c.apiKey == null ? "" : c.apiKey; endpoint = c.endpoint; model = c.model; chatCommands = c.chatCommands; debug = c.debug;
    }

    /** True when OPENROUTER_API_KEY is set: it OVERRIDES the key stored in the config file (see BridgeConfig#effectiveKey). */
    public static boolean envOverride() { String v = System.getenv("OPENROUTER_API_KEY"); return v != null && !v.isBlank(); }

    /** What the key field renders: bullets while hidden, the real text when "Show" is on. */
    public String shown(String text) { return showKey ? text : "*".repeat(text.length()); }
    public boolean toggleShow() { showKey = !showKey; return showKey; }

    public String validate() {
        if (endpoint == null || endpoint.isBlank()) return "Endpoint is empty.";
        BridgeConfig probe = new BridgeConfig(); probe.endpoint = endpoint.trim();
        if (!probe.aiEndpointSafe()) return "Endpoint must start with https:// (plain http only for localhost).";
        if (model == null || model.isBlank()) return "Model name is empty.";
        return null;
    }

    /** The live settings with these (possibly unsaved) edits applied, on a copy. */
    public BridgeConfig candidate(BridgeConfig base) {
        BridgeConfig c = base.copy();
        c.apiKey = apiKey.trim(); c.endpoint = endpoint.trim(); c.model = model.trim(); c.chatCommands = chatCommands; c.debug = debug;
        return c;
    }

    public CompletableFuture<String> test() { return ApiCheck.run(candidate(ConfigHolder.get())); }

    /** Applies to the live config (effective immediately) and writes the file, merging with what is already there. */
    public String save() {
        String bad = validate();
        if (bad != null) return "Not saved: " + bad;
        BridgeConfig live = ConfigHolder.get();
        BridgeConfig before = live.copy();
        live.apiKey = apiKey.trim(); live.endpoint = endpoint.trim(); live.model = model.trim(); live.chatCommands = chatCommands; live.debug = debug;
        try { ConfigHolder.save(); }
        catch (IOException e) {
            live.apiKey = before.apiKey; live.endpoint = before.endpoint; live.model = before.model; live.chatCommands = before.chatCommands; live.debug = before.debug;
            return "Not saved: " + e.getMessage();
        }
        return "Saved." + (System.getenv("OPENROUTER_API_KEY") != null && !System.getenv("OPENROUTER_API_KEY").isBlank()
                ? " Note: the OPENROUTER_API_KEY environment variable overrides the key stored here." : "");
    }
}
