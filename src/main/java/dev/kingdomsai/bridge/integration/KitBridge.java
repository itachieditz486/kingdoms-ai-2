package dev.kingdomsai.bridge.integration;

import dev.kingdomsai.bridge.social.Kits;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * VexBot kit access through vexbot.kit.KitManager. Signatures VERIFIED from the supplied JAR:
 *   list(MinecraftServer):List   exists(MinecraftServer,String):Z   load(MinecraftServer,String):ItemStack[]
 *   give(MinecraftServer,ServerPlayerEntity,String):Z
 * UNVERIFIED: whether give() replaces or merges inventory, and the text form of ItemStack#toString.
 */
public final class KitBridge implements Kits.Source {
    private static final Class<?> KM = Reflect.cls("vexbot.kit.KitManager");
    private static final Method LIST = Reflect.find(KM, "list", MinecraftServer.class);
    private static final Method EXISTS = Reflect.find(KM, "exists", MinecraftServer.class, String.class);
    private static final Method LOAD = Reflect.find(KM, "load", MinecraftServer.class, String.class);
    private static final Method GIVE = Reflect.find(KM, "give", MinecraftServer.class, ServerPlayerEntity.class, String.class);

    private final MinecraftServer server;
    public KitBridge(MinecraftServer server) { this.server = server; }

    public static boolean available() { return LIST != null && GIVE != null; }

    @Override public List<String> names() {
        List<String> out = new ArrayList<>();
        Object o = Reflect.invoke(LIST, server);
        if (o instanceof Iterable<?> it) for (Object e : it) if (e != null) out.add(e.toString());
        return out;
    }

    @Override public boolean exists(String name) { return Reflect.bool(Reflect.invoke(EXISTS, server, name)); }

    @Override public List<String> items(String name) {
        List<String> out = new ArrayList<>();
        Object o = Reflect.invoke(LOAD, server, name);
        if (o instanceof Object[] arr) for (Object e : arr) if (e != null) out.add(e.toString());
        return out;
    }

    public boolean give(ServerPlayerEntity bot, String kit) { return Reflect.bool(Reflect.invoke(GIVE, server, bot, kit)); }
}
