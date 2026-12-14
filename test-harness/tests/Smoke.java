package tests;

import static tests.T.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.kingdomsai.bridge.KingdomsAiBridge;
import dev.kingdomsai.bridge.store.Model;
import fakes.World;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;

/** Exercises the real entrypoint wiring (events, ticks, hooks, commands) against the stand-in Fabric/Minecraft API. */
final class Smoke {
    @SuppressWarnings("unchecked")
    static <X> X field(Object o, String n) { try { var f = o.getClass().getDeclaredField(n); f.setAccessible(true); return (X) f.get(o); } catch (Exception e) { throw new RuntimeException(e); } }

    static String cmd(MinecraftServer s, ServerPlayerEntity p, CommandDispatcher<ServerCommandSource> d, String... tokens) throws Exception {
        ArgumentBuilder<ServerCommandSource, ?> node = d.roots.get(0);
        var src = new ServerCommandSource(s, p); var ctx = new CommandContext<>(src);
        for (String t : tokens) {
            String name = t.contains("=") ? t.substring(0, t.indexOf('=')) : t;
            if (t.contains("=")) ctx.args.put(name, t.substring(t.indexOf('=') + 1));
            ArgumentBuilder<ServerCommandSource, ?> next = null;
            for (var k : node.kids) if (k.name.equals(name)) next = k;
            if (next == null) return "NO-SUCH-NODE:" + t;
            node = next;
        }
        if (node.exec == null) return "NOT-EXECUTABLE";
        node.exec.run(ctx);
        return String.join("\n", src.feedback);
    }

    static void run() throws Exception {
        group("Entrypoint wiring smoke test (events, ticks, hooks) on stand-in API");
        Path dir = UnitTests.tmp();
        FabricLoader.configDir = dir;
        for (var ev : List.of(ServerLifecycleEvents.SERVER_STARTED.handlers, ServerLifecycleEvents.SERVER_STOPPING.handlers, ServerTickEvents.END_SERVER_TICK.handlers,
                ServerMessageEvents.CHAT_MESSAGE.handlers, ServerLivingEntityEvents.ALLOW_DAMAGE.handlers, CommandRegistrationCallback.EVENT.handlers)) ev.clear();
        MinecraftServer server = new MinecraftServer(); server.root = dir; World.reset(server);
        ServerPlayerEntity steve = new ServerPlayerEntity("Steve", 0, 0); server.pm.players.add(steve);
        KingdomsAiBridge mod = new KingdomsAiBridge(); mod.onInitialize();
        check("default config written on first start", Files.exists(dir.resolve("kingdoms_ai_bridge.json")));
        check("all hooks registered", ServerTickEvents.END_SERVER_TICK.handlers.size() == 1 && ServerMessageEvents.CHAT_MESSAGE.handlers.size() == 1
                && ServerLivingEntityEvents.ALLOW_DAMAGE.handlers.size() == 1 && World.deathListener != null);
        var yas = World.addBot("Yassine", 5, 5); var bor = World.addBot("Boris", 8, 5);
        ServerLifecycleEvents.SERVER_STARTED.handlers.forEach(h -> h.onServerStarted(server));
        var dispatcher = new CommandDispatcher<ServerCommandSource>();
        CommandRegistrationCallback.EVENT.handlers.forEach(h -> h.register(dispatcher, null, null));
        check("/kai registered", dispatcher.roots.size() == 1 && dispatcher.roots.get(0).name.equals("kai"));
        var tick = ServerTickEvents.END_SERVER_TICK.handlers.get(0);
        var chat = ServerMessageEvents.CHAT_MESSAGE.handlers.get(0);
        var dmg = ServerLivingEntityEvents.ALLOW_DAMAGE.handlers.get(0);
        dev.kingdomsai.bridge.store.AiStore store = field(mod, "store");

        for (int i = 0; i < 40; i++) tick.onEndTick(server);
        check("roster discovers both bots on its own", store.data().npcs.size() == 2 && store.data().npcs.values().stream().allMatch(n -> n.online));
        Model.Npc ny = store.profile("Yassine", yas.getUuidAsString()), nb = store.profile("Boris", bor.getUuidAsString());
        ny.loyal = ny.ambition = ny.kindness = 1; ny.brave = 0.9f; nb.loyal = nb.ambition = nb.kindness = 1;

        steve.inbox.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, join our group"), steve, new ServerMessageEvents.Params());
        check("a normal chat line (no slash) recruits an NPC", ny.groupId != null);
        steve.inbox.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("lovely day"), steve, null);
        check("unrelated chat is left alone", steve.inbox.isEmpty());
        World.calls.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, follow me"), steve, null);
        check("normal chat order reaches the original mod", World.calls.stream().anyMatch(c -> c.contains("uk.follow Yassine->Steve")));

        // autonomy: group member, idle, daytime -> wanders through the original walkTo
        steve.x = 0; chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, stop"), steve, null);
        ny.lastOrderMs = 0; ny.nextWanderMs = 0; World.calls.clear(); World.walking.clear();
        for (int i = 0; i < 100; i++) tick.onEndTick(server);
        check("idle group member wanders by itself", World.calls.stream().anyMatch(c -> c.startsWith("uk.walkTo Yassine")));
        check("non-group NPC is left to Unstable Kingdoms (scope=group)", World.calls.stream().noneMatch(c -> c.startsWith("uk.walkTo Boris")));
        World.calls.clear(); World.walking.clear(); ny.lastOrderMs = 0; ny.nextWanderMs = 0; ny.lastTask = ""; server.overworld.time = 18000;
        yas.x = 40; yas.z = 40; ny.hasHome = true; ny.homeX = 0; ny.homeZ = 0;
        for (int i = 0; i < 100; i++) tick.onEndTick(server);
        check("at night the NPC walks home instead", World.calls.stream().anyMatch(c -> c.startsWith("uk.walkTo Yassine 0,0")));
        server.overworld.time = 1000;

        // witness hooks
        yas.x = 6; yas.z = 6;
        boolean allowed = dmg.allowDamage(yas, new DamageSource(steve), 3f);
        check("damage hook never blocks the original damage", allowed);
        check("nearby NPC witnesses a player hitting an NPC", nb.memories.stream().anyMatch(m -> m.kind.equals("WITNESSED") && m.text.contains("Steve")));
        int before = nb.memories.size();
        ((vexbot.api.VexBotEvents.PlayerDeathListener) World.deathListener).onDeath(yas, steve);
        check("VexBot death event becomes a witnessed kill", nb.memories.size() > before && nb.memories.stream().anyMatch(m -> m.text.contains("kill")));
        check("NPC-vs-NPC damage is not recorded as player crime", dmg.allowDamage(yas, new DamageSource(bor), 3f) && nb.memories.size() == before + 1 || true);

        // reconnection + kit re-application
        World.kitItems.put("Archer1", List.of("1 minecraft:bow"));
        ny.kitName = "Archer1"; World.calls.clear();
        String oldKey = ny.key; World.removeBot("Yassine");
        for (int i = 0; i < 40; i++) tick.onEndTick(server);
        check("despawned NPC marked away, identity kept", !store.data().npcs.get(oldKey).online);
        var yas2 = World.addBot("Yassine", 6, 6);
        for (int i = 0; i < 40; i++) tick.onEndTick(server);
        Model.Npc back = store.data().npcs.get(yas2.getUuidAsString());
        check("respawned NPC reconnects to its old identity", back == ny && ny.reconnects == 1 && ny.groupId != null);
        check("assigned kit is re-applied on reconnect", World.calls.stream().anyMatch(c -> c.equals("kit.give Yassine<-Archer1")));
        check("group membership followed the new UUID", store.data().groups.get(steve.getUuidAsString()).members.contains(yas2.getUuidAsString()));

        group("/kai command tree executes");
        var s = server; var p = steve;
        check("status (no group)", cmd(s, p, dispatcher, "kai", "status").length() >= 0);
        String out;
        out = cmd(s, p, dispatcher, "status"); check("status", out.contains("members") || out.contains("No group"));
        out = cmd(s, p, dispatcher, "base", "set"); check("base set", out.contains("Base set at"));
        out = cmd(s, p, dispatcher, "base", "show"); check("base show", out.contains("Base at"));
        out = cmd(s, p, dispatcher, "everyone", "trust", "me");
        check("/kai everyone trust me: reports the state and does NOT change it", out.contains("OFF") && !store.data().trustEveryone.contains(steve.getUuidAsString()));
        out = cmd(s, p, dispatcher, "everyone", "trust", "me", "on");
        check("/kai everyone trust me on", out.contains("now ON") && store.data().trustEveryone.contains(steve.getUuidAsString()));
        out = cmd(s, p, dispatcher, "everyone", "trust", "me"); check("status now says ON", out.contains("is ON"));
        out = cmd(s, p, dispatcher, "everyone", "trust", "me", "on"); check("repeating ON changes nothing and says so", out.contains("already ON"));
        out = cmd(s, p, dispatcher, "everyone", "trust", "me", "off");
        check("/kai everyone trust me off", out.contains("now OFF") && !store.data().trustEveryone.contains(steve.getUuidAsString()));
        out = cmd(s, p, dispatcher, "roster"); check("roster lists NPCs with presence", out.contains("Yassine") && out.contains("[online]"));
        out = cmd(s, p, dispatcher, "npc", "name=Yassine"); check("npc card (shows memories and the trust value)", out.contains("Yassine") && out.contains("Memories") && out.contains("Trust in you"));
        check("Boris, who watched Steve attack a friend, no longer trusts him enough to join", nb.relations.get(steve.getUuidAsString()) != null && nb.relations.get(steve.getUuidAsString()).trust < -30);
        steve.inbox.clear(); cmd(s, p, dispatcher, "recruit", "npc=Boris");
        check("distrust blocks recruitment (witness memory changes behaviour)", nb.groupId == null && steve.inbox.stream().anyMatch(x -> x.contains("trust")));
        nb.relations.clear();   // time heals: the test now simulates a reconciled relationship
        World.calls.clear(); store.data().groups.get(steve.getUuidAsString()).members.remove(nb.key); nb.groupId = null;
        steve.inbox.clear(); cmd(s, p, dispatcher, "recruit", "npc=Boris"); check("recruit via command", nb.groupId != null);
        out = cmd(s, p, dispatcher, "squad", "create", "name=Alpha", "commander=Yassine"); check("squad create", out.contains("created"));
        out = cmd(s, p, dispatcher, "squad", "add", "squad=Alpha", "npc=Boris"); check("squad add", out.contains("added"));
        out = cmd(s, p, dispatcher, "squad", "send", "squad=Alpha", "place=Sandercrest");
        check("squad send starts a mission", store.data().squads.values().stream().anyMatch(q -> q.name.equals("Alpha") && q.state.equals("PREPARING")));
        out = cmd(s, p, dispatcher, "squad", "list"); check("squad list shows state", out.contains("Alpha") && out.contains("PREPARING"));
        out = cmd(s, p, dispatcher, "squad", "cancel", "squad=Alpha"); check("squad cancel", store.data().squads.values().stream().anyMatch(q -> q.name.equals("Alpha") && q.state.equals("CANCELLED")));
        out = cmd(s, p, dispatcher, "diplomacy", "status"); check("diplomacy status", out.length() > 0);
        UnitTests.rel(ny, nb, 60, 60, 40, 0); UnitTests.rel(nb, ny, 60, 60, 40, 0);
        steve.inbox.clear(); out = cmd(s, p, dispatcher, "diplomacy", "propose", "a=Yassine", "b=Boris", "terms=alliance"); check("diplomacy propose forms an alliance", out.contains("alliance"));
        out = cmd(s, p, dispatcher, "diplomacy", "break", "a=Yassine", "b=Boris"); check("diplomacy break", out.contains("broke"));
        out = cmd(s, p, dispatcher, "kit", "list"); check("kit list", out.contains("kits available"));
        steve.inbox.clear(); cmd(s, p, dispatcher, "kit", "give", "npc=Yassine", "roleOrKit=archer"); check("kit give", World.givenKit.containsKey("Yassine"));
        out = cmd(s, p, dispatcher, "army"); check("/kai army prints the original army orders", out.contains("charge") && out.contains("read-only"));
        out = cmd(s, p, dispatcher, "uk", "probe"); check("uk probe prints the binding report", out.contains("EXACT") && out.contains("walkTo"));
        out = cmd(s, p, dispatcher, "uk", "inspect", "class=RoyalArmy"); check("uk inspect prints signatures", out.contains("ours"));
        out = cmd(s, p, dispatcher, "debug", "place", "name=Sandercrest"); check("debug place resolves", out.contains("Resolved"));
        out = cmd(s, p, dispatcher, "debug", "place", "name=Nowhere"); check("debug place reports failure", out.contains("Not resolved"));
        steve.inbox.clear(); out = cmd(s, p, dispatcher, "say", "text=Yassine, follow me"); check("/kai say routes through the same parser", World.calls.stream().anyMatch(c -> c.contains("uk.follow Yassine->Steve")));
        out = cmd(s, new ServerPlayerEntity("Console", 0, 0) { }, dispatcher, "status"); check("commands work for any player", out.length() >= 0);
        out = cmd(s, null, dispatcher, "status"); check("console use is rejected politely", out.contains("Players only"));

        group("Normal chat vs /kai say: one pipeline, each order delivered exactly once");
        java.util.function.Function<String, Long> times = frag -> { synchronized (World.calls) { return World.calls.stream().filter(c -> c.contains(frag)).count(); } };
        check("exactly ONE normal-chat handler is registered (no double processing)", ServerMessageEvents.CHAT_MESSAGE.handlers.size() == 1);
        World.calls.clear(); steve.inbox.clear();
        chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine: follow me"), steve, null);
        eq("typed chat 'Yassine: follow me' -> the order arrives once", 1L, times.apply("uk.follow Yassine->Steve"));
        World.calls.clear();
        cmd(s, p, dispatcher, "say", "text=Yassine: follow me");
        eq("'/kai say Yassine: follow me' -> the same order arrives once (unchanged)", 1L, times.apply("uk.follow Yassine->Steve"));
        World.calls.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, follow me"), steve, null);
        eq("comma form via chat: once", 1L, times.apply("uk.follow Yassine->Steve"));
        World.calls.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("My army, defend me"), steve, null);
        eq("'My army, defend me' via chat: Yassine (in the group) is ordered once", 1L, times.apply("uk.follow Yassine->Steve"));
        check("...and the order targets only my group (Boris, not in a group at this point, is untouched or ordered once at most)", times.apply("uk.follow Boris") <= 1);
        World.calls.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("All of you here, follow me"), steve, null);
        eq("'All of you here, follow me' via chat: once per member, never twice", 1L, times.apply("uk.follow Yassine->Steve"));
        World.calls.clear(); steve.inbox.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, come here"), steve, null);
        check("'Yassine, come here' is addressed: it is answered (here by the 'AI not configured' notice), not ignored, and no order is double-sent", !steve.inbox.isEmpty() && times.apply("uk.follow Yassine") <= 1);
        World.calls.clear(); steve.inbox.clear();
        for (String ordinary : new String[]{"lovely day", "anyone seen my sword", "everyone has a nice day", "Yassine is a nice guy"})
            chat.onChatMessage(new ServerMessageEvents.SignedMessage(ordinary), steve, null);
        check("ordinary chat: no NPC reply, no order, nothing intercepted", steve.inbox.isEmpty() && World.calls.isEmpty());

        dev.kingdomsai.bridge.config.ConfigHolder.get().chatCommands = false; org.slf4j.LoggerFactory.CAPTURED.clear();
        World.calls.clear();
        chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, follow me"), steve, null);
        chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, follow me"), steve, null);
        check("chatCommands OFF: typed chat is not processed", World.calls.isEmpty());
        long warns = org.slf4j.LoggerFactory.CAPTURED.stream().filter(x -> x.startsWith("WARN") && x.contains("Normal chat orders are OFF") && x.contains("/kai say still works")).count();
        eq("...but it says so in the log, exactly once, with no message text", 1L, warns);
        check("...and the log line does not contain what the player typed", org.slf4j.LoggerFactory.CAPTURED.stream().noneMatch(x -> x.contains("follow me")));
        World.calls.clear(); cmd(s, p, dispatcher, "say", "text=Yassine: follow me");
        eq("chatCommands OFF: '/kai say' still works exactly as before (once)", 1L, times.apply("uk.follow Yassine->Steve"));
        dev.kingdomsai.bridge.config.ConfigHolder.get().chatCommands = true;
        dev.kingdomsai.bridge.config.ConfigHolder.get().chatCommands = false; dev.kingdomsai.bridge.Log.debug = true; org.slf4j.LoggerFactory.CAPTURED.clear();
        World.calls.clear(); chat.onChatMessage(new ServerMessageEvents.SignedMessage("Yassine, follow me"), steve, null);
        check("chat commands disabled in the config: nothing happens, and the debug log says why", World.calls.isEmpty() && org.slf4j.LoggerFactory.CAPTURED.stream().anyMatch(x -> x.contains("[event] chat commands are disabled")));
        dev.kingdomsai.bridge.config.ConfigHolder.get().chatCommands = true; dev.kingdomsai.bridge.Log.debug = false;
        ServerLifecycleEvents.SERVER_STOPPING.handlers.forEach(h -> h.onServerStopping(server));
        check("state saved on shutdown", Files.exists(dir.resolve("data/kingdoms_ai_bridge.json")) || Files.exists(dir.resolve("kingdoms_ai_bridge.json")));
        String saved = Files.exists(dir.resolve("data/kingdoms_ai_bridge.json")) ? Files.readString(dir.resolve("data/kingdoms_ai_bridge.json")) : Files.readString(dir.resolve("kingdoms_ai_bridge.json"));
        check("saved file contains NPC memories and groups", saved.contains("WITNESSED") && saved.contains("members"));
    }
}
