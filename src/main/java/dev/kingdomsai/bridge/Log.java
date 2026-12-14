package dev.kingdomsai.bridge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Central logger. Never pass secrets here; callers must redact. */
public final class Log {
    private static final Logger L = LoggerFactory.getLogger("KingdomsAiBridge");
    public static volatile boolean debug = false;
    private Log() {}
    public static void info(String m, Object... a) { L.info(m, a); }
    public static void warn(String m, Object... a) { L.warn(m, a); }
    public static void error(String m, Throwable t) { L.error(m, t); }
    public static void dbg(String m, Object... a) { if (debug) L.info("[debug] " + m, a); }
}
