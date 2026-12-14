package dev.kingdomsai.bridge.intent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Offline rule parser (English + Arabic) and strict JSON validator for model output. */
public final class IntentParser {
    private IntentParser() {}

    /** scope is only used for Kind.ALL: GROUP (my army / my team), HERE (all of you here), NEARBY (everyone / all). */
    public record Addressed(Kind kind, List<String> names, String rest, String scope) {
        public enum Kind { NPC, SQUAD, ALL, NONE }
        public Addressed(Kind kind, List<String> names, String rest) { this(kind, names, rest, ""); }
    }

    private record Cand(String text, int rank, Addressed.Kind kind, String canonical, String scope) {}
    private static final java.util.regex.Pattern LEAD = java.util.regex.Pattern.compile(
            "^(?:@|(?:hey|hi|hello|oh|yo|ok|okay|please|\u064A\u0627)(?=[\\s,!])[\\s,!]*)", java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
    /** First words that make a space-only "Name word..." line read as speech to the NPC rather than about them. */
    private static final java.util.Set<String> SPOKEN = java.util.Set.of("hello", "hi", "hey", "how", "what", "where", "who", "why", "when",
            "can", "could", "will", "would", "please", "thanks", "thank", "good", "come", "are", "do", "did", "tell", "show", "give", "wait",
            "help", "listen", "look", "stay", "run", "bring", "take", "get", "fetch", "hold", "move", "welcome", "greetings");

    /** Verbs an order can start with; a plain-space "Name <words>" line must begin like this (or like speech) to count. */
    private static final java.util.Set<String> ORDER_START = java.util.Set.of("follow", "stop", "halt", "stand", "hold", "return", "go", "back", "this",
            "set", "status", "report", "sitrep", "join", "dismiss", "ally", "make", "declare", "be", "become", "arm", "equip", "defend", "protect",
            "attack", "kill", "come", "please", "kindly", "form", "sign", "remember");
    private static boolean startsLikeOrder(String rest) {
        String first = rest.split("[\\s,!.?]+", 2)[0].toLowerCase(Locale.ROOT);
        return !first.isEmpty() && (first.charAt(0) > 0x7f || ORDER_START.contains(first));   // non-Latin (e.g. Arabic) rules are checked by local()
    }

    private static String norm(String s) { return s.trim().replaceAll("\\s+", " "); }

    /**
     * Who is being spoken to? Matches the LONGEST exact live NPC/squad name (multi-word names supported), or a group
     * phrase, at the START of the line (after an optional greeting such as "Hey"). Separators: comma / colon / semicolon
     * (explicit) or a plain space (accepted only when the rest reads as speech or a known order, so "Ann is nice" is not
     * intercepted). Weak group words (everyone / all) additionally require a recognisable order, so "all right, then" is not.
     */
    public static Addressed address(String msg, java.util.Collection<String> npcNames, java.util.Collection<String> squadNames) {
        String m = norm(msg);
        for (int i = 0; i < 2; i++) { var mt = LEAD.matcher(m); if (mt.find() && mt.end() > 0) m = m.substring(mt.end()).trim(); }
        if (m.isEmpty()) return new Addressed(Addressed.Kind.NONE, List.of(), norm(msg));
        List<Cand> cands = new java.util.ArrayList<>();
        for (String n : npcNames) cands.add(new Cand(norm(n), 0, Addressed.Kind.NPC, n, ""));
        for (String n : squadNames) cands.add(new Cand(norm(n), 1, Addressed.Kind.SQUAD, n, ""));
        for (String p : new String[]{"my army", "my team", "\u062C\u064A\u0634\u064A", "\u0641\u0631\u064A\u0642\u064A"}) cands.add(new Cand(p, 2, Addressed.Kind.ALL, "", "GROUP"));
        cands.add(new Cand("all of you here", 2, Addressed.Kind.ALL, "", "HERE"));
        for (String p : new String[]{"everyone", "all of you", "all", "\u0627\u0644\u062C\u0645\u064A\u0639", "\u0643\u0644\u0643\u0645"}) cands.add(new Cand(p, 3, Addressed.Kind.ALL, "", "NEARBY"));
        cands.removeIf(c -> c.text().isEmpty());
        cands.sort(java.util.Comparator.comparingInt((Cand c) -> -c.text().length()).thenComparingInt(Cand::rank));
        for (Cand c : cands) {
            int len = c.text().length();
            if (m.length() <= len || !m.regionMatches(true, 0, c.text(), 0, len)) continue;
            char next = m.charAt(len);
            int j = len; while (j < m.length() && m.charAt(j) == ' ') j++;
            boolean explicit = ",:;\u060C".indexOf(next) >= 0 || (j < m.length() && ",:;\u060C".indexOf(m.charAt(j)) >= 0);
            if (!explicit && next != ' ') continue;                      // "Annabel" must not match the name "Ann"
            String rest = m.substring(j).replaceFirst("^[,:;\u060C]+\\s*", "").trim();
            if (rest.isEmpty()) continue;
            boolean order = local(rest).type() != Intent.Type.UNKNOWN;
            boolean ok = switch (c.rank()) {
                case 0, 1, 2 -> explicit || (order && startsLikeOrder(rest)) || speech(rest);   // NPC / squad / "my army"
                default -> explicit ? order : (order && startsLikeOrder(rest));                  // "everyone"/"all": only with a real order
            };
            if (!ok) continue;
            return new Addressed(c.kind(), c.kind() == Addressed.Kind.ALL ? List.of() : List.of(c.canonical()), rest, c.scope());
        }
        return new Addressed(Addressed.Kind.NONE, List.of(), norm(msg));
    }

    private static boolean speech(String rest) {
        if (rest.endsWith("?")) return true;
        String first = rest.split("[\\s,!.?]+", 2)[0].toLowerCase(Locale.ROOT);
        return SPOKEN.contains(first);
    }

    /** Local rules; returns UNKNOWN if nothing matches (then the AI, if configured, gets a try). */
    public static Intent local(String text) {
        String t = text.toLowerCase(Locale.ROOT).trim();
        if (has(t, "follow me", "\u0627\u062A\u0628\u0639\u0646\u064A", "\u062A\u0639\u0627\u0644 \u0645\u0639\u064A")) return Intent.of(Intent.Type.FOLLOW);
        if (t.matches("^(stop|halt|stand down|hold up)\\b.*") || t.startsWith("\u0642\u0641") || t.startsWith("\u062A\u0648\u0642\u0641")) return Intent.of(Intent.Type.STOP);
        if (has(t, "return to base", "return home", "go home", "back to base", "\u0627\u0631\u062C\u0639", "\u0639\u062F \u0625\u0644\u0649 \u0627\u0644\u0642\u0627\u0639\u062F\u0629")) return Intent.of(Intent.Type.RETURN_BASE);
        if (has(t, "this is our base", "our headquarters", "remember this location as our base", "\u0647\u0630\u0647 \u0642\u0627\u0639\u062F\u062A\u0646\u0627")) return Intent.of(Intent.Type.SET_BASE);
        if (has(t, "set up an outpost", "outpost here")) return Intent.of(Intent.Type.SET_OUTPOST);
        if (t.matches("^(status|report|sitrep)\\b.*") || t.startsWith("\u062A\u0642\u0631\u064A\u0631")) return Intent.of(Intent.Type.STATUS);
        if (has(t, "join our group", "join my group", "join us")) return Intent.of(Intent.Type.RECRUIT);
        if (has(t, "dismiss", "leave the group")) return Intent.of(Intent.Type.DISMISS);
        String ally = after(t, text, "ally with ", "form an alliance with ", "make an alliance with ");
        if (ally != null) return new Intent(Intent.Type.DIPLOMACY, List.of(ally), "", "ALLIANCE", "");
        String peace = after(t, text, "make peace with ", "sign a truce with ", "make a truce with ");
        if (peace != null) return new Intent(Intent.Type.DIPLOMACY, List.of(peace), "", "NON_AGGRESSION", "");
        String rival = after(t, text, "declare rivalry on ", "declare rivalry against ", "be rivals with ", "become rivals with ");
        if (rival != null) return new Intent(Intent.Type.DIPLOMACY, List.of(rival), "", "RIVALRY", "");
        if (has(t, "arm yourself", "arm yourselves", "get armed", "get equipped", "\u062C\u0647\u0632 \u0646\u0641\u0633\u0643")) return new Intent(Intent.Type.EQUIP, List.of(), "soldier", "", "");
        String eq = after(t, text, "equip as ", "equip yourself as ", "equip yourselves as ", "equip ", "\u062C\u0647\u0632 ");
        if (eq != null) return new Intent(Intent.Type.EQUIP, List.of(), eq, "", "");
        String place = after(t, text, "go to ", "head to ", "travel to ", "send to ", "\u0627\u0630\u0647\u0628 \u0625\u0644\u0649 ", "\u0627\u0630\u0647\u0628 \u0627\u0644\u0649 ");
        if (place != null) return new Intent(Intent.Type.GO_TO, List.of(), place, "", "");
        String def = after(t, text, "defend ", "protect ");
        if (def != null) return new Intent(Intent.Type.DEFEND, List.of(), def, "", "");
        String atk = after(t, text, "attack ", "kill ", "\u0627\u0647\u062C\u0645 ");
        if (atk != null) return new Intent(Intent.Type.ATTACK, List.of(atk), "", "", "");
        return Intent.of(Intent.Type.UNKNOWN);
    }

    private static boolean has(String t, String... keys) { for (String k : keys) if (t.contains(k)) return true; return false; }

    private static String after(String lower, String orig, String... keys) {
        for (String k : keys) {
            int i = lower.indexOf(k);
            if (i >= 0) {
                String r = orig.substring(i + k.length()).trim();
                r = r.replaceAll("[.!?]+$", "").trim();
                if (!r.isEmpty()) return r;
            }
        }
        return null;
    }

    /**
     * Strict validation of model output. Accepts only {"intent":ENUM,"targets":[..],"place":"..","say":".."}.
     * Unknown/missing intent -> CHAT (say only) or UNKNOWN. Lengths are bounded. Nothing is executed here.
     */
    public static Intent fromModel(String raw) {
        try {
            String s = raw.trim();
            if (s.startsWith("```")) { s = s.replaceAll("^```[a-zA-Z]*", "").replaceAll("```\\s*$", "").trim(); }
            int a = s.indexOf('{'), b = s.lastIndexOf('}');
            if (a < 0 || b <= a) return Intent.of(Intent.Type.UNKNOWN);
            JsonObject o = JsonParser.parseString(s.substring(a, b + 1)).getAsJsonObject();
            String say = clip(str(o, "say"), 200);
            String name = str(o, "intent").toUpperCase(Locale.ROOT);
            Intent.Type type;
            try { type = Intent.Type.valueOf(name); } catch (IllegalArgumentException e) { type = say.isEmpty() ? Intent.Type.UNKNOWN : Intent.Type.CHAT; }
            if (type == Intent.Type.UNKNOWN && !say.isEmpty()) type = Intent.Type.CHAT;
            List<String> targets = new ArrayList<>();
            JsonElement te = o.get("targets");
            if (te != null && te.isJsonArray()) {
                JsonArray arr = te.getAsJsonArray();
                for (int i = 0; i < Math.min(arr.size(), 12); i++) if (arr.get(i).isJsonPrimitive()) targets.add(clip(arr.get(i).getAsString(), 40));
            }
            return new Intent(type, targets, clip(str(o, "place"), 60), clip(str(o, "squad"), 40), say);
        } catch (Exception e) {
            return Intent.of(Intent.Type.UNKNOWN);
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
    private static String clip(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }
}
