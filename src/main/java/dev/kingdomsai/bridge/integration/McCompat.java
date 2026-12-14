package dev.kingdomsai.bridge.integration;

import java.nio.file.Path;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.Vec3d;

/**
 * ALL direct Minecraft API use that may shift between versions lives here. Compile-time risk is kept low on purpose:
 *  - dimension lookup goes through MinecraftServer#getWorlds (confirmed present in 1.21.11 bytecode: intermediary
 *    method_3738 ()Iterable, used by VexBot) instead of Entity#getWorld/getEntityWorld, whose Yarn name changed around 1.21.9;
 *  - world time is read by runtime lookup (see timeOfDay) because 1.21.11 reworked world time accessors.
 * If the Gradle build reports a mapping error, it will most likely be in this file.
 */
public final class McCompat {
    private McCompat() {}

    private static volatile MinecraftServer SERVER;
    /** Called once at SERVER_STARTED so entity -> dimension lookups can scan the server's worlds. */
    public static void bind(MinecraftServer s) { SERVER = s; }

    public static String dimOf(ServerPlayerEntity e) {
        MinecraftServer s = SERVER;
        if (s != null) for (ServerWorld w : s.getWorlds()) if (w.getPlayers().contains(e)) return w.getRegistryKey().getValue().toString();
        return "unknown";
    }

    public static void tell(ServerPlayerEntity p, String msg) {
        p.sendMessage(Text.literal(msg), false);
    }

    public static void say(ServerPlayerEntity listener, String speaker, String line) {
        listener.sendMessage(Text.literal("<" + speaker + "> " + line), false);
    }

    public static Path worldDir(MinecraftServer s) { return s.getSavePath(WorldSavePath.ROOT); }

    public static int ticks(MinecraftServer s) { return s.getTicks(); }

    public static ServerPlayerEntity player(MinecraftServer s, String name) {
        return s.getPlayerManager().getPlayer(name);
    }

    public static List<ServerPlayerEntity> players(MinecraftServer s) {
        return s.getPlayerManager().getPlayerList();
    }

    public static Vec3d vec(double x, double y, double z) { return new Vec3d(x, y, z); }

    private static volatile java.lang.reflect.Method TIME_M;
    private static volatile boolean timeResolved;
    private static volatile String timeSource = "unresolved";

    /**
     * Time of day (0..23999). UNVERIFIED for 1.21.11: the accessor is looked up at runtime by name
     * (Yarn "getTimeOfDay" in dev, intermediary "method_8532" in production) so a rename can never break the
     * build; if neither resolves, the server tick counter is used so schedules still run (offset from the real
     * clock, e.g. after sleeping). timeSource() says which one is active; /kai uk probe prints it.
     */
    public static long timeOfDay(MinecraftServer s) {
        Object w = s.getOverworld();
        if (!timeResolved) {
            for (String n : new String[]{"getTimeOfDay", "method_8532"}) {
                try {
                    java.lang.reflect.Method m = w.getClass().getMethod(n);
                    if (m.getReturnType() == long.class) { TIME_M = m; timeSource = "world clock via " + n; break; }
                } catch (Throwable ignored) { }
            }
            if (TIME_M == null) timeSource = "server tick counter (world time accessor not found)";
            timeResolved = true;
        }
        if (TIME_M != null) {
            try { return Math.floorMod((Long) TIME_M.invoke(w), 24000L); } catch (Throwable ignored) { TIME_M = null; timeSource = "server tick counter (accessor call failed)"; }
        }
        return Math.floorMod((long) s.getTicks(), 24000L);
    }

    public static String timeSource() { return timeSource; }

    /** Sends "<speaker> line" to every player in the same dimension within radius of (x,z). */
    public static void sayNear(MinecraftServer s, String dim, double x, double z, double radius, String speaker, String line) {
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            if (!dimOf(p).equals(dim)) continue;
            double dx = p.getX() - x, dz = p.getZ() - z;
            if (Math.sqrt(dx * dx + dz * dz) <= radius) say(p, speaker, line);
        }
    }
}
