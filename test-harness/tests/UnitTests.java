package tests;

import static tests.T.*;

import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.intent.Intent;
import dev.kingdomsai.bridge.intent.IntentParser;
import dev.kingdomsai.bridge.perception.Perception;
import dev.kingdomsai.bridge.social.*;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import java.nio.file.*;
import java.util.*;

final class UnitTests {
    static Path tmp() { try { return Files.createTempDirectory("kai"); } catch (Exception e) { throw new RuntimeException(e); } }
    static Model.Npc npc(String name, String key, float brave, float loyal, float kind, float greed, float amb) {
        Model.Npc n = new Model.Npc(); n.name = name; n.key = key; n.uuid = key;
        n.brave = brave; n.loyal = loyal; n.kindness = kind; n.greed = greed; n.ambition = amb; n.honest = 0.5f; return n;
    }
    static void rel(Model.Npc from, Model.Npc to, int friend, int trust, int respect, int fear) {
        Model.Rel r = new Model.Rel(); r.friendship = friend; r.trust = trust; r.respect = respect; r.fear = fear; from.relations.put(to.key, r);
    }

    static void parser() {
        group("IntentParser: addressing");
        var npcs = List.of("Yassine", "Boris"); var sq = List.of("Alpha");
        var a = IntentParser.address("Yassine, follow me", npcs, sq);
        eq("comma address -> NPC", IntentParser.Addressed.Kind.NPC, a.kind()); eq("rest", "follow me", a.rest());
        a = IntentParser.address("hey yassine follow me", npcs, sq);
        eq("greeting + case-insensitive name", IntentParser.Addressed.Kind.NPC, a.kind()); eq("rest after greeting", "follow me", a.rest());
        eq("squad address", IntentParser.Addressed.Kind.SQUAD, IntentParser.address("Alpha: go to Sandercrest", npcs, sq).kind());
        eq("everyone", IntentParser.Addressed.Kind.ALL, IntentParser.address("Everyone return to base", npcs, sq).kind());
        a = IntentParser.address("\u0627\u0644\u062C\u0645\u064A\u0639 \u0627\u0631\u062C\u0639\u0648\u0627", npcs, sq);
        eq("Arabic 'everyone'", IntentParser.Addressed.Kind.ALL, a.kind());
        eq("Arabic rest parses as RETURN_BASE", Intent.Type.RETURN_BASE, IntentParser.local(a.rest()).type());
        eq("ordinary chat is not an order", IntentParser.Addressed.Kind.NONE, IntentParser.address("nice weather today everyone", npcs, sq).kind());
        eq("unknown first word", IntentParser.Addressed.Kind.NONE, IntentParser.address("Bob, follow me", npcs, sq).kind());
        eq("single word is not addressed", IntentParser.Addressed.Kind.NONE, IntentParser.address("Yassine", npcs, sq).kind());

        group("IntentParser: local rules (offline)");
        eq("follow me", Intent.Type.FOLLOW, IntentParser.local("follow me").type());
        eq("Arabic follow", Intent.Type.FOLLOW, IntentParser.local("\u0627\u062A\u0628\u0639\u0646\u064A").type());
        var g = IntentParser.local("go to Sandercrest"); eq("go to", Intent.Type.GO_TO, g.type()); eq("place keeps case", "Sandercrest", g.place());
        eq("go to ... stop is NOT stop", Intent.Type.GO_TO, IntentParser.local("go to the bus stop").type());
        eq("stop", Intent.Type.STOP, IntentParser.local("stop").type());
        eq("stand down", Intent.Type.STOP, IntentParser.local("stand down now").type());
        eq("return to base", Intent.Type.RETURN_BASE, IntentParser.local("return to base").type());
        eq("set base", Intent.Type.SET_BASE, IntentParser.local("this is our base").type());
        var at = IntentParser.local("attack Bob."); eq("attack", Intent.Type.ATTACK, at.type()); eq("attack target trimmed", List.of("Bob"), at.targets());
        var df = IntentParser.local("defend the bridge"); eq("defend", Intent.Type.DEFEND, df.type()); eq("defend place", "the bridge", df.place());
        var ally = IntentParser.local("ally with Boris"); eq("alliance", Intent.Type.DIPLOMACY, ally.type()); eq("alliance terms", "ALLIANCE", ally.squad()); eq("alliance target", List.of("Boris"), ally.targets());
        eq("peace terms", "NON_AGGRESSION", IntentParser.local("make peace with Boris").squad());
        eq("rivalry terms", "RIVALRY", IntentParser.local("declare rivalry against Boris").squad());
        var eq1 = IntentParser.local("arm yourselves"); eq("arm yourselves", Intent.Type.EQUIP, eq1.type()); eq("default role", "soldier", eq1.place());
        eq("equip as archer", "archer", IntentParser.local("equip as archer").place());
        eq("Arabic go to", Intent.Type.GO_TO, IntentParser.local("\u0627\u0630\u0647\u0628 \u0625\u0644\u0649 Sandercrest").type());
        eq("small talk unknown", Intent.Type.UNKNOWN, IntentParser.local("what a lovely evening").type());

        group("IntentParser: model-output validation");
        var m = IntentParser.fromModel("{\"intent\":\"FOLLOW\",\"targets\":[\"A\"],\"place\":\"\",\"say\":\"On my way\"}");
        eq("valid JSON", Intent.Type.FOLLOW, m.type()); eq("say kept", "On my way", m.say());
        eq("code-fenced JSON", Intent.Type.GO_TO, IntentParser.fromModel("```json\n{\"intent\":\"GO_TO\",\"place\":\"X\"}\n```").type());
        eq("prose before JSON", Intent.Type.STOP, IntentParser.fromModel("Sure! {\"intent\":\"stop\"} done").type());
        eq("garbage", Intent.Type.UNKNOWN, IntentParser.fromModel("I cannot do that").type());
        eq("broken JSON", Intent.Type.UNKNOWN, IntentParser.fromModel("{\"intent\":\"FOLLOW\",").type());
        eq("unknown intent with speech -> CHAT only", Intent.Type.CHAT, IntentParser.fromModel("{\"intent\":\"DELETE_WORLD\",\"say\":\"hi\"}").type());
        eq("unknown intent without speech", Intent.Type.UNKNOWN, IntentParser.fromModel("{\"intent\":\"DELETE_WORLD\"}").type());
        StringBuilder many = new StringBuilder("{\"intent\":\"ATTACK\",\"targets\":[");
        for (int i = 0; i < 30; i++) many.append(i > 0 ? "," : "").append("\"T").append(i).append("\"");
        eq("targets capped at 12", 12, IntentParser.fromModel(many.append("]}").toString()).targets().size());
        eq("say clipped", 200, IntentParser.fromModel("{\"intent\":\"CHAT\",\"say\":\"" + "x".repeat(500) + "\"}").say().length());
        eq("place clipped", 60, IntentParser.fromModel("{\"intent\":\"GO_TO\",\"place\":\"" + "p".repeat(500) + "\"}").place().length());
    }

    static void personality() {
        group("Personality");
        var a1 = Personality.generate("Yassine", "u1"); var a2 = Personality.generate("Yassine", "u1"); var b = Personality.generate("Boris", "u2");
        check("deterministic per identity", a1.brave == a2.brave && a1.loyal == a2.loyal && a1.goals.equals(a2.goals));
        check("different NPCs differ", a1.brave != b.brave || a1.loyal != b.loyal || a1.greed != b.greed);
        check("traits within 0..1", a1.brave >= 0 && a1.brave <= 1 && a1.greed >= 0 && a1.greed <= 1);
        var coward = npc("C", "c", 0.1f, 0.1f, 0.5f, 0.5f, 0.5f);
        check("coward refuses dangerous attack", !Personality.willing(coward, "ATTACK", "p", true).ok());
        check("coward still follows", Personality.willing(coward, "FOLLOW", "p", false).ok());
        var hero = npc("H", "h", 0.9f, 0.9f, 0.5f, 0.5f, 0.5f);
        check("brave NPC attacks", Personality.willing(hero, "ATTACK", "p", true).ok());
        rel(hero, coward, 0, -50, 0, 0); hero.relations.put("p", hero.relations.get(coward.key));
        check("distrust blocks even a hero", !Personality.willing(hero, "ATTACK", "p", true).ok());
        var loner = npc("L", "l", 0.5f, 0.0f, 0.0f, 0.5f, 0.0f);
        check("disloyal, unambitious NPC declines recruitment", !Personality.willing(loner, "RECRUIT", "p", false).ok());
        var keen = npc("K", "k", 0.5f, 1f, 1f, 0.5f, 1f);
        check("loyal ambitious NPC accepts recruitment", Personality.willing(keen, "RECRUIT", "p", false).ok());
    }

    static void store() throws Exception {
        group("AiStore: persistence");
        Path dir = tmp(); AiStore s = new AiStore(dir); s.load();
        Model.Npc n = s.profile("Yassine", "u1");
        for (int i = 0; i < 55; i++) s.remember(n, "CHAT", "memory " + i, "x", 90, 0);
        eq("memories capped", AiStore.MAX_MEMORIES, n.memories.size());
        eq("oldest dropped", "memory 15", n.memories.get(0).text);
        s.markDirty(); s.save();
        AiStore s2 = new AiStore(dir); s2.load();
        Model.Npc r = s2.data().npcs.get("u1");
        check("roundtrip keeps NPC", r != null && r.name.equals("Yassine"));
        eq("roundtrip keeps memories", AiStore.MAX_MEMORIES, r.memories.size());
        check("roundtrip keeps traits", r.brave == n.brave && r.loyal == n.loyal);
        // second save makes a backup of the first
        s2.remember(r, "CHAT", "after backup", "x", 90, 0); s2.markDirty(); s2.save();
        check("backup file exists", Files.exists(dir.resolve("kingdoms_ai_bridge.json.bak")));
        Files.writeString(dir.resolve("kingdoms_ai_bridge.json"), "{ this is not json");
        AiStore s3 = new AiStore(dir); s3.load();
        check("corrupt file -> recovered from backup", s3.data().npcs.containsKey("u1"));
        eq("recovered backup is the previous version", AiStore.MAX_MEMORIES, s3.data().npcs.get("u1").memories.size());
        check("no temp file left behind", !Files.exists(dir.resolve("kingdoms_ai_bridge.json.tmp")));

        group("AiStore: newer schema is protected");
        Path d2 = tmp(); String future = "{\"schema\":99,\"npcs\":{\"zz\":{\"key\":\"zz\",\"name\":\"Future\"}}}";
        Files.writeString(d2.resolve("kingdoms_ai_bridge.json"), future);
        AiStore f = new AiStore(d2); f.load(); f.profile("New", "n1"); f.markDirty(); f.save();
        eq("future file untouched (read-only mode)", future, Files.readString(d2.resolve("kingdoms_ai_bridge.json")));

        group("AiStore: persistent identity + reconnection");
        AiStore st = new AiStore(tmp()); st.load();
        Model.Npc y = st.profile("Yassine", "uuid-1"); Model.Npc bo = st.profile("Boris", "uuid-b");
        st.remember(y, "CHAT", "I met the king", "k", 100, 0);
        Model.Group g = new Model.Group(); g.members.add("uuid-1"); g.commanders.add("uuid-1"); y.groupId = "owner"; st.data().groups.put("owner", g);
        Model.Squad sq = new Model.Squad(); sq.id = "s1"; sq.members.add("uuid-1"); sq.commander = "uuid-1"; st.data().squads.put("s1", sq);
        rel(bo, y, 40, 40, 0, 0);
        Model.Agreement ag = new Model.Agreement(); ag.parties.add("uuid-1"); ag.parties.add("uuid-b"); ag.terms = "ALLIANCE"; ag.status = "ACTIVE"; st.data().agreements.add(ag);
        Model.Npc y2 = st.profile("Yassine", "uuid-2");   // despawned, respawned with a new entity UUID
        check("same identity object (memories survive)", y2 == y && y2.memories.size() == 1);
        eq("re-keyed", "uuid-2", y2.key); eq("reconnect counted", 1, y2.reconnects); check("old uuid remembered", y2.previousUuids.contains("uuid-1"));
        check("group membership follows", g.members.contains("uuid-2") && !g.members.contains("uuid-1") && g.commanders.contains("uuid-2"));
        check("squad membership follows", sq.members.contains("uuid-2") && "uuid-2".equals(sq.commander));
        check("others' relations re-keyed", bo.relations.containsKey("uuid-2") && !bo.relations.containsKey("uuid-1"));
        check("agreements re-keyed", ag.parties.contains("uuid-2") && !ag.parties.contains("uuid-1"));
        check("no duplicate profile created", st.data().npcs.size() == 2);
        Model.Npc ph = st.profile("Mira", null); String phKey = ph.key;
        Model.Npc up = st.profile("Mira", "uuid-m");
        check("name-keyed placeholder upgraded to UUID", up == ph && "uuid-m".equals(up.key) && phKey.startsWith("name:") && up.reconnects == 0);
    }

    static void roster() {
        group("Roster: discovery / presence / reconnection");
        AiStore st = new AiStore(tmp()); st.load(); Roster r = new Roster(st);
        var ev = r.update(List.of(new Roster.Presence("A", "ua", "ow", 0, 0), new Roster.Presence("B", "ub", "ow", 5, 5)), 1000);
        eq("two NPCs discovered", 2L, ev.stream().filter(e -> e.kind().equals("DISCOVERED")).count());
        check("both online", st.data().npcs.get("ua").online && st.data().npcs.get("ub").online);
        ev = r.update(List.of(new Roster.Presence("A", "ua", "ow", 1, 1)), 2000);
        check("B reported LEFT", ev.stream().anyMatch(e -> e.kind().equals("LEFT") && e.name().equals("B")));
        check("B offline, last position kept", !st.data().npcs.get("ub").online && st.data().npcs.get("ub").lastX == 5);
        ev = r.update(List.of(new Roster.Presence("A", "ua", "ow", 1, 1), new Roster.Presence("B", "ub", "ow", 6, 6)), 3000);
        check("B RETURNED (same entity)", ev.stream().anyMatch(e -> e.kind().equals("RETURNED") && e.name().equals("B")));
        r.update(List.of(new Roster.Presence("A", "ua", "ow", 1, 1)), 4000);
        ev = r.update(List.of(new Roster.Presence("A", "ua", "ow", 1, 1), new Roster.Presence("B", "ub2", "ow", 7, 7)), 5000);
        check("B RECONNECTED under a new UUID", ev.stream().anyMatch(e -> e.kind().equals("RECONNECTED") && e.name().equals("B")));
        check("single identity, re-keyed", st.data().npcs.containsKey("ub2") && !st.data().npcs.containsKey("ub") && st.data().npcs.size() == 2);
        eq("reconnect count", 1, st.data().npcs.get("ub2").reconnects);
        check("not reported as DISCOVERED again", ev.stream().noneMatch(e -> e.kind().equals("DISCOVERED")));
        ev = r.update(List.of(new Roster.Presence("A", "ua", "ow", 1, 1), new Roster.Presence("B", "ub2", "ow", 7, 7)), 6000);
        check("reconnection is reported exactly once", ev.stream().noneMatch(e -> e.kind().equals("RECONNECTED")));
        AiStore st3 = new AiStore(tmp()); st3.load(); Roster r3 = new Roster(st3);
        r3.update(List.of(new Roster.Presence("C", "uc", "ow", 0, 0)), 1000); r3.update(List.of(), 2000);
        st3.profile("C", "uc2");   // another subsystem touches the new UUID first
        ev = r3.update(List.of(new Roster.Presence("C", "uc2", "ow", 0, 0)), 3000);
        check("reconnect still reported when another code path re-keyed first", ev.stream().anyMatch(e -> e.kind().equals("RECONNECTED")));
    }

    static void perception() {
        group("Perception: witnesses, confidence, gossip");
        BridgeConfig cfg = new BridgeConfig(); cfg.hearingRange = 24; cfg.sightRange = 32; cfg.gossipRange = 16; cfg.gossipDelayMs = 0; cfg.autonomyLevel = 2;
        AiStore st = new AiStore(tmp()); st.load(); Perception p = new Perception(cfg, st);
        var near = new Perception.Observer("Near", "k-near", "ow", 20, 0, 0);
        var mid = new Perception.Observer("Mid", "k-mid", "ow", 28, 0, 0);
        var far = new Perception.Observer("Far", "k-far", "ow", 80, 0, 0);
        var other = new Perception.Observer("Other", "k-oth", "nether", 5, 0, 0);
        var gossipNear = new Perception.Observer("GNear", "k-gn", "ow", 35, 0, 0);   // 15 from `near`, but 35 from the incident: beyond sight (32) and hearing (24)
        var inc = new Perception.Incident("i1", 0, "ow", 0, 0, 0, "hit", "Griefer", "p-griefer", "Victim", 2);
        p.report(inc, List.of(near, mid, far, other, gossipNear));
        Model.Npc nn = st.data().npcs.get("k-near"), nm = st.data().npcs.get("k-mid");
        check("close witness learns and identifies the actor", nn != null && nn.memories.stream().anyMatch(m -> m.kind.equals("WITNESSED") && m.text.contains("Griefer")));
        check("distant witness learns without identifying", nm != null && nm.memories.stream().anyMatch(m -> m.text.contains("someone") && !m.text.contains("Griefer")));
        check("out-of-range NPC learns nothing", !st.data().npcs.containsKey("k-far"));
        check("NPC in another dimension learns nothing", !st.data().npcs.containsKey("k-oth"));
        check("trust in the actor drops for witnesses (from that NPC's own baseline)", nn.relations.get("p-griefer").trust < Trust.baseline(nn) && nn.relations.get("p-griefer").fear > 0);
        check("memory records lower confidence at range", nm.memories.get(0).confidence < nn.memories.get(0).confidence);
        p.tick(List.of(near, mid, far, other, gossipNear));
        Model.Npc gn = st.data().npcs.get("k-gn");
        check("news spreads locally with hops (second-hand)", gn != null && gn.memories.stream().anyMatch(m -> m.kind.equals("HEARD") && m.hops >= 1));
        check("second-hand knowledge is less confident", gn.memories.stream().filter(m -> m.kind.equals("HEARD")).allMatch(m -> m.confidence < nn.memories.get(0).confidence));
        check("distant NPC never hears the gossip", !st.data().npcs.containsKey("k-far"));

        // allies hear at double range
        AiStore st2 = new AiStore(tmp()); st2.load(); Perception p2 = new Perception(cfg, st2);
        var carrier = new Perception.Observer("Carrier", "k-c", "ow", 5, 0, 0);
        var distant = new Perception.Observer("Distant", "k-d", "ow", 30, 0, 0);   // 25 from carrier: beyond gossipRange 16, within 32
        var inc2 = new Perception.Incident("i2", 0, "ow", 0, 0, 0, "kill", "Griefer", "pg", "Victim", 5);
        p2.report(inc2, List.of(carrier));
        p2.tick(List.of(carrier, distant));
        check("non-ally beyond gossip range stays ignorant", !st2.data().npcs.containsKey("k-d"));
        Model.Agreement ag = new Model.Agreement(); ag.parties.add("k-c"); ag.parties.add("k-d"); ag.terms = "ALLIANCE"; ag.status = "ACTIVE"; st2.data().agreements.add(ag);
        var inc3 = new Perception.Incident("i3", 0, "ow", 0, 0, 0, "kill", "Griefer", "pg", "Victim", 5);
        p2.report(inc3, List.of(carrier)); p2.tick(List.of(carrier, distant));
        check("an ally beyond normal range does hear", st2.data().npcs.containsKey("k-d"));

        group("Perception: advisory reaction stages");
        var brave = npc("B", "b", 0.9f, 0.5f, 0.5f, 0.5f, 0.5f); var timid = npc("T", "t", 0.1f, 0.5f, 0.5f, 0.5f, 0.5f);
        eq("low confidence -> only observe", Perception.Reaction.OBSERVE, Perception.stage(brave, 5, 10));
        eq("minor incident -> observe", Perception.Reaction.OBSERVE, Perception.stage(brave, 1, 90));
        eq("killing + brave -> intervene", Perception.Reaction.INTERVENE, Perception.stage(brave, 5, 90));
        eq("killing + timid -> investigate only", Perception.Reaction.INVESTIGATE, Perception.stage(timid, 5, 90));
    }

    static void diplomacy() {
        group("Diplomacy: negotiation");
        BridgeConfig cfg = new BridgeConfig();
        AiStore st = new AiStore(tmp()); st.load(); Diplomacy d = new Diplomacy(cfg, st);
        Model.Npc a = npc("Ayla", "a", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f), b = npc("Bram", "b", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        st.data().npcs.put("a", a); st.data().npcs.put("b", b);
        rel(a, b, 60, 60, 40, 0); rel(b, a, 60, 60, 40, 0);
        var o = d.negotiate(a, b, Diplomacy.Terms.ALLIANCE);
        check("friends form an alliance", o.agreed() && Diplomacy.allied(st.data(), "a", "b"));
        check("alliance strengthens the relationship", a.relations.get("b").friendship > 60 && b.relations.get("a").trust > 60);
        check("repeat proposal is recognised", !d.negotiate(a, b, Diplomacy.Terms.ALLIANCE).agreed());
        check("describe lists the pact", d.describe(st.data(), "a").stream().anyMatch(s -> s.contains("ALLIANCE") && s.contains("Bram")));
        var br = d.breakPact(a, b);
        check("breaking ends the alliance and costs trust", br.agreed() && !Diplomacy.allied(st.data(), "a", "b") && b.relations.get("a").trust < 60);

        Model.Npc c = npc("Cael", "c", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f), e = npc("Edda", "e", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        st.data().npcs.put("c", c); st.data().npcs.put("e", e);
        rel(c, e, 70, 70, 50, 0); rel(e, c, 25, 25, 10, 0);   // e is lukewarm: affinity ~25 -> below the 28 alliance bar, above the 12 truce bar
        var counter = d.negotiate(c, e, Diplomacy.Terms.ALLIANCE);
        check("lukewarm partner counters with a truce", counter.agreed() && counter.terms() == Diplomacy.Terms.NON_AGGRESSION && !Diplomacy.allied(st.data(), "c", "e"));
        check("truce is recorded as active", Diplomacy.active(st.data(), "c", "e", Diplomacy.Terms.NON_AGGRESSION) != null);

        Model.Npc f = npc("Fenn", "f", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f), h = npc("Hild", "h", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        st.data().npcs.put("f", f); st.data().npcs.put("h", h);
        rel(f, h, 60, 60, 0, 0); rel(h, f, 10, -10, 0, 0);
        var rej = d.negotiate(f, h, Diplomacy.Terms.ALLIANCE);
        check("distrustful partner rejects, giving a reason", !rej.agreed() && rej.lineB().contains("trust"));
        check("rejection recorded (cooldown basis)", st.data().agreements.stream().anyMatch(x -> x.status.equals("REJECTED")));
        check("no cooldown bypass for autonomous retries", d.consider(f, h).isEmpty());

        Model.Npc k = npc("Kor", "k", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f), m = npc("Mav", "m", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        st.data().npcs.put("k", k); st.data().npcs.put("m", m);
        var friendly = d.negotiate(k, m, Diplomacy.Terms.RIVALRY);
        check("won't declare rivalry on a neutral/friendly NPC", !friendly.agreed() && !Diplomacy.rivals(st.data(), "k", "m"));
        rel(k, m, -60, -60, 0, 0); rel(m, k, -60, -60, 0, 0);
        check("hostile NPCs can become rivals", d.negotiate(k, m, Diplomacy.Terms.RIVALRY).agreed() && Diplomacy.rivals(st.data(), "k", "m"));
        check("rivals refuse an alliance proposal", !d.negotiate(k, m, Diplomacy.Terms.ALLIANCE).agreed());

        group("Diplomacy: autonomous consideration");
        Model.Npc p1 = npc("Pia", "p1", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f), p2 = npc("Pol", "p2", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        st.data().npcs.put("p1", p1); st.data().npcs.put("p2", p2);
        rel(p1, p2, 70, 70, 40, 0); rel(p2, p1, 70, 70, 40, 0);
        var auto = d.consider(p1, p2);
        check("close friends autonomously ally", auto.isPresent() && auto.get().agreed() && Diplomacy.allied(st.data(), "p1", "p2"));
        check("nothing further once allied", d.consider(p1, p2).isEmpty());
        rel(p1, p2, -80, -80, -50, 0); rel(p2, p1, -80, -80, -50, 0);
        var brk = d.consider(p1, p2);
        check("alliance decays when trust collapses", brk.isPresent() && !Diplomacy.allied(st.data(), "p1", "p2"));
        cfg.autonomousDiplomacy = false;
        Model.Npc q1 = npc("Qui", "q1", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f), q2 = npc("Qen", "q2", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        rel(q1, q2, 80, 80, 80, 0); rel(q2, q1, 80, 80, 80, 0);
        check("autonomous diplomacy can be disabled", d.consider(q1, q2).isEmpty());
    }

    static void autonomy() {
        group("Autonomy: schedule and wandering");
        BridgeConfig c = new BridgeConfig();
        eq("dawn is day", Autonomy.Phase.DAY, Autonomy.phase(23500, c)); eq("morning is day", Autonomy.Phase.DAY, Autonomy.phase(1000, c));
        eq("dusk", Autonomy.Phase.DUSK, Autonomy.phase(12000, c)); eq("night", Autonomy.Phase.NIGHT, Autonomy.phase(18000, c));
        Random rng = new Random(7); long now = 1_000_000;
        Model.Npc n = npc("W", "w", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        var body = new Autonomy.Body(100, 100, false);
        var act = Autonomy.decide(n, body, Autonomy.Phase.DAY, false, now, rng, c);
        check("idle NPC wanders in daytime", act.isPresent() && act.get().kind() == Autonomy.Kind.WANDER);
        check("home anchored to the starting position", n.hasHome && n.homeX == 100 && n.homeZ == 100);
        double dist = Math.hypot(act.get().x() - 100, act.get().z() - 100);
        check("target stays within the (personality-scaled) radius", dist <= c.wanderRadius * 1.4 + 0.001);
        check("wander cooldown prevents spamming", Autonomy.decide(n, body, Autonomy.Phase.DAY, false, now + 1000, rng, c).isEmpty());
        var spread = new HashSet<Long>(); Model.Npc w2 = npc("W2", "w2", 0.5f, 0.5f, 0.5f, 0.5f, 0.9f);
        for (int i = 0; i < 20; i++) { w2.nextWanderMs = 0; var x = Autonomy.decide(w2, body, Autonomy.Phase.DAY, false, now + i * 100000L, rng, c); w2.lastTask = ""; if (x.isPresent()) spread.add(Math.round(x.get().x())); }
        check("destinations vary naturally", spread.size() > 5);
        Model.Npc busy = npc("B", "b", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f);
        check("squad mission blocks autonomy", Autonomy.decide(busy, body, Autonomy.Phase.DAY, true, now, rng, c).isEmpty());
        busy.lastTask = "following Steve";
        check("following blocks autonomy", Autonomy.decide(busy, body, Autonomy.Phase.DAY, false, now, rng, c).isEmpty());
        busy.lastTask = "defending base";
        check("defending blocks autonomy", Autonomy.decide(busy, body, Autonomy.Phase.DAY, false, now, rng, c).isEmpty());
        busy.lastTask = ""; busy.lastOrderMs = now - 10_000;
        check("recent player order blocks autonomy", Autonomy.decide(busy, body, Autonomy.Phase.DAY, false, now, rng, c).isEmpty());
        busy.lastOrderMs = 0;
        check("already walking blocks autonomy", Autonomy.decide(busy, new Autonomy.Body(0, 0, true), Autonomy.Phase.DAY, false, now, rng, c).isEmpty());
        Model.Npc arrived = npc("A", "a", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f); arrived.lastTask = "heading to Sandercrest"; arrived.lastOrderMs = now - 120_000;
        var back = Autonomy.decide(arrived, body, Autonomy.Phase.DAY, false, now, rng, c);
        check("finished 'heading to' task is released and NPC resumes life", back.isPresent());
        Model.Npc still = npc("S", "s", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f); still.lastTask = "heading to X"; still.lastOrderMs = now - 120_000;
        check("still walking to destination: not interrupted", Autonomy.decide(still, new Autonomy.Body(0, 0, true), Autonomy.Phase.DAY, false, now, rng, c).isEmpty());
        Model.Npc sleeper = npc("Z", "z", 0.5f, 0.5f, 0.5f, 0.5f, 0.5f); sleeper.hasHome = true; sleeper.homeX = 0; sleeper.homeZ = 0;
        var home = Autonomy.decide(sleeper, new Autonomy.Body(50, 50, false), Autonomy.Phase.NIGHT, false, now, rng, c);
        check("at night an NPC far away goes home", home.isPresent() && home.get().kind() == Autonomy.Kind.GO_HOME && home.get().x() == 0);
        sleeper.lastTask = "resting at home";
        var rest = Autonomy.decide(sleeper, new Autonomy.Body(1, 1, false), Autonomy.Phase.NIGHT, false, now, rng, c);
        check("at home during the night it rests (no wandering)", rest.isEmpty() && sleeper.lastTask.equals("resting"));
    }

    static void kits() {
        group("Kits: content-based role selection");
        Map<String, List<String>> kit = new LinkedHashMap<>();
        kit.put("Knight1", List.of("1 minecraft:netherite_helmet", "1 minecraft:netherite_chestplate", "1 minecraft:netherite_leggings", "1 minecraft:netherite_boots", "1 minecraft:netherite_sword", "1 minecraft:shield"));
        kit.put("Archer1", List.of("1 minecraft:leather_helmet", "1 minecraft:leather_chestplate", "1 minecraft:leather_leggings", "1 minecraft:leather_boots", "1 minecraft:bow", "64 minecraft:arrow"));
        kit.put("Soldier1", List.of("1 minecraft:iron_helmet", "1 minecraft:iron_chestplate", "1 minecraft:iron_sword"));
        kit.put("Naked", List.of("1 minecraft:stick"));
        kit.put("Broken", List.of());
        Kits.Source src = new Kits.Source() {
            public List<String> names() { return new ArrayList<>(kit.keySet()); }
            public boolean exists(String n) { return kit.containsKey(n); }
            public List<String> items(String n) { return kit.getOrDefault(n, List.of()); }
        };
        Kits k = new Kits(src);
        eq("archer -> the kit with a bow", "Archer1", k.select("archer", "npc1", List.of()).orElse(null));
        eq("knight -> heavy armour + melee", "Knight1", k.select("knight", "npc1", List.of()).orElse(null));
        check("soldier -> a melee armoured kit", Set.of("Knight1", "Soldier1").contains(k.select("soldier", "npc1", List.of()).orElse("")));
        eq("light -> unarmoured kit", "Naked", k.select("light", "npc1", List.of()).orElse(null));
        eq("exact kit name wins (case-insensitive)", "Archer1", k.select("archer1", "npc1", List.of()).orElse(null));
        eq("role alias: guard = soldier", "soldier", Kits.canonicalRole("guard")); eq("role alias: bowman = archer", "archer", Kits.canonicalRole("Bowman"));
        eq("deterministic per NPC", k.select("soldier", "npcX", List.of()), k.select("soldier", "npcX", List.of()));
        eq("pool restricts candidates", "Knight1", k.select("soldier", "npc1", List.of("knight")).orElse(null));
        check("no matching kit in pool -> empty, not a guess", k.select("archer", "npc1", List.of("knight")).isEmpty());
        check("unknown role -> empty", k.select("wizard", "npc1", List.of()).isEmpty());
        check("unreadable kit is never matched", !k.classify("Broken").melee() && !k.classify("Broken").ranged());
        Kits pathOnly = new Kits(new Kits.Source() { public List<String> names() { return List.of("P"); } public boolean exists(String n) { return true; }
            public List<String> items(String n) { return List.of("1 diamond_helmet", "1 diamond_chestplate", "1 diamond_sword", "1 bow"); } });
        check("item text without the namespace (e.g. '1 diamond_sword') is classified too", pathOnly.classify("P").melee() && pathOnly.classify("P").ranged() && pathOnly.classify("P").armor() == 3.0);
        check("crossbow counts as ranged", new Kits(new Kits.Source() { public List<String> names() { return List.of("X"); } public boolean exists(String n) { return true; } public List<String> items(String n) { return List.of("1 minecraft:crossbow"); } }).classify("X").ranged());
        check("'bow' does not match 'elbow'-like words", !new Kits(new Kits.Source() { public List<String> names() { return List.of("X"); } public boolean exists(String n) { return true; } public List<String> items(String n) { return List.of("1 minecraft:rainbow_wool"); } }).classify("X").ranged());
    }
}
