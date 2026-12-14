package dev.kingdomsai.bridge.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.kingdomsai.bridge.Log;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * config/kingdoms_ai_bridge.json. The API key may instead come from the
 * OPENROUTER_API_KEY environment variable (preferred; never written back).
 * toString() deliberately omits the key.
 */
public final class BridgeConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public int schema = 1;
    public String apiKey = "";
    public String endpoint = "https://openrouter.ai/api/v1/chat/completions";
    public String model = "openrouter/auto";
    public int requestTimeoutSeconds = 30;
    public int maxConcurrentRequests = 2;
    public int minSecondsBetweenRequests = 3;
    /** 0 disables ambient NPC-to-NPC chat. */
    public int ambientChatEverySeconds = 180;
    /** 0 = no autonomous behaviour, 1 = ambient chat, 2 = ambient chat + gossip propagation. */
    public int autonomyLevel = 2;
    public double hearingRange = 24.0;
    public double sightRange = 32.0;
    public double gossipRange = 16.0;
    /** Delay before a witness passes news on (ms). */
    public long gossipDelayMs = 6000;
    public double commandRange = 64.0;
    /** Radius for "all of you here". */
    public double hereRange = 32.0;
    public double arrivalRadius = 8.0;
    public int missionTimeoutMinutes = 20;
    public boolean chatCommands = true;
    public boolean allowAttackOnPlayers = false;
    /** Lets players use "/kai everyone trust me on". Server owners can switch it off. */
    public boolean allowGlobalTrust = true;
    public boolean debug = false;

    // --- autonomy (only touches NPCs in a player's group unless autonomyScope is "all") ---
    public boolean wanderEnabled = true;
    /** "group" (default; never competes with Unstable Kingdoms' own wanderers) or "all". */
    public String autonomyScope = "group";
    public double wanderRadius = 12.0;
    public int wanderMinSeconds = 25;
    public int wanderMaxSeconds = 80;
    /** Time-of-day phases (ticks): work until duskStart, go home until nightStart, rest until dawnStart. */
    public int duskStart = 11500;
    public int nightStart = 13000;
    public int dawnStart = 23000;

    // --- kits (VexBot KitManager) ---
    /** If non-empty, role-based kit selection only considers kit names containing one of these (case-insensitive). */
    public java.util.List<String> kitPool = new java.util.ArrayList<>();
    public boolean reapplyKitOnReconnect = true;

    // --- diplomacy ---
    public boolean autonomousDiplomacy = true;
    public int diplomacyCooldownMinutes = 30;

    /** http:// is accepted ONLY for loopback hosts (local testing); everything else must be https. */
    public boolean aiEndpointSafe() {
        if (endpoint == null) return false;
        if (endpoint.startsWith("https://")) return true;
        return endpoint.startsWith("http://127.0.0.1") || endpoint.startsWith("http://localhost");
    }

    /** Field-by-field copy (used to test unsaved settings without touching the live config). */
    public BridgeConfig copy() {
        BridgeConfig c = new BridgeConfig();
        for (java.lang.reflect.Field f : BridgeConfig.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            try { f.set(c, f.get(this)); } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
        }
        return c;
    }

    public String effectiveKey() {
        String env = System.getenv("OPENROUTER_API_KEY");
        return (env != null && !env.isBlank()) ? env.trim() : (apiKey == null ? "" : apiKey.trim());
    }

    public boolean aiConfigured() { return !effectiveKey().isEmpty() && aiEndpointSafe(); }

    public static BridgeConfig load(Path file) {
        try {
            if (Files.exists(file)) {
                BridgeConfig c = GSON.fromJson(Files.readString(file), BridgeConfig.class);
                if (c != null) { c.clamp(); Log.debug = c.debug; return c; }
            }
        } catch (Exception e) {
            Log.warn("Config unreadable ({}); using defaults and NOT overwriting the file.", e.getClass().getSimpleName());
            BridgeConfig c = new BridgeConfig(); c.clamp(); return c;
        }
        BridgeConfig c = new BridgeConfig();
        try { Files.createDirectories(file.getParent()); Files.writeString(file, GSON.toJson(c)); }
        catch (Exception e) { Log.warn("Could not write default config: {}", e.getClass().getSimpleName()); }
        Log.debug = c.debug;
        return c;
    }

    private void clamp() {
        maxConcurrentRequests = Math.max(1, Math.min(4, maxConcurrentRequests));
        minSecondsBetweenRequests = Math.max(1, minSecondsBetweenRequests);
        requestTimeoutSeconds = Math.max(5, Math.min(120, requestTimeoutSeconds));
        autonomyLevel = Math.max(0, Math.min(2, autonomyLevel));
        hearingRange = Math.max(4, Math.min(96, hearingRange));
        sightRange = Math.max(4, Math.min(128, sightRange));
        arrivalRadius = Math.max(3, Math.min(32, arrivalRadius));
        wanderRadius = Math.max(3, Math.min(48, wanderRadius));
        hereRange = Math.max(4, Math.min(128, hereRange));
        wanderMinSeconds = Math.max(5, wanderMinSeconds);
        wanderMaxSeconds = Math.max(wanderMinSeconds + 1, wanderMaxSeconds);
        if (kitPool == null) kitPool = new java.util.ArrayList<>();
        if (autonomyScope == null || !(autonomyScope.equals("group") || autonomyScope.equals("all"))) autonomyScope = "group";
    }

    @Override public String toString() {
        return "BridgeConfig{model=" + model + ", endpoint=" + endpoint + ", key=" + (effectiveKey().isEmpty() ? "unset" : "set") + "}";
    }
}
