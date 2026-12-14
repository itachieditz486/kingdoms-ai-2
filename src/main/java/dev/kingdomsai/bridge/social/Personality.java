package dev.kingdomsai.bridge.social;

import dev.kingdomsai.bridge.store.Model;
import java.util.List;
import java.util.SplittableRandom;

/** Deterministic individual personality (stable across restarts) and behaviour-affecting decisions. */
public final class Personality {
    private Personality() {}

    private static final List<String> GOALS = List.of("keep the peace", "grow rich", "earn glory", "protect my people",
            "see the world", "serve my leader", "stay out of trouble", "settle an old score");
    private static final List<String> LIKES = List.of("quiet mornings", "good armour", "gold", "old stories", "open roads", "feasts", "honest dealing");
    private static final List<String> DISLIKES = List.of("thieves", "noise", "liars", "cowards", "taxes", "strangers with swords");

    public static Model.Npc generate(String name, String uuid) {
        Model.Npc n = new Model.Npc();
        n.key = uuid != null ? uuid : "name:" + name.toLowerCase();
        n.uuid = uuid; n.name = name;
        SplittableRandom r = new SplittableRandom((uuid != null ? uuid : name.toLowerCase()).hashCode() * 0x9E3779B97F4A7C15L);
        n.kindness = (float) r.nextDouble(); n.greed = (float) r.nextDouble(); n.brave = (float) r.nextDouble();
        n.honest = (float) r.nextDouble(); n.loyal = (float) r.nextDouble(); n.ambition = (float) r.nextDouble();
        n.goals.add(GOALS.get(r.nextInt(GOALS.size())));
        n.likes.add(LIKES.get(r.nextInt(LIKES.size())));
        n.dislikes.add(DISLIKES.get(r.nextInt(DISLIKES.size())));
        n.temperament = temperament(n);
        return n;
    }

    public static String temperament(Model.Npc n) {
        if (n.brave > 0.7f && n.loyal > 0.6f) return "dutiful and bold";
        if (n.brave < 0.3f) return "cautious";
        if (n.ambition > 0.7f) return "ambitious";
        if (n.greed > 0.7f) return "mercenary";
        if (n.kindness > 0.7f) return "warm-hearted";
        return "even-tempered";
    }

    public record Decision(boolean ok, String reason) {}

    /** Personality + relationship actually change what an NPC will do. */
    public static Decision willing(Model.Npc n, String intent, String commanderKey, boolean danger) {
        return willing(n, intent, commanderKey, danger, false);
    }

    /** trustAll = the commander switched "/kai everyone trust me" ON: trust-based refusals are skipped; courage and character still apply. */
    public static Decision willing(Model.Npc n, String intent, String commanderKey, boolean danger, boolean trustAll) {
        int trust = trustAll ? 100 : Trust.value(n, commanderKey);
        if (trust < Trust.REFUSE_BELOW)
            return new Decision(false, "I don't trust you enough for that yet (my trust in you is " + trust + "; do right by me, or give it time).");
        switch (intent) {
            case "ATTACK", "DEFEND" -> {
                float nerve = n.brave * 0.6f + n.loyal * 0.4f + trust / 400f;
                if (danger && nerve < 0.35f) return new Decision(false, "That's suicide. Find someone braver.");
            }
            case "RECRUIT" -> {
                float will = n.loyal * 0.3f + n.ambition * 0.3f + n.kindness * 0.2f + trust / 200f + 0.15f;
                if (will < 0.45f) return new Decision(false, "I have my own path. Maybe later.");
            }
            default -> { }
        }
        return new Decision(true, "");
    }
}
