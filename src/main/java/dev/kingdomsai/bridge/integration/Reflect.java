package dev.kingdomsai.bridge.integration;

import dev.kingdomsai.bridge.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Guarded reflection. Used instead of compile-time links because the original mods' JARs are not
 * build inputs. Lookups are TYPED (exact parameter types from the verified signatures); a lenient
 * name+arity fallback is used only if the exact one is missing, and is reported in REPORT.
 */
public final class Reflect {
    private Reflect() {}

    /** Human-readable binding report (startup log and /kai uk probe). */
    public static final List<String> REPORT = Collections.synchronizedList(new ArrayList<>());

    public static Class<?> cls(String name) {
        try { return Class.forName(name); } catch (Throwable t) { return null; }
    }

    /** First class found among candidate packages, e.g. clsAny("Wars", "dev.unstablekingdoms.game", ...). */
    public static Class<?> clsAny(String simple, String... pkgs) {
        for (String p : pkgs) { Class<?> c = cls(p + "." + simple); if (c != null) return c; }
        return null;
    }

    /** Exact typed lookup; falls back to name+arity (logged as LENIENT); null if neither exists. */
    public static Method find(Class<?> c, String name, Class<?>... types) {
        String label = (c == null ? "?" : c.getSimpleName()) + "." + name + sig(types);
        if (c == null) { REPORT.add("MISSING  " + label + "  (class not found)"); return null; }
        try {
            Method m = c.getMethod(name, types);
            if (!Modifier.isStatic(m.getModifiers())) { REPORT.add("MISSING  " + label + "  (not static)"); return null; }
            REPORT.add("EXACT    " + label + " -> " + m.getReturnType().getSimpleName());
            return m;
        } catch (NoSuchMethodException e) {
            for (Method m : c.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == types.length && Modifier.isStatic(m.getModifiers())) {
                    REPORT.add("LENIENT  " + label + " matched " + m.getName() + sig(m.getParameterTypes()) + " -> " + m.getReturnType().getSimpleName());
                    return m;
                }
            }
            REPORT.add("MISSING  " + label + "  (candidates: " + overloads(c, name) + ")");
            return null;
        }
    }

    /** Name + arity only (for original-mod methods whose parameter types are not documented). */
    public static Method findAny(Class<?> c, String name, int argc) {
        if (c == null) return null;
        for (Method m : c.getMethods())
            if (m.getName().equals(name) && m.getParameterCount() == argc && Modifier.isStatic(m.getModifiers())) {
                REPORT.add("ARITY    " + c.getSimpleName() + "." + name + sig(m.getParameterTypes()) + " -> " + m.getReturnType().getSimpleName());
                return m;
            }
        REPORT.add("MISSING  " + c.getSimpleName() + "." + name + "/" + argc);
        return null;
    }

    private static String sig(Class<?>[] t) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < t.length; i++) sb.append(i > 0 ? "," : "").append(t[i].getSimpleName());
        return sb.append(')').toString();
    }

    private static String overloads(Class<?> c, String name) {
        List<String> l = new ArrayList<>();
        for (Method m : c.getMethods()) if (m.getName().equals(name)) l.add(sig(m.getParameterTypes()));
        return l.isEmpty() ? "none" : String.join(" ", l);
    }

    public static Object invoke(Method m, Object... args) {
        if (m == null) return null;
        try { return m.invoke(null, args); }
        catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            Log.warn("Reflective call {}.{} failed: {}", m.getDeclaringClass().getSimpleName(), m.getName(), c.toString());
            return null;
        }
    }

    /** Public static field value, or null. Reading constants only; never invokes mod code. */
    public static Object staticField(Class<?> c, String name) {
        if (c == null) return null;
        try { return c.getField(name).get(null); } catch (Throwable t) { return null; }
    }

    public static boolean bool(Object o) { return o instanceof Boolean b && b; }

    /** Best-effort numeric read: field `n`, method `n()`, or `getN()`. */
    public static Double number(Object o, String n) {
        if (o == null) return null;
        try {
            Field f = o.getClass().getField(n);
            Object v = f.get(o);
            if (v instanceof Number num) return num.doubleValue();
        } catch (Throwable ignored) {}
        for (String mn : new String[]{n, "get" + Character.toUpperCase(n.charAt(0)) + n.substring(1)}) {
            try {
                Method m = o.getClass().getMethod(mn);
                Object v = m.invoke(o);
                if (v instanceof Number num) return num.doubleValue();
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** Debug aid: public fields and zero-arg methods of an object. */
    public static String describe(Object o) {
        if (o == null) return "null";
        StringBuilder sb = new StringBuilder(o.getClass().getName()).append(" { ");
        for (Field f : o.getClass().getFields()) sb.append("field ").append(f.getName()).append(':').append(f.getType().getSimpleName()).append("; ");
        for (Method m : o.getClass().getMethods())
            if (m.getParameterCount() == 0 && m.getDeclaringClass() != Object.class) sb.append(m.getName()).append("(); ");
        return sb.append('}').toString();
    }

    /** Public static method signatures of a class (sorted); used by /kai uk inspect to read the REAL original API. */
    public static List<String> inspect(Class<?> c) {
        TreeSet<String> out = new TreeSet<>();
        if (c == null) return new ArrayList<>();
        for (Method m : c.getMethods())
            if (Modifier.isStatic(m.getModifiers()) && m.getDeclaringClass() == c)
                out.add(m.getReturnType().getSimpleName() + " " + m.getName() + sig(m.getParameterTypes()));
        return new ArrayList<>(out);
    }
}
