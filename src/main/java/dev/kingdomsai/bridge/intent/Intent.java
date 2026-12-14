package dev.kingdomsai.bridge.intent;

import java.util.List;

/** Validated, structured order. AI text never executes anything; it can only be mapped onto this closed set. */
public record Intent(Type type, List<String> targets, String place, String squad, String say) {
    public enum Type {
        FOLLOW, STOP, RETURN_BASE, GO_TO, DEFEND, ATTACK, SET_BASE, SET_OUTPOST,
        RECRUIT, DISMISS, CREATE_SQUADS, EQUIP, DIPLOMACY, STATUS, CHAT, UNKNOWN
    }
    public static Intent of(Type t) { return new Intent(t, List.of(), "", "", ""); }
    public Intent withSay(String s) { return new Intent(type, targets, place, squad, s); }
}
