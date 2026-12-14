package dev.kingdomsai.bridge.integration;

import dev.kingdomsai.bridge.Log;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Adapter for VexBot's PUBLIC API (vexbot.api.VexBotApi / VexBotEvents).
 * Signatures VERIFIED from the supplied vexbot-3_1_15mc1_21_11.jar class files:
 *   isBot(MinecraftServer,String):Z  resolveBot(MinecraftServer,String):ServerPlayerEntity
 *   listBots():List  hunt(String,String):Z  lookAt(String,String)  clearLookAt(String)
 *   VexBotEvents.registerDeathListener(PlayerDeathListener{onDeath(victim,killer)})
 * Verified: VexBot has NO public walk-to; movement goes through UkBridge.
 */
public final class VexBridge {
    private static final Class<?> API = Reflect.cls("vexbot.api.VexBotApi");
    private static final Class<?> EVENTS = Reflect.cls("vexbot.api.VexBotEvents");
    private static final Method LIST = Reflect.find(API, "listBots");
    private static final Method RESOLVE = Reflect.find(API, "resolveBot", MinecraftServer.class, String.class);
    private static final Method IS_BOT = Reflect.find(API, "isBot", MinecraftServer.class, String.class);
    private static final Method HUNT = Reflect.find(API, "hunt", String.class, String.class);
    private static final Method LOOK = Reflect.find(API, "lookAt", String.class, String.class);
    private static final Method CLEAR_LOOK = Reflect.find(API, "clearLookAt", String.class);
    private VexBridge() {}

    public static boolean available() { return API != null && LIST != null && RESOLVE != null; }

    public static List<String> listBots() {
        List<String> out = new ArrayList<>();
        Object o = Reflect.invoke(LIST);
        if (o instanceof Iterable<?> it) for (Object e : it) if (e != null) out.add(e.toString());
        return out;
    }

    public static ServerPlayerEntity resolve(MinecraftServer s, String name) {
        Object o = Reflect.invoke(RESOLVE, s, name);
        return o instanceof ServerPlayerEntity p ? p : null;
    }

    public static boolean isBot(MinecraftServer s, String name) { return Reflect.bool(Reflect.invoke(IS_BOT, s, name)); }
    public static boolean hunt(String bot, String target) { return Reflect.bool(Reflect.invoke(HUNT, bot, target)); }
    public static void lookAt(String bot, String target) { Reflect.invoke(LOOK, bot, target); }
    public static void clearLookAt(String bot) { Reflect.invoke(CLEAR_LOOK, bot); }

    /** Registers a death listener through a dynamic proxy (VexBot's interface is not a compile dependency). */
    public static boolean onDeath(BiConsumer<ServerPlayerEntity, ServerPlayerEntity> handler) {
        Class<?> iface = Reflect.cls("vexbot.api.VexBotEvents$PlayerDeathListener");
        if (iface == null) return false;
        Method reg = Reflect.find(EVENTS, "registerDeathListener", iface);
        if (reg == null) return false;
        Object proxy = Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (p, m, a) -> {
            if (m.getName().equals("onDeath") && a != null && a.length == 2) {
                try {
                    handler.accept(a[0] instanceof ServerPlayerEntity v ? v : null,
                                   a[1] instanceof ServerPlayerEntity k ? k : null);
                } catch (Throwable t) { Log.error("death listener failed", t); }
            }
            return null;
        });
        Reflect.invoke(reg, proxy);
        return true;
    }
}
