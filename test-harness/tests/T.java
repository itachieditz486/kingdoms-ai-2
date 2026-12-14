package tests;

import java.util.function.BooleanSupplier;

/** Tiny assertion runner (no external test library is available offline). */
public final class T {
    public static int pass, fail;
    public static String group = "";
    public static void group(String g) { group = g; System.out.println("\n[" + g + "]"); }
    public static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("  PASS  " + name); }
        else { fail++; System.out.println("  FAIL  " + name + "   <-- " + group); }
    }
    public static void eq(String name, Object want, Object got) {
        boolean ok = java.util.Objects.equals(want, got);
        check(name + (ok ? "" : "  (want=" + want + " got=" + got + ")"), ok);
    }
    public static boolean waitFor(BooleanSupplier c, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { if (c.getAsBoolean()) return true; try { Thread.sleep(25); } catch (InterruptedException e) { return false; } }
        return c.getAsBoolean();
    }
}
