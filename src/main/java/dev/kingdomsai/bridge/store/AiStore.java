package dev.kingdomsai.bridge.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.kingdomsai.bridge.Log;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Versioned JSON store: temp-file + atomic move, rolling .bak, recovery from corruption. */
public final class AiStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final int MAX_MEMORIES = 40;

    private final Path file, bak, tmp;
    private Model.Store data = new Model.Store();
    private boolean dirty;
    private boolean readOnly;   // set when the file was written by a NEWER schema

    public AiStore(Path dir) {
        this.file = dir.resolve("kingdoms_ai_bridge.json");
        this.bak = dir.resolve("kingdoms_ai_bridge.json.bak");
        this.tmp = dir.resolve("kingdoms_ai_bridge.json.tmp");
    }

    public synchronized Model.Store data() { return data; }
    public synchronized void markDirty() { dirty = true; }

    public synchronized void load() {
        Model.Store s = read(file);
        if (s == null && Files.exists(file)) {
            Log.warn("AI store unreadable; trying backup.");
            s = read(bak);
            if (s != null) Log.warn("Recovered AI store from backup.");
        }
        if (s == null) { s = new Model.Store(); Log.info("Starting with a fresh AI store."); }
        if (s.schema > Model.SCHEMA) {
            readOnly = true;
            Log.error("AI store schema " + s.schema + " is newer than supported " + Model.SCHEMA + "; running read-only to avoid data loss.", new IllegalStateException());
        }
        if (s.npcs == null) s.npcs = new java.util.LinkedHashMap<>();
        if (s.groups == null) s.groups = new java.util.LinkedHashMap<>();
        if (s.squads == null) s.squads = new java.util.LinkedHashMap<>();
        if (s.agreements == null) s.agreements = new java.util.ArrayList<>();
        if (s.trustEveryone == null) s.trustEveryone = new java.util.ArrayList<>();
        if (s.schema < Model.SCHEMA) s.schema = Model.SCHEMA;   // forward migration point (only schema 1 exists)
        data = s;
    }

    private Model.Store read(Path p) {
        try {
            if (!Files.exists(p)) return null;
            return GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), Model.Store.class);
        } catch (Exception e) { Log.warn("Could not parse {}: {}", p.getFileName(), e.getClass().getSimpleName()); return null; }
    }

    public synchronized void save() {
        if (!dirty || readOnly) return;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
            if (Files.exists(file)) Files.copy(file, bak, StandardCopyOption.REPLACE_EXISTING);
            try { Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
            dirty = false;
        } catch (IOException e) { Log.warn("Saving AI store failed: {}", e.toString()); }
    }

    // ---- NPC identity -------------------------------------------------------

    /**
     * Stable profile lookup with reconnection. Order: exact UUID; else the same bot NAME under an older
     * UUID (the bot was despawned and respawned: two live players cannot share a name, so the old entity
     * is necessarily gone) -> the profile is re-keyed to the new UUID and keeps its memories, group and
     * squad membership; else a name-keyed placeholder is upgraded; else a new profile is created.
     * Known limit: if Unstable Kingdoms reuses a name for a DIFFERENT generated NPC, it inherits the profile.
     */
    public synchronized Model.Npc profile(String botName, String uuidOrNull) {
        String nameKey = "name:" + botName.toLowerCase();
        Model.Npc n = uuidOrNull != null ? data.npcs.get(uuidOrNull) : null;
        if (n == null && uuidOrNull != null) {
            Model.Npc old = findByName(botName);
            if (old != null && !uuidOrNull.equals(old.key)) {
                String oldKey = old.key;
                data.npcs.remove(oldKey);
                if (old.uuid != null && !old.uuid.equals(oldKey) ) old.previousUuids.add(old.uuid);
                if (!oldKey.startsWith("name:")) { old.previousUuids.add(oldKey); old.reconnects++; }
                old.key = uuidOrNull; old.uuid = uuidOrNull;
                rekey(oldKey, uuidOrNull);
                data.npcs.put(uuidOrNull, old);
                dirty = true;
                n = old;
            }
        } else if (n == null) { n = findByName(botName); }   // no UUID at hand: resolve by name, never fork a duplicate identity
        if (n == null) {
            n = dev.kingdomsai.bridge.social.Personality.generate(botName, uuidOrNull);
            data.npcs.put(n.key, n);
            dirty = true;
        }
        if (!botName.equals(n.name)) { n.name = botName; dirty = true; }
        return n;
    }

    private Model.Npc findByName(String name) {
        for (Model.Npc x : data.npcs.values()) if (x.name != null && x.name.equalsIgnoreCase(name)) return x;
        return data.npcs.get("name:" + name.toLowerCase());
    }

    private void rekey(String oldKey, String newKey) {
        for (Model.Group g : data.groups.values()) { swap(g.members, oldKey, newKey); swap(g.commanders, oldKey, newKey); }
        for (Model.Squad s : data.squads.values()) {
            swap(s.members, oldKey, newKey);
            if (oldKey.equals(s.commander)) s.commander = newKey;
        }
        for (Model.Agreement a : data.agreements) swap(a.parties, oldKey, newKey);
        for (Model.Npc other : data.npcs.values()) {
            Model.Rel r = other.relations.remove(oldKey);
            if (r != null) other.relations.put(newKey, r);
        }
    }
    private static void swap(List<String> l, String a, String b) { int i = l.indexOf(a); if (i >= 0) l.set(i, b); }

    public synchronized Model.Npc byName(String name) {
        for (Model.Npc n : data.npcs.values()) if (n.name != null && n.name.equalsIgnoreCase(name)) return n;
        return null;
    }

    public synchronized void remember(Model.Npc n, String kind, String text, String about, int confidence, int hops) {
        Model.Mem m = new Model.Mem();
        m.atMs = System.currentTimeMillis(); m.kind = kind; m.about = about; m.confidence = confidence; m.hops = hops;
        m.text = text.length() > 160 ? text.substring(0, 160) : text;
        n.memories.add(m);
        while (n.memories.size() > MAX_MEMORIES) n.memories.remove(0);
        dirty = true;
    }
}
