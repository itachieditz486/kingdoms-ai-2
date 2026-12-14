package dev.kingdomsai.bridge.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kingdomsai.bridge.Log;
import dev.kingdomsai.bridge.ai.OpenRouterClient;
import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.integration.McCompat;
import dev.kingdomsai.bridge.integration.UkBridge;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Player-independent side conversations. Only runs when the AI is configured (offline: silent, nothing
 * breaks). Pairs are chosen near a player so the chat is actually observable; speakers are told ONLY
 * their own memories, so they cannot "know" things they never witnessed or heard.
 */
public final class Ambient {
    private final BridgeConfig cfg;
    private final AiStore store;
    private final OpenRouterClient ai;
    private final Diplomacy diplomacy;
    private final Random rng = new Random();
    private final Map<String, Long> cooldown = new HashMap<>();
    private long nextAtMs = 0;

    public Ambient(BridgeConfig cfg, AiStore store, OpenRouterClient ai, Diplomacy diplomacy) { this.cfg = cfg; this.store = store; this.ai = ai; this.diplomacy = diplomacy; }

    public void tick(MinecraftServer server, List<String> botNames) {
        if (cfg.autonomyLevel < 1 || cfg.ambientChatEverySeconds <= 0 || !ai.ready()) return;
        long now = System.currentTimeMillis();
        if (now < nextAtMs) return;
        nextAtMs = now + cfg.ambientChatEverySeconds * 1000L;

        List<ServerPlayerEntity> bots = new ArrayList<>();
        for (String n : botNames) { ServerPlayerEntity b = UkBridge.bot(server, n); if (b != null) bots.add(b); }
        if (bots.size() < 2) return;
        ServerPlayerEntity a = bots.get(rng.nextInt(bots.size()));
        ServerPlayerEntity b = null;
        for (ServerPlayerEntity c : bots) {
            if (c == a || !McCompat.dimOf(c).equals(McCompat.dimOf(a))) continue;
            if (Math.sqrt(sq(c.getX() - a.getX()) + sq(c.getZ() - a.getZ())) <= 8) { b = c; break; }
        }
        if (b == null) return;
        ServerPlayerEntity witness = null;
        for (ServerPlayerEntity p : McCompat.players(server)) {
            if (bots.contains(p) || !McCompat.dimOf(p).equals(McCompat.dimOf(a))) continue;
            if (Math.sqrt(sq(p.getX() - a.getX()) + sq(p.getZ() - a.getZ())) <= 40) { witness = p; break; }
        }
        if (witness == null) return;
        String pair = a.getName().getString() + "|" + b.getName().getString();
        if (now - cooldown.getOrDefault(pair, 0L) < 600_000L) return;
        cooldown.put(pair, now);

        final ServerPlayerEntity fa = a, fb = b;
        Model.Npc na = store.profile(a.getName().getString(), a.getUuidAsString());
        Model.Npc nb = store.profile(b.getName().getString(), b.getUuidAsString());
        String sys = "Write a very short exchange between two NPCs in a Minecraft kingdoms world. Reply ONLY with JSON "
                + "{\"a\":\"line\",\"b\":\"line\"}, each under 110 characters, in character. Mention only facts listed in each "
                + "character's own memories; never invent events.";
        String user = card(na) + "\n" + card(nb);
        ai.complete(sys, user).whenComplete((txt, err) -> server.execute(() -> {
            if (err != null) { Log.dbg("ambient chat skipped: {}", String.valueOf(err.getMessage())); return; }
            try {
                String s = txt.substring(txt.indexOf('{'), txt.lastIndexOf('}') + 1);
                JsonObject o = JsonParser.parseString(s).getAsJsonObject();
                String la = clip(o.get("a").getAsString()), lb = clip(o.get("b").getAsString());
                for (ServerPlayerEntity p : McCompat.players(server)) {
                    if (!McCompat.dimOf(p).equals(McCompat.dimOf(fa))) continue;
                    if (Math.sqrt(sq(p.getX() - fa.getX()) + sq(p.getZ() - fa.getZ())) > 24) continue;
                    McCompat.say(p, na.name, la); McCompat.say(p, nb.name, lb);
                }
                touch(na, nb); touch(nb, na);
                store.remember(na, "CHAT", "I chatted with " + nb.name, nb.key, 90, 0);
                store.remember(nb, "CHAT", "I chatted with " + na.name, na.key, 90, 0);
                diplomacy.consider(na, nb).ifPresent(res -> {
                    String dim = McCompat.dimOf(fa);
                    if (!res.lineA().isEmpty()) McCompat.sayNear(server, dim, fa.getX(), fa.getZ(), 24, na.name, res.lineA());
                    if (!res.lineB().isEmpty()) McCompat.sayNear(server, dim, fa.getX(), fa.getZ(), 24, nb.name, res.lineB());
                    McCompat.sayNear(server, dim, fa.getX(), fa.getZ(), 24, "Chronicle", res.summary());
                });
            } catch (Exception e) { Log.dbg("ambient chat malformed"); }
        }));
    }

    private static void touch(Model.Npc from, Model.Npc to) {
        Model.Rel r = from.relations.computeIfAbsent(to.key, k -> new Model.Rel());
        r.label = to.name; r.friendship = Math.min(100, r.friendship + 2); r.lastSeenMs = System.currentTimeMillis();
    }

    private String card(Model.Npc n) {
        StringBuilder sb = new StringBuilder(n.name).append(" (").append(n.temperament).append(", goal: ")
                .append(n.goals.isEmpty() ? "none" : n.goals.get(0)).append("). Own memories: ");
        int from = Math.max(0, n.memories.size() - 3);
        for (int i = from; i < n.memories.size(); i++) sb.append('"').append(n.memories.get(i).text).append("\" ");
        return sb.toString();
    }

    private static String clip(String s) { return s.length() > 130 ? s.substring(0, 130) : s; }
    private static double sq(double v) { return v * v; }
}
