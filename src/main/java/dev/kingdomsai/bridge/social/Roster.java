package dev.kingdomsai.bridge.social;

import dev.kingdomsai.bridge.Log;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dynamic NPC discovery and presence tracking. Fed with what is CURRENTLY loaded; creates profiles for new
 * bots, flips online/offline for despawned ones, and detects respawns (same name, new UUID) through
 * AiStore.profile's reconnection, reporting them so equipment can be re-applied. MC-free for testing.
 */
public final class Roster {
    public record Presence(String name, String uuid, String dim, double x, double z) {}
    public record Event(String kind, String name, String key) {}   // DISCOVERED | RECONNECTED | RETURNED | LEFT

    private final AiStore store;
    private final Set<String> onlineKeys = new HashSet<>();

    public Roster(AiStore store) { this.store = store; }

    public List<Event> update(List<Presence> present, long nowMs) {
        List<Event> ev = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Presence p : present) {
            boolean known = store.data().npcs.containsKey(p.uuid());
            Model.Npc before = known ? null : peek(p.name());
            Model.Npc n = store.profile(p.name(), p.uuid());
            seen.add(n.key);
            boolean wasOnline = onlineKeys.contains(n.key);
            if (!known && before == null) ev.add(new Event("DISCOVERED", p.name(), n.key));
            // Reconnection may already have been applied by another code path touching the new UUID first
            // (AiStore.profile), so the event is driven by a persisted counter, not by who got there first.
            if (n.reconnects > n.reconnectsHandled) {
                n.reconnectsHandled = n.reconnects; store.markDirty();
                ev.add(new Event("RECONNECTED", p.name(), n.key));
                Log.info("NPC {} reconnected to existing identity (new entity).", p.name());
            } else if (!known && before == null) { /* DISCOVERED already added above */ }
            else if (!wasOnline && !n.online && n.lastSeenMs > 0) ev.add(new Event("RETURNED", p.name(), n.key));
            n.online = true; n.lastSeenMs = nowMs; n.lastDim = p.dim(); n.lastX = p.x(); n.lastZ = p.z();
            if (!wasOnline) store.markDirty();
        }
        for (String k : new ArrayList<>(onlineKeys)) {
            if (seen.contains(k)) continue;
            Model.Npc n = store.data().npcs.get(k);
            if (n != null) { n.online = false; ev.add(new Event("LEFT", n.name, k)); store.markDirty(); }
        }
        onlineKeys.clear(); onlineKeys.addAll(seen);
        return ev;
    }

    private Model.Npc peek(String name) {
        for (Model.Npc x : store.data().npcs.values()) if (x.name != null && x.name.equalsIgnoreCase(name)) return x;
        return null;
    }
}
