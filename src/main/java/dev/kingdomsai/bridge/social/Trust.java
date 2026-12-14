package dev.kingdomsai.bridge.social;

import dev.kingdomsai.bridge.store.Model;

/**
 * The add-on's own trust model (NPC -> player, -100..100). It does NOT touch Unstable Kingdoms' internal friendship/trust data.
 *  - Every NPC starts from a personal baseline (kind/honest raise it, greedy lowers it), so histories are not identical.
 *  - Trust grows gradually from accepted orders, recruitment and finished squad missions (cooldown per NPC: no farming).
 *  - Trust lost after incidents heals slowly with time (one point per ten quiet minutes, up to 0), so distrust is never permanent.
 *  - An NPC refuses for lack of trust only when the stored value is below REFUSE_BELOW, and says the actual value.
 * MC-free for testing.
 */
public final class Trust {
    public static final int REFUSE_BELOW = -30;
    public static final long GAIN_COOLDOWN_MS = 60_000L;
    public static final long FORGIVE_EVERY_MS = 10 * 60_000L;

    private Trust() {}

    /** Roughly -18..+18 from the NPC's own character. */
    public static int baseline(Model.Npc n) {
        return Math.round((n.kindness - 0.5f) * 16 + (n.honest - 0.5f) * 12 - (n.greed - 0.5f) * 8);
    }

    /** The relation toward `key`, created at this NPC's baseline (not at a flat 0). */
    public static Model.Rel rel(Model.Npc n, String key) {
        return n.relations.computeIfAbsent(key, k -> { Model.Rel r = new Model.Rel(); r.trust = baseline(n); return r; });
    }

    public static int value(Model.Npc n, String key) {
        Model.Rel r = key == null ? null : n.relations.get(key);
        return r == null ? baseline(n) : r.trust;
    }

    /** Gradual gain for a meaningful interaction; kind and honest NPCs warm up faster. Returns the new value. */
    public static int award(Model.Npc n, String key, String label, int amount, long nowMs) {
        Model.Rel r = rel(n, key);
        if (nowMs - r.lastGainMs < GAIN_COOLDOWN_MS) return r.trust;
        double mult = 0.6 + 0.4 * n.kindness + 0.4 * n.honest;
        r.trust = Math.min(100, r.trust + Math.max(1, (int) Math.round(amount * mult)));
        r.label = label; r.lastGainMs = nowMs; r.lastSeenMs = nowMs;
        return r.trust;
    }

    /** Slow recovery from bad history. Returns true if anything changed. */
    public static boolean forgive(Model.Store st, long nowMs) {
        boolean changed = false;
        for (Model.Npc n : st.npcs.values()) {
            for (Model.Rel r : n.relations.values()) {
                if (nowMs - r.lastSeenMs < FORGIVE_EVERY_MS || nowMs - r.lastForgiveMs < FORGIVE_EVERY_MS) continue;
                if (r.trust < 0) { r.trust++; r.lastForgiveMs = nowMs; changed = true; }
                if (r.fear > 0) { r.fear--; r.lastForgiveMs = nowMs; changed = true; }
            }
        }
        return changed;
    }
}
