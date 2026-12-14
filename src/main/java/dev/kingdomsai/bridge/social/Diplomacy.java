package dev.kingdomsai.bridge.social;

import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * NPC-to-NPC diplomacy at the ADD-ON layer (kind AI_PERSONAL). It never edits Unstable Kingdoms' faction
 * relations. Outcomes are deterministic functions of personality + the two NPCs' relationship values, with
 * a real negotiation: proposal -> accept / counter-offer / reject (with a reason) -> counter evaluated.
 * Effects: allies refuse to be ordered against each other (Orders), share local gossip at double range
 * (Perception), and alliances decay if trust collapses. MC-free for testing.
 */
public final class Diplomacy {
    public enum Terms { ALLIANCE, NON_AGGRESSION, RIVALRY }
    public record Outcome(boolean agreed, Terms terms, String summary, String lineA, String lineB) {}

    private final BridgeConfig cfg;
    private final AiStore store;
    public Diplomacy(BridgeConfig cfg, AiStore store) { this.cfg = cfg; this.store = store; }

    // ---- scoring ------------------------------------------------------------------------------

    /** How favourably `from` regards `to`, roughly -60..+60. */
    public static double affinity(Model.Npc from, Model.Npc to) {
        Model.Rel r = from.relations.get(to.key);
        double rel = r == null ? 0 : 0.45 * r.friendship + 0.35 * r.trust + 0.20 * r.respect - 0.15 * r.fear;
        double trait = 12 * (from.kindness - 0.5) + 8 * (from.honest - 0.5) - 8 * (from.greed - 0.5);
        double likeness = 6 * (1 - Math.abs(from.brave - to.brave)) - 3;
        return rel + trait + likeness;
    }

    private static String refusal(Model.Npc by, Model.Npc other) {
        Model.Rel r = by.relations.get(other.key);
        if (r != null && r.trust < 0) return "I don't trust you, " + other.name + ".";
        if (r != null && r.fear > 20) return "You frighten me, " + other.name + ". Not like this.";
        if (by.greed > 0.7f) return "What would I gain from it?";
        if (by.ambition > 0.7f) return "I answer to no one's banner but my own.";
        return "Not now, " + other.name + ".";
    }

    // ---- state helpers ------------------------------------------------------------------------

    public static Model.Agreement active(Model.Store st, String ka, String kb, Terms t) {
        for (Model.Agreement a : st.agreements)
            if ("ACTIVE".equals(a.status) && a.parties.contains(ka) && a.parties.contains(kb) && (t == null || a.terms.equals(t.name()))) return a;
        return null;
    }
    public static boolean allied(Model.Store st, String ka, String kb) { return active(st, ka, kb, Terms.ALLIANCE) != null; }
    public static boolean rivals(Model.Store st, String ka, String kb) { return active(st, ka, kb, Terms.RIVALRY) != null; }

    private Model.Agreement record(Model.Npc a, Model.Npc b, Terms t, String status, String why) {
        Model.Agreement g = new Model.Agreement();
        g.id = UUID.randomUUID().toString().substring(0, 8);
        g.parties.add(a.key); g.parties.add(b.key);
        g.terms = t.name(); g.status = status; g.reason = why; g.createdMs = System.currentTimeMillis();
        g.history.add(status + ": " + a.name + " / " + b.name + " (" + t + ") " + why);
        store.data().agreements.add(g);
        List<Model.Agreement> l = store.data().agreements;
        while (l.size() > 200) { int i = 0; while (i < l.size() && "ACTIVE".equals(l.get(i).status)) i++; if (i >= l.size()) break; l.remove(i); }
        store.markDirty();
        return g;
    }

    private void end(Model.Agreement g, String status, String why) {
        g.status = status; g.history.add(status + ": " + why); store.markDirty();
    }

    private static void bump(Model.Npc n, Model.Npc other, int friend, int trust, int respect, int fear) {
        Model.Rel r = n.relations.computeIfAbsent(other.key, k -> new Model.Rel());
        r.label = other.name;
        r.friendship = cl(r.friendship + friend); r.trust = cl(r.trust + trust); r.respect = cl(r.respect + respect); r.fear = cl(r.fear + fear);
        r.lastSeenMs = System.currentTimeMillis();
    }
    private static int cl(int v) { return Math.max(-100, Math.min(100, v)); }

    // ---- negotiation --------------------------------------------------------------------------

    /** `a` proposes `wanted` to `b`. Up to: proposal, counter-offer, evaluation of the counter. */
    public Outcome negotiate(Model.Npc a, Model.Npc b, Terms wanted) {
        Model.Store st = store.data();
        if (a.key.equals(b.key)) return new Outcome(false, wanted, "An NPC can't negotiate with itself.", "", "");
        if (active(st, a.key, b.key, wanted) != null) return new Outcome(false, wanted, a.name + " and " + b.name + " already have that arrangement.", "", "");

        if (wanted == Terms.RIVALRY) {
            if (affinity(a, b) > -10) return new Outcome(false, wanted, a.name + " has no quarrel with " + b.name + ".", "I've no quarrel with " + b.name + ".", "");
            Model.Agreement old = active(st, a.key, b.key, null);
            if (old != null) end(old, "BROKEN", a.name + " turned on " + b.name);
            Model.Agreement g = record(a, b, Terms.RIVALRY, "ACTIVE", a.name + " declared rivalry");
            bump(a, b, -20, -15, 0, 0); bump(b, a, -20, -20, 0, 8);
            return new Outcome(true, Terms.RIVALRY, a.name + " declared rivalry against " + b.name + ".", "Our paths part, " + b.name + ". As rivals.", "So be it.");
        }

        boolean history = rivals(st, a.key, b.key);
        double need = (wanted == Terms.ALLIANCE ? 28 : 12) + (history ? 15 : 0);
        if (affinity(a, b) < 5) return new Outcome(false, wanted, a.name + " isn't inclined to propose that to " + b.name + ".", "I'd rather not, " + b.name + ".", "");

        double bAff = affinity(b, a);
        if (bAff >= need) return seal(a, b, wanted, history, "accepted outright");

        if (wanted == Terms.ALLIANCE && bAff >= 12 + (history ? 15 : 0)) {
            // counter-offer: a lesser pact
            if (affinity(a, b) >= 10) return seal(a, b, Terms.NON_AGGRESSION, history, b.name + " countered with non-aggression");
            record(a, b, wanted, "REJECTED", "counter-offer refused by " + a.name);
            return new Outcome(false, wanted, b.name + " offered only a truce; " + a.name + " refused.", "A truce isn't enough.", "Then we have nothing to discuss.");
        }
        record(a, b, wanted, "REJECTED", refusal(b, a));
        return new Outcome(false, wanted, b.name + " rejected the " + wanted.name().toLowerCase().replace('_', ' ') + " proposal.", "Will you hear me, " + b.name + "?", refusal(b, a));
    }

    private Outcome seal(Model.Npc a, Model.Npc b, Terms t, boolean hadRivalry, String why) {
        Model.Agreement rv = active(store.data(), a.key, b.key, Terms.RIVALRY);
        if (rv != null) end(rv, "ENDED", "superseded by " + t);
        Model.Agreement lower = t == Terms.ALLIANCE ? active(store.data(), a.key, b.key, Terms.NON_AGGRESSION) : null;
        if (lower != null) end(lower, "ENDED", "upgraded to alliance");
        record(a, b, t, "ACTIVE", why);
        int f = t == Terms.ALLIANCE ? 12 : 5;
        bump(a, b, f, 10, 6, -5); bump(b, a, f, 10, 6, -5);
        String word = t == Terms.ALLIANCE ? "an alliance" : "a truce";
        return new Outcome(true, t, a.name + " and " + b.name + " agreed " + word + (hadRivalry ? " (ending their rivalry)." : "."),
                "Let there be " + word + " between us.", "Agreed, " + a.name + ".");
    }

    // ---- autonomous behaviour ------------------------------------------------------------------

    /** Called after two NPCs have actually interacted. Returns an outcome only if something happened. */
    public Optional<Outcome> consider(Model.Npc a, Model.Npc b) {
        if (!cfg.autonomousDiplomacy) return Optional.empty();
        Model.Store st = store.data();
        long now = System.currentTimeMillis();
        double ab = affinity(a, b), ba = affinity(b, a);

        Model.Agreement al = active(st, a.key, b.key, Terms.ALLIANCE);
        if (al != null) {
            if (ab < -10 && ba < -10) { end(al, "BROKEN", "trust collapsed"); return Optional.of(new Outcome(true, Terms.RIVALRY, "The alliance between " + a.name + " and " + b.name + " has broken.", "", "")); }
            return Optional.empty();
        }
        for (Model.Agreement g : st.agreements) {
            if (!g.parties.contains(a.key) || !g.parties.contains(b.key)) continue;
            if ("ACTIVE".equals(g.status) && !g.terms.equals(Terms.NON_AGGRESSION.name())) return Optional.empty();
            if ("REJECTED".equals(g.status) && now - g.createdMs < cfg.diplomacyCooldownMinutes * 60_000L) return Optional.empty();
        }
        if (ab >= 28 && ba >= 22) return Optional.of(negotiate(a, b, Terms.ALLIANCE));
        if (active(st, a.key, b.key, null) == null && ab >= 18 && ba >= 18) return Optional.of(negotiate(a, b, Terms.NON_AGGRESSION));
        if (ab <= -30 && ba <= -30 && !rivals(st, a.key, b.key)) return Optional.of(negotiate(a, b, Terms.RIVALRY));
        return Optional.empty();
    }

    /** Player-ordered rupture. */
    public Outcome breakPact(Model.Npc a, Model.Npc b) {
        Model.Agreement g = active(store.data(), a.key, b.key, null);
        if (g == null) return new Outcome(false, Terms.ALLIANCE, "No active agreement between " + a.name + " and " + b.name + ".", "", "");
        end(g, "BROKEN", a.name + " broke it");
        bump(b, a, -15, -30, -10, 0);
        return new Outcome(true, Terms.valueOf(g.terms), a.name + " broke the " + g.terms.toLowerCase().replace('_', ' ') + " with " + b.name + ".", "", "");
    }

    public List<String> describe(Model.Store st, String key) {
        List<String> out = new ArrayList<>();
        for (Model.Agreement g : st.agreements) {
            if (!g.parties.contains(key) || !"ACTIVE".equals(g.status)) continue;
            String other = g.parties.get(0).equals(key) ? g.parties.get(1) : g.parties.get(0);
            Model.Npc o = st.npcs.get(other);
            out.add(g.terms + " with " + (o == null ? other : o.name));
        }
        return out;
    }
}
