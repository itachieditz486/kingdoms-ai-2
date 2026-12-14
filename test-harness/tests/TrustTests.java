package tests;

import static tests.T.*;

import dev.kingdomsai.bridge.mission.Squads;
import dev.kingdomsai.bridge.social.Personality;
import dev.kingdomsai.bridge.social.Trust;
import dev.kingdomsai.bridge.store.AiStore;
import dev.kingdomsai.bridge.store.Model;
import fakes.World;
import java.nio.file.Path;
import java.util.*;

/** "Everyone trust me" switch and the normal trust progression (this add-on's own trust model; not Unstable Kingdoms' internals). */
final class TrustTests {
    static void willingNpc(Model.Npc n) { n.loyal = n.ambition = n.kindness = 1; n.brave = 0.9f; }

    static void run() throws Exception {
        group("Trust model: baselines, gradual gain, forgiveness");
        Set<Integer> baselines = new HashSet<>(); boolean inRange = true;
        for (int i = 0; i < 60; i++) { int b = Trust.baseline(Personality.generate("npc" + i, "uuid-" + i)); baselines.add(b); inRange &= b >= -18 && b <= 18 && b > Trust.REFUSE_BELOW; }
        check("NPCs do not all start with the same trust (" + baselines.size() + " distinct baselines in 60)", baselines.size() >= 8);
        check("no NPC starts below the refusal line", inRange);

        Model.Npc kind = UnitTests.npc("Kind", "k", 0.5f, 0.5f, 1f, 0.5f, 0.5f); kind.honest = 1f;
        Model.Npc cold = UnitTests.npc("Cold", "c", 0.5f, 0.5f, 0f, 0.5f, 0.5f); cold.honest = 0f;
        long t0 = 10_000_000L;
        int kv = Trust.award(kind, "p", "P", 5, t0), cv = Trust.award(cold, "p", "P", 5, t0);
        check("a kind, honest NPC warms up faster than a cold, dishonest one", kv - Trust.baseline(kind) > cv - Trust.baseline(cold));
        int before = Trust.value(kind, "p");
        check("a second favour inside the cooldown adds nothing (no farming)", Trust.award(kind, "p", "P", 5, t0 + 1000) == before);
        check("after the cooldown trust grows again", Trust.award(kind, "p", "P", 5, t0 + Trust.GAIN_COOLDOWN_MS + 1) > before);
        long t = t0; for (int i = 0; i < 80; i++) { t += Trust.GAIN_COOLDOWN_MS + 1; Trust.award(kind, "p", "P", 5, t); }
        eq("trust is capped at 100", 100, Trust.value(kind, "p"));

        AiStore st = new AiStore(UnitTests.tmp()); st.load();
        Model.Npc hurt = st.profile("Hurt", "u-h"); Model.Rel r = Trust.rel(hurt, "p"); r.trust = -50; r.fear = 3; r.lastSeenMs = 1; 
        long now = 100 * 60_000L;
        check("quiet time heals bad history one step at a time", Trust.forgive(st.data(), now) && r.trust == -49 && r.fear == 2);
        check("...but not faster than every ten minutes", !Trust.forgive(st.data(), now + 60_000L) && r.trust == -49);
        for (int i = 1; i <= 60; i++) Trust.forgive(st.data(), now + i * Trust.FORGIVE_EVERY_MS);
        eq("distrust is never permanent: it heals up to 0 and no further", 0, r.trust); eq("fear fades to 0", 0, r.fear);
        r.trust = -40; r.lastSeenMs = now + 61 * Trust.FORGIVE_EVERY_MS;
        check("recent contact (a fresh incident) pauses healing", !Trust.forgive(st.data(), r.lastSeenMs + 1000) && r.trust == -40);

        group("Persistence of trust values and the everyone-trusts-me list");
        Path dir = UnitTests.tmp(); AiStore a = new AiStore(dir); a.load();
        Model.Npc n = a.profile("Persist", "u-p"); Model.Rel pr = Trust.rel(n, "owner-1"); pr.trust = 37; pr.lastGainMs = 123456789L; pr.lastForgiveMs = 5555L;
        a.data().trustEveryone.add("owner-1"); a.markDirty(); a.save();
        AiStore b = new AiStore(dir); b.load(); Model.Rel back = b.data().npcs.get("u-p").relations.get("owner-1");
        check("trust value, gain and forgive timestamps survive a restart", back.trust == 37 && back.lastGainMs == 123456789L && back.lastForgiveMs == 5555L);
        check("the everyone-trusts-me switch survives a restart", b.data().trustEveryone.contains("owner-1"));

        group("Everyone-trusts-me: ON / OFF with real orders");
        FlowTests.Env e = new FlowTests.Env(); String owner = e.steve.getUuidAsString();
        var y = e.bot("Yassine", 5, 5); Model.Npc ny = e.prof(y); willingNpc(ny); Trust.rel(ny, owner).trust = -50;
        e.say("Yassine, join our group");
        check("OFF: a distrustful NPC refuses, naming the real value", e.heard("-50") && e.heard("trust") && ny.groupId == null);
        String s1 = e.orders.trustEveryoneStatus(owner), s2 = e.orders.trustEveryoneStatus(owner);
        check("status says OFF and asking twice changes nothing", s1.contains("is OFF") && s2.equals(s1) && !e.store.data().trustEveryone.contains(owner));
        check("status names what it does NOT change (Unstable Kingdoms' own rules)", s1.contains("Unstable Kingdoms"));
        check("turning it ON says so", e.orders.setTrustEveryone(owner, true).contains("now ON") && e.store.data().trustEveryone.contains(owner));
        check("turning it ON twice is reported, not silent", e.orders.setTrustEveryone(owner, true).contains("already ON"));
        e.say("Yassine, join our group");
        check("ON: the same NPC now joins", ny.groupId != null && e.store.data().groups.get(owner).members.contains(ny.key));
        World.calls.clear(); e.say("Yassine, follow me");
        check("ON: and obeys a reasonable order", e.called("uk.follow Yassine->Steve"));
        check("ON does not overwrite what the NPC actually feels (trust stays negative)", Trust.value(ny, owner) < 0 && Trust.value(ny, owner) > -50);
        var late = e.bot("Late", 8, 8); Model.Npc nl = e.prof(late); willingNpc(nl); Trust.rel(nl, owner).trust = -80;
        e.say("Late, join our group");
        check("ON also covers an NPC that spawned AFTER it was switched on (even at trust -80)", nl.groupId != null);
        ny.brave = 0.05f; ny.loyal = 0.05f; World.calls.clear(); e.say("Yassine, attack Late");
        check("ON removes trust refusals only: a coward still refuses a suicidal fight", !e.called("uk.attack"));
        ny.brave = 0.9f; ny.loyal = 1f;
        check("turning it OFF says so", e.orders.setTrustEveryone(owner, false).contains("now OFF"));
        World.calls.clear(); e.say("Yassine, follow me");
        check("OFF: normal trust is back: the distrustful NPC refuses again", !e.called("uk.follow Yassine") && e.heard("trust"));
        check("OFF: nothing was altered by the ON period except normal progression", Trust.value(ny, owner) < Trust.REFUSE_BELOW + 1);
        e.cfg.allowGlobalTrust = false;
        check("a server can forbid the switch", e.orders.setTrustEveryone(owner, true).contains("disabled on this server") && !e.store.data().trustEveryone.contains(owner));
        e.cfg.allowGlobalTrust = true;
        FlowTests.Env other = new FlowTests.Env(); other.orders.setTrustEveryone(other.steve.getUuidAsString(), true);
        check("the switch is per player, not global for everyone", !other.store.data().trustEveryone.contains("someone-else"));

        group("Normal progression: orders earn trust, refusals are honest, history differs per NPC");
        FlowTests.Env p = new FlowTests.Env(); String po = p.steve.getUuidAsString();
        var pa = p.bot("Aria", 5, 5); var pb = p.bot("Bram", 9, 3);
        Model.Npc na = p.prof(pa), nb = p.prof(pb); willingNpc(na); willingNpc(nb); nb.kindness = 0.2f; nb.honest = 0.2f; nb.loyal = 1f;
        p.say("Aria, join our group"); p.say("Bram, join our group");
        check("both joined", na.groupId != null && nb.groupId != null);
        int a0 = Trust.value(na, po), b0 = Trust.value(nb, po);
        World.calls.clear(); p.say("Aria, follow me"); p.say("Bram, follow me");
        int a1 = Trust.value(na, po), b1 = Trust.value(nb, po);
        check("an accepted order earns trust", a1 > a0 && b1 > b0);
        check("...but less for a cold NPC than a kind one", (a1 - a0) > (b1 - b0));
        p.say("Aria, go to Sandercrest");
        eq("a second order inside the cooldown earns nothing more", a1, Trust.value(na, po));
        na.relations.get(po).lastGainMs -= Trust.GAIN_COOLDOWN_MS + 1; p.say("Aria, go to Sandercrest");
        check("after the cooldown it grows again", Trust.value(na, po) > a1);
        check("different NPCs hold different relationship values", Trust.value(na, po) != Trust.value(nb, po));

        FlowTests.Env d = new FlowTests.Env(); String dow = d.steve.getUuidAsString();
        var dy = d.bot("Dara", 5, 5); Model.Npc nd = d.prof(dy); willingNpc(nd); d.say("Dara, join our group");
        World.calls.clear(); Trust.rel(nd, dow).trust = Trust.REFUSE_BELOW - 1; Trust.rel(nd, dow).lastGainMs = System.currentTimeMillis();
        d.say("Dara, follow me");
        check("just below the line: refuses and states the value (-31)", !d.called("uk.follow") && d.heard("-31"));
        Model.Rel rel = nd.relations.get(dow); rel.lastSeenMs = 1; rel.lastForgiveMs = 0;
        Trust.forgive(d.store.data(), System.currentTimeMillis());
        World.calls.clear(); d.steve.inbox.clear(); d.say("Dara, follow me");
        check("one healing step later it is sufficient: it obeys and does NOT claim distrust again", d.called("uk.follow Dara->Steve") && !d.heard("don't trust"));
        check("relations changed through play persist in the store", Trust.value(d.store.data().npcs.get(nd.key), dow) == rel.trust);

        group("Finished squad missions earn trust");
        FlowTests.Env m = new FlowTests.Env(); String mo = m.steve.getUuidAsString();
        var ma = m.bot("Ma", 0, 0); var mb = m.bot("Mb", 0, 0); Model.Npc nma = m.recruit(ma), nmb = m.recruit(mb);
        int ma0 = Trust.value(nma, mo), mb0 = Trust.value(nmb, mo);
        Model.Squad sq = m.squads.create(mo, "Alpha", nma.key); sq.members.add(nmb.key);
        World.instantArrival = true; var dest = new Model.Place(); dest.name = "Gate"; dest.x = 30; dest.z = 30;
        m.squads.assign(sq, "GO_TO", dest, false);
        for (int i = 0; i < 6; i++) m.squads.tick(m.server, (x, y2) -> {});
        check("mission COMPLETED: every member trusts the owner a little more", sq.state.equals("COMPLETED") && Trust.value(nma, mo) > ma0 && Trust.value(nmb, mo) > mb0);
        World.instantArrival = false;
    }
}
