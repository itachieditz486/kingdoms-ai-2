package dev.kingdomsai.bridge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.kingdomsai.bridge.integration.McCompat;
import dev.kingdomsai.bridge.integration.McCompat;
import dev.kingdomsai.bridge.integration.UkBridge;
import dev.kingdomsai.bridge.integration.UkSystems;
import dev.kingdomsai.bridge.intent.Intent;
import dev.kingdomsai.bridge.intent.IntentParser;
import dev.kingdomsai.bridge.intent.Orders;
import dev.kingdomsai.bridge.mission.MissionState;
import dev.kingdomsai.bridge.mission.Squads;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** /kai ... — explicit, deterministic equivalents of the chat orders (work even with the AI offline). */
public final class BridgeCommands {
    private volatile Orders orders;
    private volatile Squads squads;
    private volatile AiStore store;

    /** Commands register before the server exists; services are bound at SERVER_STARTED. */
    public void bind(Orders orders, Squads squads, AiStore store) { this.orders = orders; this.squads = squads; this.store = store; }

    public void register(CommandDispatcher<ServerCommandSource> d) {
        d.register(CommandManager.literal("kai")
            .then(CommandManager.literal("status").executes(c -> run(c, p -> orders.statusText(p.getUuidAsString()))))
            .then(CommandManager.literal("base")
                .then(CommandManager.literal("set").executes(c -> run(c, p -> orders.setBase(p))))
                .then(CommandManager.literal("outpost").executes(c -> run(c, p -> orders.setOutpost(p))))
                .then(CommandManager.literal("show").executes(c -> run(c, p -> {
                    Model.Group g = store.data().groups.get(p.getUuidAsString());
                    return g == null || g.base == null ? "No base set." : String.format("Base at %.0f, %.0f (%s).", g.base.x, g.base.z, g.base.dim);
                }))))
            .then(CommandManager.literal("npc").then(CommandManager.argument("name", StringArgumentType.string())
                .executes(c -> run(c, p -> describe(c.getSource().getServer(), StringArgumentType.getString(c, "name"), p.getUuidAsString())))))
            .then(CommandManager.literal("recruit").then(CommandManager.argument("npc", StringArgumentType.string())
                .executes(c -> run(c, p -> say(c.getSource().getServer(), p, StringArgumentType.getString(c, "npc"), "join my group", Intent.Type.RECRUIT)))))
            .then(CommandManager.literal("say").then(CommandManager.argument("text", StringArgumentType.greedyString())
                .executes(c -> run(c, p -> {
                    boolean handled = orders.handleChat(c.getSource().getServer(), p, StringArgumentType.getString(c, "text"));
                    return handled ? "" : "Start with an NPC/squad name, e.g. /kai say Alpha, go to <place>.";
                }))))
            .then(CommandManager.literal("squad")
                .then(CommandManager.literal("list").executes(c -> run(c, p -> orders.statusText(p.getUuidAsString()))))
                .then(CommandManager.literal("create").then(CommandManager.argument("name", StringArgumentType.word())
                    .executes(c -> run(c, p -> create(c.getSource().getServer(), p, StringArgumentType.getString(c, "name"), null)))
                    .then(CommandManager.argument("commander", StringArgumentType.string())
                        .executes(c -> run(c, p -> create(c.getSource().getServer(), p, StringArgumentType.getString(c, "name"), StringArgumentType.getString(c, "commander")))))))
                .then(CommandManager.literal("add").then(CommandManager.argument("squad", StringArgumentType.word())
                    .then(CommandManager.argument("npc", StringArgumentType.string())
                        .executes(c -> run(c, p -> add(c.getSource().getServer(), p, StringArgumentType.getString(c, "squad"), StringArgumentType.getString(c, "npc")))))))
                .then(CommandManager.literal("send").then(CommandManager.argument("squad", StringArgumentType.word())
                    .then(CommandManager.argument("place", StringArgumentType.greedyString())
                        .executes(c -> run(c, p -> order(c.getSource().getServer(), p, StringArgumentType.getString(c, "squad"), "go to " + StringArgumentType.getString(c, "place")))))))
                .then(CommandManager.literal("return").then(CommandManager.argument("squad", StringArgumentType.word())
                    .executes(c -> run(c, p -> order(c.getSource().getServer(), p, StringArgumentType.getString(c, "squad"), "return to base")))))
                .then(CommandManager.literal("cancel").then(CommandManager.argument("squad", StringArgumentType.word())
                    .executes(c -> run(c, p -> order(c.getSource().getServer(), p, StringArgumentType.getString(c, "squad"), "stop"))))))
            .then(CommandManager.literal("army").executes(c -> run(c, p -> "Royal Army (read-only view; this add-on issues no army orders): orders "
                    + UkSystems.armyOrders() + ", categories " + UkSystems.armyCategories() + ", recruiters " + UkSystems.armyRecruiters())))
            .then(CommandManager.literal("everyone").then(CommandManager.literal("trust").then(CommandManager.literal("me")
                .executes(c -> run(c, p -> orders.trustEveryoneStatus(p.getUuidAsString())))
                .then(CommandManager.literal("on").executes(c -> run(c, p -> orders.setTrustEveryone(p.getUuidAsString(), true))))
                .then(CommandManager.literal("off").executes(c -> run(c, p -> orders.setTrustEveryone(p.getUuidAsString(), false)))))))
            .then(CommandManager.literal("roster").executes(c -> run(c, p -> orders.liveRosterText() + "\n" + orders.rosterText(p.getUuidAsString()))))
            .then(CommandManager.literal("kit")
                .then(CommandManager.literal("list").executes(c -> run(c, p -> orders.kitList())))
                .then(CommandManager.literal("give").then(CommandManager.argument("npc", StringArgumentType.string())
                    .then(CommandManager.argument("roleOrKit", StringArgumentType.greedyString())
                        .executes(c -> run(c, p -> equip(c.getSource().getServer(), p, StringArgumentType.getString(c, "npc"), StringArgumentType.getString(c, "roleOrKit"))))))))
            .then(CommandManager.literal("diplomacy")
                .then(CommandManager.literal("status").executes(c -> run(c, p -> orders.diplomacyStatus(p.getUuidAsString()))))
                .then(CommandManager.literal("propose").then(CommandManager.argument("a", StringArgumentType.string())
                    .then(CommandManager.argument("b", StringArgumentType.string())
                        .then(CommandManager.argument("terms", StringArgumentType.word())
                            .executes(c -> run(c, p -> orders.diplomacyPropose(p, StringArgumentType.getString(c, "a"), StringArgumentType.getString(c, "b"), StringArgumentType.getString(c, "terms"))))))))
                .then(CommandManager.literal("break").then(CommandManager.argument("a", StringArgumentType.string())
                    .then(CommandManager.argument("b", StringArgumentType.string())
                        .executes(c -> run(c, p -> orders.diplomacyBreak(p, StringArgumentType.getString(c, "a"), StringArgumentType.getString(c, "b"))))))))
            .then(CommandManager.literal("uk")
                .then(CommandManager.literal("probe").executes(c -> run(c, p -> String.join("\n", UkBridge.probeReport()) + "\n" + UkSystems.summary() + "\nworld time: " + McCompat.timeSource())))
                .then(CommandManager.literal("inspect").then(CommandManager.argument("class", StringArgumentType.word())
                    .executes(c -> run(c, p -> String.join("\n", UkSystems.inspect(StringArgumentType.getString(c, "class"))))))))
            .then(CommandManager.literal("debug").then(CommandManager.literal("place")
                .then(CommandManager.argument("name", StringArgumentType.greedyString())
                    .executes(c -> run(c, p -> {
                        String n = StringArgumentType.getString(c, "name");
                        var r = UkBridge.resolvePlace(n);
                        return r.isPresent() ? "Resolved " + r.get() : "Not resolved. Raw: " + UkBridge.describePlace(n);
                    }))))));
    }

    private interface Body { String go(ServerPlayerEntity p) throws Exception; }

    private int run(CommandContext<ServerCommandSource> c, Body b) {
        ServerPlayerEntity p = c.getSource().getPlayer();
        if (orders == null) { c.getSource().sendFeedback(() -> Text.literal("Kingdoms AI Bridge is still starting."), false); return 0; }
        if (p == null) { c.getSource().sendFeedback(() -> Text.literal("Players only."), false); return 0; }
        try {
            String msg = b.go(p);
            if (msg != null && !msg.isEmpty()) c.getSource().sendFeedback(() -> Text.literal(msg), false);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFeedback(() -> Text.literal("Command failed: " + e.getClass().getSimpleName()), false);
            return 0;
        }
    }

    private String say(MinecraftServer s, ServerPlayerEntity p, String npc, String text, Intent.Type t) {
        orders.execute(s, p, new IntentParser.Addressed(IntentParser.Addressed.Kind.NPC, List.of(npc), text), Intent.of(t));
        return "";
    }

    private String equip(MinecraftServer s, ServerPlayerEntity p, String npc, String roleOrKit) {
        orders.execute(s, p, new IntentParser.Addressed(IntentParser.Addressed.Kind.NPC, List.of(npc), roleOrKit),
                new Intent(Intent.Type.EQUIP, List.of(), roleOrKit, "", ""));
        return "";
    }

    private String order(MinecraftServer s, ServerPlayerEntity p, String squad, String text) {
        Model.Squad sq = squads.find(p.getUuidAsString(), squad);
        if (sq == null) return "No squad called " + squad + ".";
        orders.handleChat(s, p, sq.name + ", " + text);
        return "";
    }

    private String create(MinecraftServer s, ServerPlayerEntity p, String name, String commander) {
        Model.Group g = orders.ensureGroup(p);
        if (squads.find(p.getUuidAsString(), name) != null) return "A squad called " + name + " already exists.";
        String ck = null;
        if (commander != null) {
            ServerPlayerEntity b = UkBridge.bot(s, commander);
            if (b == null) return "Commander " + commander + " isn't reachable.";
            ck = orders.keyOf(s, commander);
            if (!g.members.contains(ck)) return commander + " isn't in your group (use /kai recruit first).";
            if (!g.commanders.contains(ck)) g.commanders.add(ck);
        }
        squads.create(p.getUuidAsString(), name, ck);
        return "Squad " + name + " created" + (commander != null ? " under " + commander : "") + ".";
    }

    private String add(MinecraftServer s, ServerPlayerEntity p, String squad, String npc) {
        Model.Group g = store.data().groups.get(p.getUuidAsString());
        Model.Squad sq = squads.find(p.getUuidAsString(), squad);
        if (sq == null) return "No squad called " + squad + ".";
        if (UkBridge.bot(s, npc) == null) return npc + " isn't reachable.";
        String k = orders.keyOf(s, npc);
        if (g == null || !g.members.contains(k)) return npc + " isn't in your group (use /kai recruit first).";
        String c = squads.conflict(k, sq);
        if (c != null) return npc + " is on an active mission with " + c + ".";
        if (!sq.members.contains(k)) { sq.members.add(k); store.markDirty(); }
        return npc + " added to " + sq.name + ".";
    }

    private String describe(MinecraftServer s, String name, String ownerUuid) {
        ServerPlayerEntity b = UkBridge.bot(s, name);
        Model.Npc n = store.profile(name, b == null ? null : b.getUuidAsString());
        StringBuilder sb = new StringBuilder(n.name + " — " + n.temperament + String.format(" (brave %.0f%%, loyal %.0f%%, kind %.0f%%, greedy %.0f%%)",
                n.brave * 100, n.loyal * 100, n.kindness * 100, n.greed * 100));
        sb.append("\nGoal: ").append(n.goals.isEmpty() ? "none" : n.goals.get(0)).append(" | task: ").append(n.lastTask.isEmpty() ? "none" : n.lastTask);
        sb.append("\nTrust in you: ").append(dev.kingdomsai.bridge.social.Trust.value(n, ownerUuid)).append(" (refuses orders below ").append(dev.kingdomsai.bridge.social.Trust.REFUSE_BELOW).append(")")
          .append(store.data().trustEveryone.contains(ownerUuid) ? " - overridden: everyone-trusts-you is ON" : "");
        sb.append("\nMemories: ").append(n.memories.size());
        int from = Math.max(0, n.memories.size() - 3);
        for (int i = from; i < n.memories.size(); i++) sb.append("\n - ").append(n.memories.get(i).text).append(" (").append(n.memories.get(i).confidence).append("%)");
        return sb.toString();
    }
}
