package dev.kingdomsai.bridge.mission;

import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.integration.McCompat;
import dev.kingdomsai.bridge.integration.UkBridge;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Squads + independent simultaneous missions. Real navigation only (UkBridge.walkTo, re-issued
 * when a member stops walking). Success is reported ONLY from measured arrival of live bots.
 * Teleport shortcuts and off-screen simulation are NOT implemented (documented in docs/STATUS.md);
 * members that are not loaded/resolvable count as unreachable and can fail the mission honestly.
 */
public final class Squads {
    private final BridgeConfig cfg;
    private final AiStore store;
    public Squads(BridgeConfig cfg, AiStore store) { this.cfg = cfg; this.store = store; }

    public Model.Squad create(String ownerUuid, String name, String commanderKey) {
        Model.Squad s = new Model.Squad();
        s.id = UUID.randomUUID().toString().substring(0, 8);
        s.name = name; s.groupOwner = ownerUuid; s.commander = commanderKey;
        s.createdMs = s.updatedMs = System.currentTimeMillis();
        if (commanderKey != null) s.members.add(commanderKey);
        store.data().squads.put(s.id, s);
        store.markDirty();
        return s;
    }

    public Model.Squad find(String ownerUuid, String nameOrId) {
        for (Model.Squad s : store.data().squads.values())
            if (ownerUuid.equals(s.groupOwner) && (s.name.equalsIgnoreCase(nameOrId) || s.id.equals(nameOrId))) return s;
        return null;
    }

    public List<Model.Squad> of(String ownerUuid) {
        List<Model.Squad> l = new ArrayList<>();
        for (Model.Squad s : store.data().squads.values()) if (ownerUuid.equals(s.groupOwner)) l.add(s);
        return l;
    }

    /** A bot may be in only one ACTIVE squad mission; returns the conflicting squad name or null. */
    public String conflict(String npcKey, Model.Squad except) {
        for (Model.Squad s : store.data().squads.values())
            if (s != except && s.members.contains(npcKey) && !MissionState.valueOf(s.state).terminal()
                    && !s.state.equals("PLANNED")) return s.name;
        return null;
    }

    public void assign(Model.Squad s, String objective, Model.Place dest, boolean returnAfter) {
        s.objective = objective; s.destName = dest.name; s.destX = dest.x; s.destZ = dest.z;
        s.returnAfter = returnAfter; s.outcome = ""; s.unreachableSinceMs = 0;
        s.startedMs = System.currentTimeMillis();
        set(s, MissionState.PREPARING, "Orders received: " + objective + " -> " + dest.name);
    }

    public void cancel(Model.Squad s) {
        for (String k : s.members) { Model.Npc n = store.data().npcs.get(k); if (n != null) UkBridge.stopWalking(n.name); }
        s.outcome = "Cancelled by order";
        set(s, MissionState.CANCELLED, "Mission cancelled.");
    }

    public void returnToBase(Model.Squad s, Model.Place base) {
        s.destName = "base"; s.destX = base.x; s.destZ = base.z; s.objective = "RETURN";
        set(s, MissionState.RETURNING, "Returning to base.");
    }

    private void set(Model.Squad s, MissionState st, String report) {
        s.state = st.name(); s.updatedMs = System.currentTimeMillis(); s.lastReport = report; store.markDirty();
        if (st == MissionState.COMPLETED && s.groupOwner != null) {
            Model.Group g = store.data().groups.get(s.groupOwner);
            for (String k : s.members) {
                Model.Npc n = store.data().npcs.get(k);
                if (n != null) dev.kingdomsai.bridge.social.Trust.award(n, s.groupOwner, g == null ? "" : g.ownerName, 5, s.updatedMs);
            }
        }
    }

    /** Called ~once per second from the server tick. */
    public void tick(MinecraftServer server, java.util.function.BiConsumer<String, String> notifyOwner) {
        long now = System.currentTimeMillis();
        for (Model.Squad s : new ArrayList<>(store.data().squads.values())) {
            MissionState st = MissionState.valueOf(s.state);
            if (st.terminal() || st == MissionState.PLANNED) continue;
            String before = s.lastReport;

            if (now - s.startedMs > cfg.missionTimeoutMinutes * 60_000L && st != MissionState.EXECUTING && st != MissionState.WAITING) {
                s.outcome = "Timed out"; set(s, MissionState.FAILED, "Mission failed: timed out before arrival."); notifyOwner.accept(s.groupOwner, s.name + ": " + s.lastReport); continue;
            }

            int live = 0, near = 0;
            for (String k : s.members) {
                Model.Npc n = store.data().npcs.get(k);
                if (n == null) continue;
                ServerPlayerEntity bot = UkBridge.bot(server, n.name);
                if (bot == null) continue;
                live++;
                double d = Math.sqrt(sq(bot.getX() - s.destX) + sq(bot.getZ() - s.destZ));
                if (d <= cfg.arrivalRadius) near++;
                else if (st == MissionState.PREPARING || st == MissionState.TRAVELLING || st == MissionState.RETURNING) {
                    if (!UkBridge.walking(n.name)) {
                        boolean ok = UkBridge.walkTo(n.name, s.destX, bot.getY(), s.destZ);
                        if (!ok) dbgWalkFail(n.name);
                    }
                }
            }

            if (live == 0) {
                if (s.unreachableSinceMs == 0) s.unreachableSinceMs = now;
                if (now - s.unreachableSinceMs > 60_000L) {
                    s.outcome = "No squad member reachable (unloaded or missing)";
                    set(s, MissionState.FAILED, "Mission failed: no member could be reached.");
                }
            } else {
                s.unreachableSinceMs = 0;
                switch (st) {
                    case PREPARING -> set(s, MissionState.TRAVELLING, "Moving out to " + s.destName + ".");
                    case TRAVELLING -> {
                        if (near * 2 >= live) set(s, MissionState.ARRIVED, "Arrived at " + s.destName + " (" + near + "/" + live + " members present).");
                    }
                    case ARRIVED -> {
                        if (s.objective.equals("DEFEND")) set(s, MissionState.EXECUTING, "Holding " + s.destName + ".");
                        else { s.outcome = "Reached " + s.destName; set(s, MissionState.COMPLETED, "Objective complete: reached " + s.destName + "."); }
                    }
                    case RETURNING -> {
                        if (near * 2 >= live) { s.outcome = "Returned to base"; set(s, MissionState.COMPLETED, "Back at base."); }
                    }
                    default -> { }
                }
                if (MissionState.valueOf(s.state) == MissionState.COMPLETED && s.returnAfter && s.objective.equals("GO_TO")) {
                    Model.Group g = store.data().groups.get(s.groupOwner);
                    if (g != null && g.base != null) { s.returnAfter = false; returnToBase(s, g.base); }
                }
            }
            if (!before.equals(s.lastReport)) notifyOwner.accept(s.groupOwner, s.name + ": " + s.lastReport);
        }
    }

    private static void dbgWalkFail(String bot) { dev.kingdomsai.bridge.Log.dbg("walkTo refused for {}", bot); }
    private static double sq(double v) { return v * v; }
}
