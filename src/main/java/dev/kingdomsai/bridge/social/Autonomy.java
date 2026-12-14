package dev.kingdomsai.bridge.social;

import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.store.Model;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Schedules and natural wandering decisions. Pure logic (the caller performs the actual walking via the
 * original mod). It only ever acts on NPCs that are idle, not on a squad mission, not recently ordered, and
 * not already walking, so it never fights player orders or Unstable Kingdoms' own behaviour.
 */
public final class Autonomy {
    public enum Phase { DAY, DUSK, NIGHT }
    public enum Kind { WANDER, GO_HOME }
    public record Action(Kind kind, double x, double z, String task) {}
    public record Body(double x, double z, boolean walking) {}

    private Autonomy() {}

    public static Phase phase(long timeOfDay, BridgeConfig c) {
        if (timeOfDay >= c.dawnStart || timeOfDay < c.duskStart) return Phase.DAY;
        return timeOfDay < c.nightStart ? Phase.DUSK : Phase.NIGHT;
    }

    private static boolean freeTask(String t) {
        return t == null || t.isEmpty() || t.equals("idle") || t.equals("wandering") || t.startsWith("resting");
    }

    public static Optional<Action> decide(Model.Npc n, Body b, Phase phase, boolean onMission, long now, RandomGenerator rng, BridgeConfig c) {
        if (onMission) return Optional.empty();
        String task = n.lastTask;
        if (task != null && (task.startsWith("heading") || task.startsWith("returning"))) {
            if (!b.walking() && now - n.lastOrderMs > 30_000) n.lastTask = "idle"; else return Optional.empty();
        }
        if (!freeTask(n.lastTask)) return Optional.empty();          // following / defending / attacking: not ours
        if (now - n.lastOrderMs < 60_000 || b.walking()) return Optional.empty();
        if (!n.hasHome) { n.hasHome = true; n.homeX = b.x(); n.homeZ = b.z(); }

        if (phase == Phase.DAY) {
            if (now < n.nextWanderMs) return Optional.empty();
            double span = c.wanderMaxSeconds - c.wanderMinSeconds;
            double pace = 1.4 - 0.8 * n.ambition;                    // ambitious NPCs roam sooner and farther
            n.nextWanderMs = now + (long) ((c.wanderMinSeconds + rng.nextDouble() * span) * pace * 1000);
            double radius = c.wanderRadius * (0.6 + 0.8 * n.ambition);
            double r = Math.sqrt(rng.nextDouble()) * radius, th = rng.nextDouble() * Math.PI * 2;
            n.lastTask = "wandering";
            return Optional.of(new Action(Kind.WANDER, n.homeX + r * Math.cos(th), n.homeZ + r * Math.sin(th), "wandering"));
        }
        double dh = Math.hypot(b.x() - n.homeX, b.z() - n.homeZ);
        if (dh > 6) { n.lastTask = "resting at home"; return Optional.of(new Action(Kind.GO_HOME, n.homeX, n.homeZ, "resting at home")); }
        n.lastTask = "resting";
        return Optional.empty();
    }
}
