package dev.kingdomsai.bridge.integration;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read-only contact with Unstable Kingdoms' Wars / RoyalArmy / Hiring. The supplied notes list method
 * NAMES only (no parameter types or semantics), so this layer deliberately does NOT call war, hiring
 * or army actions. It (1) avoids commanding bots that belong to the Royal Army, if UK confirms it via
 * RoyalArmy.ours(String), and (2) lets /kai uk inspect print the real signatures on the user's install
 * so the next iteration can bind calls without guessing.
 */
public final class UkSystems {
    private static final String[] PKGS = {"dev.unstablekingdoms.game", "dev.unstablekingdoms.bots", "dev.unstablekingdoms"};
    private static final Class<?> ROYAL = Reflect.clsAny("RoyalArmy", PKGS);
    private static final Class<?> WARS = Reflect.clsAny("Wars", PKGS);
    private static final Class<?> HIRING = Reflect.clsAny("Hiring", PKGS);
    private static final Method OURS = Reflect.findAny(ROYAL, "ours", 1);

    private UkSystems() {}

    /** Empty when UK doesn't expose a usable RoyalArmy.ours(x) returning boolean. */
    public static Optional<Boolean> royalArmyMember(String botName) {
        if (OURS == null || OURS.getParameterTypes()[0] != String.class || OURS.getReturnType() != boolean.class) return Optional.empty();
        return Optional.of(Reflect.bool(Reflect.invoke(OURS, botName)));
    }

    private static List<String> strings(String field) {
        List<String> out = new ArrayList<>();
        if (Reflect.staticField(ROYAL, field) instanceof Object[] arr) for (Object o : arr) if (o != null) out.add(o.toString());
        return out;
    }

    /** RoyalArmy.ORDERS / CATS: public static String[] constants (field types verified in the real 1.0.53 JAR). Read-only. */
    public static List<String> armyOrders() { return strings("ORDERS"); }
    public static List<String> armyCategories() { return strings("CATS"); }
    public static int armyRecruiters() { return Reflect.staticField(ROYAL, "RECRUITERS") instanceof Object[] a ? a.length : 0; }

    public static boolean present() { return ROYAL != null || WARS != null || HIRING != null; }

    public static List<String> inspect(String simpleName) {
        Class<?> c = Reflect.clsAny(simpleName, PKGS);
        List<String> out = new ArrayList<>();
        if (c == null) { out.add("Class not found: " + simpleName); return out; }
        out.add(c.getName());
        out.addAll(Reflect.inspect(c));
        return out;
    }

    public static String summary() {
        return "RoyalArmy=" + (ROYAL != null) + " Wars=" + (WARS != null) + " Hiring=" + (HIRING != null)
                + " royalArmy.ours=" + (OURS != null ? "bound" : "unbound");
    }
}
