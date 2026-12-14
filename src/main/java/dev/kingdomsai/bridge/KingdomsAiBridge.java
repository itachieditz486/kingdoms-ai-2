package dev.kingdomsai.bridge;

import dev.kingdomsai.bridge.ai.OpenRouterClient;
import dev.kingdomsai.bridge.command.BridgeCommands;
import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.config.ConfigHolder;
import dev.kingdomsai.bridge.integration.KitBridge;
import dev.kingdomsai.bridge.integration.McCompat;
import dev.kingdomsai.bridge.integration.UkBridge;
import dev.kingdomsai.bridge.integration.VexBridge;
import dev.kingdomsai.bridge.intent.Orders;
import dev.kingdomsai.bridge.mission.Squads;
import dev.kingdomsai.bridge.perception.Perception;
import dev.kingdomsai.bridge.integration.Reflect;
import dev.kingdomsai.bridge.integration.UkSystems;
import dev.kingdomsai.bridge.social.Ambient;
import dev.kingdomsai.bridge.social.Autonomy;
import dev.kingdomsai.bridge.social.Diplomacy;
import dev.kingdomsai.bridge.social.Kits;
import dev.kingdomsai.bridge.social.Roster;
import dev.kingdomsai.bridge.store.AiStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

public final class KingdomsAiBridge implements ModInitializer {
    private BridgeConfig cfg;
    private AiStore store;
    private Squads squads;
    private Orders orders;
    private Perception perception;
    private Ambient ambient;
    private Roster roster;
    private KitBridge kitBridge;
    private final java.util.Random rng = new java.util.Random();
    private volatile MinecraftServer server;
    private final BridgeCommands commands = new BridgeCommands();
    private int tickCount;

    @Override
    public void onInitialize() {
        cfg = ConfigHolder.init(FabricLoader.getInstance().getConfigDir().resolve("kingdoms_ai_bridge.json"));
        if (!cfg.chatCommands) warnChatOffOnce();
        Log.info("Kingdoms AI Bridge starting. {} | UK adapter: {} | VexBot adapter: {} | Places: {}",
                cfg, UkBridge.available(), VexBridge.available(), UkBridge.hasPlaces());
        KitBridge.available(); UkSystems.present();   // touch classes so binding results are in REPORT
        for (String line : Reflect.REPORT) Log.info("[binding] {}", line);
        if (!UkBridge.available() || !VexBridge.available())
            Log.warn("Unstable Kingdoms or VexBot classes were not found; orders will report failures instead of faking success.");

        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            McCompat.bind(s);
            store = new AiStore(McCompat.worldDir(s).resolve("data"));
            store.load();
            OpenRouterClient ai = new OpenRouterClient(cfg);
            squads = new Squads(cfg, store);
            Diplomacy diplomacy = new Diplomacy(cfg, store);
            kitBridge = new KitBridge(s);
            orders = new Orders(cfg, store, squads, ai, diplomacy, new Kits(kitBridge), kitBridge);
            perception = new Perception(cfg, store);
            ambient = new Ambient(cfg, store, ai, diplomacy);
            roster = new Roster(store);
            commands.bind(orders, squads, store);
            Log.info("AI {}.", ai.ready() ? "configured (online features on)" : "NOT configured (offline rule-based orders only)");
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (store != null) { store.markDirty(); store.save(); } });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> commands.register(dispatcher));

        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (orders == null) return;
            tickCount++;
            if (tickCount % 20 == 0) {
                try {
                    squads.tick(s, (owner, msg) -> {
                        try {
                            ServerPlayerEntity p = s.getPlayerManager().getPlayer(UUID.fromString(owner));
                            if (p != null) McCompat.tell(p, "[Squad] " + msg);
                        } catch (IllegalArgumentException ignored) { }
                    });
                    perception.tick(observers(s));
                    ambient.tick(s, orders.managedBots(s));
                } catch (Throwable t) { Log.error("tick failed (continuing)", t); }
            }
            if (tickCount % 40 == 0) {
                try { refreshRoster(s); } catch (Throwable t) { Log.error("roster failed (continuing)", t); }
            }
            if (tickCount % 100 == 0) {
                try { runAutonomy(s); } catch (Throwable t) { Log.error("autonomy failed (continuing)", t); }
            }
            if (tickCount % 1200 == 0 && dev.kingdomsai.bridge.social.Trust.forgive(store.data(), System.currentTimeMillis())) store.markDirty();
            if (tickCount % 6000 == 0) store.save();
        });

        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (orders == null) { Log.dbg("[event] chat arrived before the server finished starting; ignored"); return; }
            if (!cfg.chatCommands) { warnChatOffOnce(); Log.dbg("[event] chat commands are disabled in the config; ignored"); return; }
            try { orders.handleChat(server, sender, message.getContent().getString()); }
            catch (Throwable t) {
                Log.error("chat order failed", t);
                McCompat.tell(sender, "[Kingdoms AI Bridge] Something went wrong handling that message (see the server log).");
            }
        });

        // Player hits an NPC -> witness incident (the original mod keeps handling the actual fight/guards).
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((LivingEntity victim, net.minecraft.entity.damage.DamageSource src, float amount) -> {
            try {
                if (perception == null || !(victim instanceof ServerPlayerEntity v)) return true;
                if (!(src.getAttacker() instanceof ServerPlayerEntity a) || a == v) return true;
                MinecraftServer s = server;
                if (s == null || !VexBridge.isBot(s, v.getName().getString()) || VexBridge.isBot(s, a.getName().getString())) return true;
                boolean lethal = v.getHealth() <= amount;
                incident(s, a, v, lethal ? "attack on" : "hit", lethal ? 4 : 2);
            } catch (Throwable t) { Log.error("damage hook failed (ignored)", t); }
            return true;
        });

        boolean deathHook = VexBridge.onDeath((victim, killer) -> {
            MinecraftServer s = server;
            if (s == null || perception == null || victim == null || killer == null || victim == killer) return;
            if (VexBridge.isBot(s, killer.getName().getString())) return;
            incident(s, killer, victim, "kill", 5);
        });
        Log.info("VexBot death listener: {}", deathHook ? "registered" : "unavailable");
    }

    /** Discovery + presence + reconnection; re-applies a kit this add-on assigned if the NPC respawned. */
    private void refreshRoster(MinecraftServer s) {
        List<Roster.Presence> present = new ArrayList<>();
        for (String n : orders.managedBots(s)) {
            ServerPlayerEntity b = UkBridge.bot(s, n);
            if (b != null) present.add(new Roster.Presence(n, b.getUuidAsString(), McCompat.dimOf(b), b.getX(), b.getZ()));
        }
        for (Roster.Event e : roster.update(present, System.currentTimeMillis())) {
            if (e.kind().equals("RECONNECTED") && cfg.reapplyKitOnReconnect) {
                var n = store.data().npcs.get(e.key());
                ServerPlayerEntity b = n == null ? null : UkBridge.bot(s, n.name);
                if (n != null && b != null && !n.kitName.isEmpty() && KitBridge.available())
                    Log.info("Re-applied kit {} to {}: {}", n.kitName, n.name, kitBridge.give(b, n.kitName));
            }
        }
    }

    /** Schedules + wandering for idle NPCs (group members by default); movement goes through the original mod. */
    private void runAutonomy(MinecraftServer s) {
        if (!cfg.wanderEnabled || cfg.autonomyLevel < 1 || !UkBridge.canWalk()) return;
        Autonomy.Phase phase = Autonomy.phase(McCompat.timeOfDay(s), cfg);
        long now = System.currentTimeMillis();
        for (String name : orders.managedBots(s)) {
            ServerPlayerEntity bot = UkBridge.bot(s, name);
            if (bot == null) continue;
            var n = store.profile(name, bot.getUuidAsString());
            if (cfg.autonomyScope.equals("group") && n.groupId == null) continue;
            if (n.groupId != null) {
                var g = store.data().groups.get(n.groupId);
                if (g != null && g.base != null && g.base.dim.equals(McCompat.dimOf(bot))) { n.hasHome = true; n.homeX = g.base.x; n.homeZ = g.base.z; }
            }
            boolean mission = squads.conflict(n.key, null) != null;
            Autonomy.Body body = new Autonomy.Body(bot.getX(), bot.getZ(), UkBridge.walking(name));
            Autonomy.decide(n, body, phase, mission, now, rng, cfg).ifPresent(act -> {
                if (!UkBridge.walkTo(name, act.x(), bot.getY(), act.z())) n.lastTask = "idle";
            });
        }
    }

    private boolean warnedChatOff;

    /**
     * Normal chat and /kai say share one pipeline (Orders.handleChat); the only difference is that chat is gated by the
     * chatCommands setting. When it is OFF, chat lines are not examined at all, which looks like "NPCs ignore me". Say so once.
     * (No message text is logged.)
     */
    private void warnChatOffOnce() {
        if (warnedChatOff) return;
        warnedChatOff = true;
        Log.warn("Normal chat orders are OFF (chatCommands=false in config/kingdoms_ai_bridge.json), so typed chat is NOT being checked for NPC addressing. "
                + "/kai say still works. Turn 'Chat commands' ON in Mods > Kingdoms AI Bridge > Config to talk to NPCs in ordinary chat.");
    }

    private void incident(MinecraftServer s, ServerPlayerEntity actor, ServerPlayerEntity victim, String kind, int severity) {
        Perception.Incident inc = new Perception.Incident(UUID.randomUUID().toString().substring(0, 8), System.currentTimeMillis(),
                McCompat.dimOf(victim), victim.getX(), victim.getY(), victim.getZ(), kind,
                actor.getName().getString(), actor.getUuidAsString(), victim.getName().getString(), severity);
        perception.report(inc, observers(s));
    }

    private List<Perception.Observer> observers(MinecraftServer s) {
        List<Perception.Observer> out = new ArrayList<>();
        for (String n : orders.managedBots(s)) {
            ServerPlayerEntity b = UkBridge.bot(s, n);
            if (b == null) continue;
            out.add(new Perception.Observer(n, store.profile(n, b.getUuidAsString()).key, McCompat.dimOf(b), b.getX(), b.getY(), b.getZ()));
        }
        return out;
    }
}
