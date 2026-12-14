package tests;

import static tests.T.*;

import dev.kingdomsai.bridge.Log;
import dev.kingdomsai.bridge.client.KaiConfigScreen;
import dev.kingdomsai.bridge.client.KaiModMenu;
import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.config.ConfigEditor;
import dev.kingdomsai.bridge.config.ConfigHolder;
import dev.kingdomsai.bridge.intent.IntentParser;
import fakes.World;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.slf4j.LoggerFactory;

/** Addressing, group phrases, the diagnosable chat path, and the config screen/editor. */
final class ChatPathTests {
    static final List<String> ROSTER = List.of("Yassine", "Ann", "Ann Marie", "Sir Lancelot the Brave", "Boris");
    static final List<String> SQUADS = List.of("Alpha", "Red Squad");
    static IntentParser.Addressed addr(String m) { return IntentParser.address(m, ROSTER, SQUADS); }
    static void npc(String name, String msg, String rest) {
        var a = addr(msg);
        check("\"" + msg + "\" -> " + name, a.kind() == IntentParser.Addressed.Kind.NPC && a.names().equals(List.of(name)) && a.rest().equals(rest) || false);
        if (!(a.kind() == IntentParser.Addressed.Kind.NPC && a.names().equals(List.of(name)) && a.rest().equals(rest))) System.out.println("        got " + a);
    }
    static void none(String msg) { var a = addr(msg); check("ordinary chat not intercepted: \"" + msg + "\"" + (a.kind() == IntentParser.Addressed.Kind.NONE ? "" : "  (got " + a + ")"), a.kind() == IntentParser.Addressed.Kind.NONE); }
    static void grp(String msg, String scope) { var a = addr(msg); check("group phrase \"" + msg + "\" -> " + scope + (a.kind() == IntentParser.Addressed.Kind.ALL && a.scope().equals(scope) ? "" : "  (got " + a + ")"), a.kind() == IntentParser.Addressed.Kind.ALL && a.scope().equals(scope)); }

    static void parsing() {
        group("Addressing: single-word names and the three separators");
        npc("Yassine", "Yassine, hello", "hello");
        npc("Yassine", "Yassine: hello", "hello");
        npc("Yassine", "Yassine hello", "hello");
        npc("Yassine", "Hey Yassine, how are you?", "how are you?");
        npc("Yassine", "hey yassine follow me", "follow me");
        npc("Yassine", "YASSINE ; stop", "stop");
        npc("Boris", "Boris \u060C follow me", "follow me");

        group("Addressing: multi-word names, longest live name wins");
        npc("Ann Marie", "Ann Marie, follow me", "follow me");
        npc("Ann Marie", "Ann Marie: hello there", "hello there");
        npc("Ann Marie", "Ann Marie hello", "hello");
        npc("Ann Marie", "Ann Marie follow me", "follow me");
        npc("Ann Marie", "ann   marie , stop", "stop");
        npc("Ann", "Ann, follow me", "follow me");
        npc("Ann", "Ann hello", "hello");
        npc("Sir Lancelot the Brave", "Sir Lancelot the Brave hello", "hello");
        npc("Sir Lancelot the Brave", "Hey sir lancelot the brave, attack Bob", "attack Bob");
        var sq = addr("Red Squad, attack Bob"); check("two-word squad name", sq.kind() == IntentParser.Addressed.Kind.SQUAD && sq.names().equals(List.of("Red Squad")));
        var onlyAnn = IntentParser.address("Ann Marie follow me", List.of("Ann"), List.of());
        check("a NON-live 'Ann Marie' is not mistaken for the live 'Ann'", onlyAnn.kind() == IntentParser.Addressed.Kind.NONE);
        check("the roster is the live one passed in (a name not live is never matched)", IntentParser.address("Zed, follow me", ROSTER, SQUADS).kind() == IntentParser.Addressed.Kind.NONE);

        group("Addressing: group phrases");
        grp("my army, follow me", "GROUP"); grp("my team attack Bob", "GROUP"); grp("My Army: return to base", "GROUP");
        grp("my army, how are you all?", "GROUP");
        grp("all of you here, return to base", "HERE"); grp("all of you here stop", "HERE");
        grp("everyone, follow me", "NEARBY"); grp("everyone follow me", "NEARBY"); grp("all, stop", "NEARBY"); grp("all follow me", "NEARBY"); grp("all of you, stop", "NEARBY");
        grp("everyone, please follow me", "NEARBY");
        grp("\u062C\u064A\u0634\u064A \u0627\u062A\u0628\u0639\u0646\u064A", "GROUP");
        grp("\u0627\u0644\u062C\u0645\u064A\u0639 \u0627\u0631\u062C\u0639\u0648\u0627", "NEARBY");
        check("group phrase carries no NPC names", addr("my army, follow me").names().isEmpty());

        group("Addressing: ordinary chat is NOT intercepted");
        none("everyone has a nice day"); none("all right, let's see"); none("all the best to you"); none("hello everyone"); none("nice weather today");
        none("Yassine is a nice guy"); none("Ann Marie is lovely"); none("Annabel is here"); none("Boris"); none("Yassine,"); none("my army of zombies is huge");
        none("I think everyone should relax"); none("anyone seen Ann Marie follow me"); none("");
    }

    // ---- routing through Orders ------------------------------------------------------------------------
    static void routing() {
        group("Multi-word NPC names in the world");
        FlowTests.Env e = new FlowTests.Env();
        var am = e.bot("Ann Marie", 7, 7); var an = e.bot("Ann", 9, 9);
        e.recruit(am); e.recruit(an);
        World.calls.clear(); e.say("Ann Marie, follow me");
        check("'Ann Marie, follow me' reaches Ann Marie only", e.called("uk.follow Ann Marie->Steve") && !e.called("uk.follow Ann->Steve"));
        World.calls.clear(); e.say("Ann, follow me");
        check("'Ann, follow me' reaches Ann only", e.called("uk.follow Ann->Steve") && !e.called("uk.follow Ann Marie"));
        World.calls.clear(); e.say("Hey Ann Marie, stop");
        check("greeting + multi-word name", e.called("uk.stopWalking Ann Marie") && !e.called("uk.stopWalking Ann\n"));

        group("Group addressing resolves to the player's own, loaded, nearby NPCs only");
        FlowTests.Env g = new FlowTests.Env();
        var a = g.bot("Aria", 5, 5); var b = g.bot("Bram", 10, 0); var far = g.bot("Farin", 20, 0); var stranger = g.bot("Stranger", 8, 8);
        g.recruit(a); g.recruit(b); g.recruit(far); far.x = 200;   // recruited while in earshot, then walked far away
        World.calls.clear(); g.say("my army, follow me");
        check("'my army' = every loaded member of my group, wherever they are", g.called("uk.follow Aria") && g.called("uk.follow Bram") && g.called("uk.follow Farin"));
        check("...and never an NPC that is not in my group", !g.called("uk.follow Stranger"));
        World.calls.clear(); g.say("all of you here, follow me");
        check("'all of you here' = members within 32 blocks", g.called("uk.follow Aria") && g.called("uk.follow Bram") && !g.called("uk.follow Farin") && !g.called("uk.follow Stranger"));
        World.calls.clear(); g.say("everyone, follow me");
        check("'everyone' = my members within command range (64)", g.called("uk.follow Aria") && g.called("uk.follow Bram") && !g.called("uk.follow Farin") && !g.called("uk.follow Stranger"));
        World.calls.clear(); g.say("all follow me");
        check("'all follow me' works with a space", g.called("uk.follow Aria") && !g.called("uk.follow Stranger"));
        World.calls.clear(); g.say("My army, follow me");
        check("'My army, follow me' (capitalised, as typed)", g.called("uk.follow Aria") && g.called("uk.follow Bram") && !g.called("uk.follow Stranger"));
        World.calls.clear(); g.say("All of you here, defend me");
        check("'All of you here, defend me': nearby members stay with the player", g.called("uk.follow Aria->Steve") && g.called("uk.follow Bram->Steve") && !g.called("uk.follow Farin") && !g.called("uk.follow Stranger"));
        check("...and their task says they are defending the player", g.prof(a).lastTask.equals("defending Steve") && g.prof(b).lastTask.equals("defending Steve"));
        World.calls.clear(); g.say("Aria, protect me");
        check("single NPC 'protect me'", g.called("uk.follow Aria->Steve"));
        World.calls.clear(); g.say("my team, stop");
        check("'my team, stop' stops the whole group", g.called("uk.stopWalking Aria") && g.called("uk.stopWalking Bram") && g.called("uk.stopWalking Farin") && !g.called("uk.stopWalking Stranger"));
        World.calls.clear(); g.steve.inbox.clear();
        boolean handled = g.orders.handleChat(g.server, g.steve, "everyone has a nice day");
        check("ordinary 'everyone ...' chat is left alone: no reply, no order", !handled && g.steve.inbox.isEmpty() && World.calls.isEmpty());
        check("'my army of zombies is huge' is left alone", !g.orders.handleChat(g.server, g.steve, "my army of zombies is huge") && World.calls.isEmpty());

        FlowTests.Env n = new FlowTests.Env(); n.bot("Aria", 5, 5); n.say("my army, follow me");
        check("no group yet -> a clear message, not silence", n.heard("no group yet"));
        FlowTests.Env h = new FlowTests.Env(); var f2 = h.bot("Farin", 20, 0); h.recruit(f2); f2.x = 200; h.say("all of you here, stop");
        check("nobody close enough -> says so", h.heard("none of your group is within 32 blocks"));
        FlowTests.Env k = new FlowTests.Env(); k.bot("Aria", 5, 5); k.bot("Bram", 6, 6); World.notOurs.add("Bram");
        check("live roster text separates VexBot bots from the ones Unstable Kingdoms claims", k.orders.liveRosterText().contains("1 addressable") && k.orders.liveRosterText().contains("1 not claimed"));
    }

    // ---- diagnosable path ---------------------------------------------------------------------------------
    static boolean logHas(String frag) { synchronized (LoggerFactory.CAPTURED) { return LoggerFactory.CAPTURED.stream().anyMatch(s -> s.contains(frag)); } }

    static void diagnostics() throws Exception {
        group("Chat path: missing API key");
        LoggerFactory.CAPTURED.clear(); Log.debug = true;
        FlowTests.Env e = new FlowTests.Env(); var y = e.bot("Yassine", 5, 5); e.prof(y);
        boolean h = e.orders.handleChat(e.server, e.steve, "Yassine, tell me a story");
        check("addressed message is handled, not ignored", h);
        check("player is told the AI is not configured and exactly where to set it", e.heard("AI is not configured") && e.heard("Mods > Kingdoms AI Bridge > Config") && e.heard("OPENROUTER_API_KEY"));
        check("offline orders are still listed in that message", e.heard("follow me"));
        for (String stage : new String[]{"[chat]", "[address] kind=NPC", "[local] no offline rule matched", "[ai] not configured", "[reply]"}) check("debug stage logged: " + stage, logHas(stage));
        check("addressed-but-unknown messages always get an answer", e.steve.inbox.size() >= 1);
        Log.debug = false; LoggerFactory.CAPTURED.clear(); e.say("Yassine, tell me a story");
        check("with debug OFF the stage lines are not logged", !logHas("[chat]") && !logHas("[address]"));
        Log.debug = true;

        group("Chat path: every API failure shows the real error in the log and a short reason in chat");
        String[][] cases = {{"401", "HTTP 401", "rejected the API key"}, {"404", "HTTP 404", "endpoint or model wasn't found"}, {"429", "HTTP 429", "rate limiting"},
                            {"500", "HTTP 500", "server error"}, {"402", "HTTP 402", "no credit"}};
        for (String[] c : cases) {
            try (FlowTests.Fake f = new FlowTests.Fake()) {
                f.status = Integer.parseInt(c[0]); f.rawBody = true; f.raw = "{\"error\":{\"message\":\"Provider says no. key=" + FlowTests.KEY + "\"}}";
                FlowTests.Env env = FlowTests.aiEnv(f); var bot = env.bot("Yassine", 5, 5); env.recruit(bot);
                LoggerFactory.CAPTURED.clear(); env.steve.inbox.clear();
                env.orders.handleChat(env.server, env.steve, "Yassine, tell me a story");
                check("HTTP " + c[0] + ": chat says why", waitFor(() -> env.heard(c[1]) && env.heard(c[2]), 5000));
                check("HTTP " + c[0] + ": the real status and provider message are in the log", waitFor(() -> logHas(c[1]) && logHas("Provider says no"), 3000));
                check("HTTP " + c[0] + ": the key is redacted even when the provider echoes it", !logHas(FlowTests.KEY) && logHas("key=***"));
                check("HTTP " + c[0] + ": chat does not contain the key", env.steve.inbox.stream().noneMatch(s -> s.contains(FlowTests.KEY)));
                check("HTTP " + c[0] + ": simple orders are still mentioned as available", env.heard("follow me"));
            }
        }
        try (FlowTests.Fake f = new FlowTests.Fake()) {
            f.rawBody = true; f.raw = "<html>oops</html>";
            FlowTests.Env env = FlowTests.aiEnv(f); env.recruit(env.bot("Yassine", 5, 5)); env.steve.inbox.clear();
            env.orders.handleChat(env.server, env.steve, "Yassine, tell me a story");
            check("malformed provider answer -> short reason", waitFor(() -> env.heard("format I couldn't read"), 5000));
        }
        try (FlowTests.Fake f = new FlowTests.Fake()) {
            f.delayMs = 7500;
            FlowTests.Env env = FlowTests.aiEnv(f); env.cfg.requestTimeoutSeconds = 5; env.recruit(env.bot("Yassine", 5, 5)); env.steve.inbox.clear(); LoggerFactory.CAPTURED.clear();
            env.orders.handleChat(env.server, env.steve, "Yassine, tell me a story");
            check("timeout -> short reason with the limit", waitFor(() -> env.heard("took too long") && env.heard("5 s"), 9000));
            check("timeout is in the log", waitFor(() -> logHas("HttpTimeoutException") || logHas("timed out"), 2000));
        }
        FlowTests.Fake dead = new FlowTests.Fake(); String url = dead.url(); dead.close();
        FlowTests.Env env = new FlowTests.Env(); env.cfg.apiKey = FlowTests.KEY; env.cfg.endpoint = url; env.cfg.minSecondsBetweenRequests = 1;
        env.rebuildOrders(new dev.kingdomsai.bridge.ai.OpenRouterClient(env.cfg)); env.recruit(env.bot("Yassine", 5, 5)); env.steve.inbox.clear(); LoggerFactory.CAPTURED.clear();
        env.orders.handleChat(env.server, env.steve, "Yassine, tell me a story");
        check("connection refused -> 'network error: ConnectException' in chat", waitFor(() -> env.heard("network error: ConnectException"), 8000));
        check("connection refused -> real exception in the log", waitFor(() -> logHas("ConnectException"), 2000));

        group("Chat path: success is traced end to end");
        try (FlowTests.Fake f = new FlowTests.Fake()) {
            f.content = "{\"intent\":\"CHAT\",\"say\":\"Good evening.\"}";
            FlowTests.Env ok = FlowTests.aiEnv(f); ok.recruit(ok.bot("Yassine", 5, 5)); ok.steve.inbox.clear(); LoggerFactory.CAPTURED.clear();
            ok.orders.handleChat(ok.server, ok.steve, "Yassine, good evening, how was the road");
            check("NPC answer reaches the player's chat", waitFor(() -> ok.heard("<Yassine> Good evening."), 5000));
            for (String stage : new String[]{"[chat]", "[address] kind=NPC", "[local] no offline rule matched", "[ai] sending request", "[ai] response ok", "[ai] answer parsed as intent=CHAT", "[reply]"})
                check("debug stage logged: " + stage, waitFor(() -> logHas(stage), 2000));
        }
        group("End to end with the AI on: the three single-NPC formats each get an answer");
        try (FlowTests.Fake f = new FlowTests.Fake()) {
            f.content = "{\"intent\":\"CHAT\",\"say\":\"Well met.\"}";
            FlowTests.Env ee = FlowTests.aiEnv(f); ee.recruit(ee.bot("Yassine", 5, 5));
            for (String fmt : new String[]{"Yassine, hello", "Yassine: hello", "Yassine hello"}) {
                Thread.sleep(1100); ee.steve.inbox.clear();
                ee.orders.handleChat(ee.server, ee.steve, fmt);
                check("'" + fmt + "' -> NPC answers in chat", waitFor(() -> ee.heard("<Yassine> Well met."), 5000));
            }
            Thread.sleep(1100); ee.steve.inbox.clear();
            ee.orders.handleChat(ee.server, ee.steve, "My army, how are you all?");
            check("'My army, how are you all?' -> answered too", waitFor(() -> !ee.steve.inbox.isEmpty(), 5000));
        }
        Log.debug = false;
        group("Secrets hygiene across the whole chat path");
        check("API key never appears in any log line", !logHas(FlowTests.KEY));
    }

    // ---- config editor + screen ---------------------------------------------------------------------------
    static void config() throws Exception {
        group("Config editor: save merges, preserves, protects");
        Path dir = UnitTests.tmp(); Path file = dir.resolve("kingdoms_ai_bridge.json");
        Files.writeString(file, "{\"schema\":1,\"apiKey\":\"old-key-0000\",\"endpoint\":\"https://openrouter.ai/api/v1/chat/completions\",\"model\":\"m0\",\"wanderRadius\":20.0,\"kitPool\":[\"Knight\"],\"futureField\":\"keep-me\",\"chatCommands\":true,\"debug\":false}");
        LoggerFactory.CAPTURED.clear();
        BridgeConfig live = ConfigHolder.init(file);
        check("existing settings are loaded", live.wanderRadius == 20.0 && live.kitPool.equals(List.of("Knight")) && live.model.equals("m0"));
        ConfigEditor ed = new ConfigEditor(live);
        ed.apiKey = "sk-NEW-1234567890"; ed.endpoint = "https://example.org/v1/chat"; ed.model = "vendor/model-x"; ed.chatCommands = false; ed.debug = true;
        eq("save result", "Saved.", ed.save().startsWith("Saved.") ? "Saved." : ed.save());
        String saved = Files.readString(file);
        check("new values written to the existing config file", saved.contains("sk-NEW-1234567890") && saved.contains("https://example.org/v1/chat") && saved.contains("vendor/model-x"));
        check("untouched fields keep their values", saved.contains("\"wanderRadius\":20.0") || saved.contains("\"wanderRadius\": 20.0"));
        check("list fields preserved", saved.contains("Knight"));
        check("unknown/future fields are preserved", saved.contains("futureField") && saved.contains("keep-me"));
        check("a backup of the previous file is kept", Files.exists(dir.resolve("kingdoms_ai_bridge.json.bak")) && Files.readString(dir.resolve("kingdoms_ai_bridge.json.bak")).contains("old-key-0000"));
        check("applied live without restart", live.apiKey.equals("sk-NEW-1234567890") && !live.chatCommands && live.debug && Log.debug);
        check("reloading the file gives the same values", ConfigHolder.init(file).model.equals("vendor/model-x") && ConfigHolder.get().apiKey.equals("sk-NEW-1234567890"));
        Log.debug = false;

        ConfigEditor bad = new ConfigEditor(ConfigHolder.get()); bad.endpoint = "http://evil.example.com/v1";
        String before = Files.readString(file);
        check("remote plain-http endpoint refused, file untouched", bad.save().startsWith("Not saved") && Files.readString(file).equals(before) && !ConfigHolder.get().endpoint.contains("evil"));
        bad.endpoint = "http://127.0.0.1:8080/v1"; check("localhost http is allowed", bad.validate() == null);
        bad.model = "  "; check("blank model refused", bad.validate() != null);
        Files.writeString(file, "{ not json"); ConfigEditor c2 = new ConfigEditor(ConfigHolder.get());
        check("a corrupt existing config is never overwritten", c2.save().contains("not valid JSON") && Files.readString(file).equals("{ not json"));

        group("Config editor: masking and the connection test");
        ConfigEditor m = new ConfigEditor(new BridgeConfig());
        eq("hidden by default", "***", m.shown("abc")); m.toggleShow(); eq("shown after toggle", "abc", m.shown("abc")); m.toggleShow(); eq("hidden again", "***", m.shown("abc"));
        Files.writeString(file, "{\"schema\":1}"); ConfigHolder.init(file);
        try (FlowTests.Fake f = new FlowTests.Fake()) {
            f.content = "OK";
            ConfigEditor t = new ConfigEditor(ConfigHolder.get()); t.apiKey = "sk-TEST-0000"; t.endpoint = f.url(); t.model = "x/y";
            String r = t.test().get(10, java.util.concurrent.TimeUnit.SECONDS);
            check("test connection OK uses the unsaved values", r.startsWith("OK") && f.auth.get().equals("Bearer sk-TEST-0000") && !ConfigHolder.get().endpoint.equals(f.url()));
            f.status = 401; f.rawBody = true; f.raw = "{\"error\":{\"message\":\"nope\"}}"; Thread.sleep(1100);
            ConfigEditor t2 = new ConfigEditor(ConfigHolder.get()); t2.apiKey = "sk-TEST-0000"; t2.endpoint = f.url(); t2.model = "x/y";
            String r2 = t2.test().get(10, java.util.concurrent.TimeUnit.SECONDS);
            check("test connection reports a rejected key", r2.startsWith("FAILED") && r2.contains("rejected the API key") && !r2.contains("sk-TEST"));
        }
        check("test with no key -> clear message", new ConfigEditor(new BridgeConfig()).test().get(3, java.util.concurrent.TimeUnit.SECONDS).contains("no API key"));
        FlowTests.Fake d = new FlowTests.Fake(); String durl = d.url(); d.close();
        ConfigEditor u = new ConfigEditor(ConfigHolder.get()); u.apiKey = "sk-TEST-0000"; u.endpoint = durl; u.model = "x/y";
        check("test against an unreachable server -> network error", u.test().get(10, java.util.concurrent.TimeUnit.SECONDS).contains("network error"));
        check("keys never reached the log", !logHas("sk-NEW-1234567890") && !logHas("sk-TEST-0000") && !logHas("old-key-0000"));
    }

    static ButtonWidget btn(KaiConfigScreen s, String prefix) { for (Object o : s.children) if (o instanceof ButtonWidget b && b.message.getString().startsWith(prefix)) return b; throw new IllegalStateException("no button " + prefix); }

    static void screen() throws Exception {
        group("Config screen (Mod Menu) behaviour on stand-in widgets");
        Path dir = UnitTests.tmp(); Path file = dir.resolve("kingdoms_ai_bridge.json");
        Files.writeString(file, "{\"schema\":1,\"apiKey\":\"existing-key-1\",\"wanderRadius\":18.0,\"futureField\":true}"); ConfigHolder.init(file);
        Screen parent = new Screen(Text.literal("parent")) {};
        KaiConfigScreen s = (KaiConfigScreen) new KaiModMenu().getModConfigScreenFactory().create(parent);
        check("Mod Menu entrypoint opens the config screen", s != null);
        s.client = new MinecraftClient(); s.textRenderer = new TextRenderer(); s.initForTest();
        List<TextFieldWidget> fields = new ArrayList<>(); for (Object o : s.children) if (o instanceof TextFieldWidget t) fields.add(t);
        eq("three text fields (key, endpoint, model)", 3, fields.size());
        TextFieldWidget key = fields.get(0), endpoint = fields.get(1), model = fields.get(2);
        eq("key field starts with the saved key", "existing-key-1", key.getText());
        eq("key is masked while typing/displaying", "*".repeat("existing-key-1".length()), key.renderedText());
        btn(s, "Show").press(); eq("Show reveals the key", "existing-key-1", key.renderedText()); check("button now says Hide", btn(s, "Hide") != null);
        btn(s, "Hide").press(); eq("Hide masks it again", "*".repeat("existing-key-1".length()), key.renderedText());
        check("endpoint and model are pre-filled", endpoint.getText().startsWith("https://") && !model.getText().isBlank());
        try (FlowTests.Fake f = new FlowTests.Fake()) {
            f.content = "OK";
            key.setText("sk-typed-0000"); endpoint.setText(f.url()); model.setText("x/y");
            btn(s, "Chat commands").press(); check("chat toggle flips", btn(s, "Chat commands: OFF") != null);
            btn(s, "Debug mode").press(); check("debug toggle flips", btn(s, "Debug mode: ON") != null);
            btn(s, "Test API").press();
            check("Test API connection reports success on screen", waitFor(() -> s.status().startsWith("OK"), 8000));
            check("testing did not save anything", !Files.readString(file).contains("sk-typed-0000"));
            btn(s, "Save").press();
            eq("Save reports success", "Saved.", s.status().startsWith("Saved.") ? "Saved." : s.status());
            String saved = Files.readString(file);
            check("typed values are in the config file", saved.contains("sk-typed-0000") && saved.contains("x/y"));
            check("other fields kept", saved.contains("futureField") && (saved.contains("\"wanderRadius\":18.0") || saved.contains("\"wanderRadius\": 18.0")));
        }
        DrawContext dc = new DrawContext(); s.render(dc, 0, 0, 0f);
        check("screen draws its title and labels", dc.drawn.contains("Kingdoms AI Bridge") && dc.drawn.contains("OpenRouter API key") && dc.drawn.contains("Model name"));
        check("after a successful save the Cancel button becomes Close", btn(s, "Close") != null);
        btn(s, "Close").press(); check("Close returns to the previous screen", s.client.current == parent);

        // Cancel discards unsaved edits
        String onDisk = Files.readString(file);
        KaiConfigScreen c = new KaiConfigScreen(parent); c.client = new MinecraftClient(); c.textRenderer = new TextRenderer(); c.initForTest();
        for (Object o : c.children) if (o instanceof TextFieldWidget t && t.hint.getString().equals("OpenRouter API key")) t.setText("sk-DISCARD-ME");
        btn(c, "Cancel").press();
        check("Cancel closes without saving", c.client.current == parent && Files.readString(file).equals(onDisk) && !ConfigHolder.get().apiKey.contains("DISCARD"));
        Log.debug = false;
    }
}
