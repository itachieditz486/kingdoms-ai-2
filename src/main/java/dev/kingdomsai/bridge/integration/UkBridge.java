package dev.kingdomsai.bridge.integration;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

/**
 * Adapter for Unstable Kingdoms 1.0.53 built from the signatures in the technical notes
 * (dev.unstablekingdoms.bots.Bots / VexBotBridge, game.Places). Lookups are typed with the
 * documented parameter types. Behaviour is UNVERIFIED until run with the real mod; every call
 * is guarded, returns a boolean/Optional and logs on failure. See REPORT / /kai uk probe.
 */
public final class UkBridge {
    public record Dest(String name, double x, double z) {}

    private static final Class<?> BOTS = Reflect.cls("dev.unstablekingdoms.bots.Bots");
    private static final Class<?> VBB = Reflect.cls("dev.unstablekingdoms.bots.VexBotBridge");
    private static final Class<?> PLACES = Reflect.cls("dev.unstablekingdoms.game.Places");

    private static final Method IS_OURS = Reflect.find(BOTS, "isOurs", String.class);
    private static final Method FOLLOW = Reflect.find(BOTS, "follow", String.class, String.class);
    private static final Method ATTACK = Reflect.find(BOTS, "attack", String.class, String.class);
    private static final Method WALK_TO = Reflect.find(VBB, "walkTo", String.class, Vec3d.class, String.class);
    private static final Method WALKING = Reflect.find(VBB, "walking", String.class);
    private static final Method STOP_WALK = Reflect.find(VBB, "stopWalking", String.class);
    private static final Method VBB_BOT = Reflect.find(VBB, "bot", MinecraftServer.class, String.class);
    private static final Method BY_NAME = Reflect.find(PLACES, "byName", String.class);
    private static final Method NEAREST = Reflect.find(PLACES, "nearestName", double.class, double.class);

    private UkBridge() {}

    public static boolean available() { return BOTS != null && VBB != null; }
    public static boolean hasPlaces() { return BY_NAME != null; }
    public static boolean canWalk() { return WALK_TO != null; }

    /** Present only if UK exposes isOurs; otherwise callers cannot filter and must decide. */
    public static Optional<Boolean> isOurs(String name) {
        if (IS_OURS == null) return Optional.empty();
        return Optional.of(Reflect.bool(Reflect.invoke(IS_OURS, name)));
    }

    public static ServerPlayerEntity bot(MinecraftServer s, String name) {
        Object o = Reflect.invoke(VBB_BOT, s, name);
        return o instanceof ServerPlayerEntity p ? p : VexBridge.resolve(s, name);
    }

    /** Bots.follow(botName, playerName). Semantics unverified. */
    public static boolean follow(String bot, String player) {
        if (FOLLOW == null) return false;
        Object r = Reflect.invoke(FOLLOW, bot, player);
        return !(r instanceof Boolean b) || b;
    }

    /** Bots.attack(botName, targetName); falls back to VexBot's public hunt. */
    public static boolean attack(String bot, String target) {
        if (ATTACK != null) {
            Object r = Reflect.invoke(ATTACK, bot, target);
            if (!(r instanceof Boolean b) || b) return true;
        }
        return VexBridge.hunt(bot, target);
    }

    /** VexBotBridge.walkTo(String, Vec3d, String). Third arg meaning is unverified; a tag is passed. */
    public static boolean walkTo(String bot, double x, double y, double z) {
        if (WALK_TO == null) return false;
        return Reflect.bool(Reflect.invoke(WALK_TO, bot, McCompat.vec(x, y, z), "kingdoms_ai_bridge"));
    }

    public static boolean walking(String bot) { return Reflect.bool(Reflect.invoke(WALKING, bot)); }
    public static void stopWalking(String bot) { Reflect.invoke(STOP_WALK, bot); }

    /**
     * Resolves a real place via Places.byName. The return type is NOT documented, so coordinates are
     * extracted by probing; if nothing works we return empty and log the object's shape instead of
     * inventing coordinates.
     */
    public static Optional<Dest> resolvePlace(String name) {
        if (BY_NAME == null) return Optional.empty();
        Object p = Reflect.invoke(BY_NAME, name);
        if (p == null) return Optional.empty();
        Dest d = extract(p, name, 0);
        if (d == null) dev.kingdomsai.bridge.Log.warn("Places.byName('{}') returned an object whose coordinates could not be read: {}", name, Reflect.describe(p));
        return Optional.ofNullable(d);
    }

    private static Dest extract(Object o, String name, int depth) {
        Double x = Reflect.number(o, "x"), z = Reflect.number(o, "z");
        if (x != null && z != null) return new Dest(name, x, z);
        if (depth >= 2) return null;
        for (String member : new String[]{"pos", "position", "center", "centre", "seat", "site", "origin", "home"}) {
            Object inner = null;
            try { inner = o.getClass().getField(member).get(o); } catch (Throwable ignored) {}
            if (inner == null) try { inner = o.getClass().getMethod(member).invoke(o); } catch (Throwable ignored) {}
            if (inner != null && inner != o) { Dest d = extract(inner, name, depth + 1); if (d != null) return d; }
        }
        return null;
    }

    public static String describePlace(String name) {
        return BY_NAME == null ? "Places.byName not found" : Reflect.describe(Reflect.invoke(BY_NAME, name));
    }

    public static String nearestName(double x, double z) {
        Object o = Reflect.invoke(NEAREST, x, z);
        return o == null ? null : o.toString();
    }

    /** Lines for /kai uk probe: how each original-mod binding resolved on THIS installation. */
    public static List<String> probeReport() { return new ArrayList<>(Reflect.REPORT); }
}
