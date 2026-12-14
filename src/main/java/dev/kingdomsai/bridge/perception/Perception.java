package dev.kingdomsai.bridge.perception;

import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Evidence model for witness-based awareness. It does NOT control combat: the original
 * Unstable Kingdoms guard/defence logic keeps full authority over fighting. This layer decides
 * WHO plausibly knows about an incident, how confident they are, how knowledge spreads
 * (delayed, hop-limited, local only), and persists it as memory. Reaction stages are advisory
 * (exposed via /kai) until the original alert hooks are verified.
 *
 * Known simplification: visibility is distance-based (no block raycast). Documented limitation.
 */
public final class Perception {
    public record Observer(String name, String key, String dim, double x, double y, double z) {}
    public record Incident(String id, long tickMs, String dim, double x, double y, double z,
                           String kind, String actor, String actorKey, String victim, int severity) {}
    public enum Reaction { NONE, OBSERVE, WARN, INVESTIGATE, INTERVENE }

    private record Pending(Incident inc, String carrierKey, long deliverAtMs, int hops, int confidence) {}

    private final BridgeConfig cfg;
    private final AiStore store;
    private final List<Pending> pending = new ArrayList<>();

    public Perception(BridgeConfig cfg, AiStore store) { this.cfg = cfg; this.store = store; }

    /** Distance-limited hearing grows with severity; identification needs actual sight range. */
    public void report(Incident inc, List<Observer> everyone) {
        for (Observer o : everyone) {
            if (!o.dim().equals(inc.dim())) continue;
            if (o.name().equalsIgnoreCase(inc.victim()) || o.name().equalsIgnoreCase(inc.actor())) continue;
            double d = Math.sqrt(sq(o.x() - inc.x()) + sq(o.y() - inc.y()) + sq(o.z() - inc.z()));
            double hear = cfg.hearingRange * (0.5 + 0.25 * inc.severity());
            boolean sees = d <= cfg.sightRange;
            boolean hears = d <= hear;
            if (!sees && !hears) continue;
            int conf = (int) Math.max(20, Math.min(100, 100 - 80 * d / Math.max(hear, cfg.sightRange)));
            boolean identified = sees && d <= cfg.sightRange * 0.75;
            learn(o.key(), o.name(), inc, identified ? conf : conf / 2, 0, identified);
            if (cfg.autonomyLevel >= 2) pending.add(new Pending(inc, o.key(), System.currentTimeMillis() + cfg.gossipDelayMs, 1, conf));
        }
    }

    /** Called periodically: delivers delayed gossip to bots near the CARRIER's current position. */
    public void tick(List<Observer> everyone) {
        long now = System.currentTimeMillis();
        Iterator<Pending> it = pending.iterator();
        List<Pending> add = new ArrayList<>();
        while (it.hasNext()) {
            Pending p = it.next();
            if (p.deliverAtMs() > now) continue;
            it.remove();
            Observer carrier = null;
            for (Observer o : everyone) if (o.key().equals(p.carrierKey())) carrier = o;
            if (carrier == null || p.hops() > 3) continue;       // carrier gone/unloaded: the news stops here
            int conf = p.confidence() - 20;
            if (conf < 15) continue;
            for (Observer o : everyone) {
                if (o.key().equals(carrier.key()) || !o.dim().equals(carrier.dim())) continue;
                double reach = cfg.gossipRange * (dev.kingdomsai.bridge.social.Diplomacy.allied(store.data(), carrier.key(), o.key()) ? 2 : 1);
                if (Math.sqrt(sq(o.x() - carrier.x()) + sq(o.z() - carrier.z())) > reach) continue;
                if (alreadyKnows(o.key(), p.inc().id())) continue;
                learn(o.key(), o.name(), p.inc(), conf, p.hops(), false);
                add.add(new Pending(p.inc(), o.key(), now + cfg.gossipDelayMs, p.hops() + 1, conf));
            }
        }
        pending.addAll(add);
    }

    private boolean alreadyKnows(String key, String incidentId) {
        Model.Npc n = store.data().npcs.get(key);
        if (n == null) return false;
        for (Model.Mem m : n.memories) if (("#" + incidentId).equals(m.about)) return true;
        return false;
    }

    private void learn(String key, String name, Incident inc, int conf, int hops, boolean identified) {
        Model.Npc n = store.profile(name, key.startsWith("name:") ? null : key);
        String who = identified ? inc.actor() : "someone";
        String how = hops == 0 ? "saw" : "heard about";
        store.remember(n, hops == 0 ? "WITNESSED" : "HEARD",
                "I " + how + " " + who + " " + inc.kind() + (inc.victim() == null ? "" : " " + inc.victim()), "#" + inc.id(), conf, hops);
        if (identified && inc.actorKey() != null && hops == 0) {
            Model.Rel r = dev.kingdomsai.bridge.social.Trust.rel(n, inc.actorKey());
            r.label = inc.actor();
            r.trust = clamp(r.trust - 8 * inc.severity());
            r.fear = clamp(r.fear + 4 * inc.severity());
            r.lastSeenMs = System.currentTimeMillis();
        }
    }

    /** Advisory staged reaction from severity, confidence and the NPC's own nerve. */
    public static Reaction stage(Model.Npc n, int severity, int confidence) {
        if (confidence < 25) return Reaction.OBSERVE;
        if (severity <= 1) return Reaction.OBSERVE;
        if (severity == 2) return Reaction.WARN;
        if (severity == 3) return n.brave > 0.4f ? Reaction.INVESTIGATE : Reaction.WARN;
        return n.brave > 0.3f ? Reaction.INTERVENE : Reaction.INVESTIGATE;
    }

    private static int clamp(int v) { return Math.max(-100, Math.min(100, v)); }
    private static double sq(double v) { return v * v; }
}
