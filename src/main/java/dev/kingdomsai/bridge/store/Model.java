package dev.kingdomsai.bridge.store;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent schema (add-on owned; never touches Unstable Kingdoms data). Gson serialises public fields. */
public final class Model {
    public static final int SCHEMA = 1;
    private Model() {}

    public static class Store {
        public int schema = SCHEMA;
        public Map<String, Npc> npcs = new LinkedHashMap<>();
        public Map<String, Group> groups = new LinkedHashMap<>();   // key: owner player UUID
        public Map<String, Squad> squads = new LinkedHashMap<>();   // key: squad id
        public List<Agreement> agreements = new ArrayList<>();
        /** Player UUIDs who switched "/kai everyone trust me" ON. Evaluated lazily, so it covers NPCs that spawn later. Stored trust values are never touched. */
        public List<String> trustEveryone = new ArrayList<>();
    }

    public static class Npc {
        public String key;          // entity UUID when known, else "name:<lowercase>"
        public String name;         // current bot name (display / UK lookup key)
        public String uuid;
        public float kindness, greed, brave, honest, loyal, ambition;   // 0..1
        public String temperament = "";
        public List<String> goals = new ArrayList<>();
        public List<String> likes = new ArrayList<>();
        public List<String> dislikes = new ArrayList<>();
        public Map<String, Rel> relations = new LinkedHashMap<>();      // key: player/NPC uuid-or-name
        public List<Mem> memories = new ArrayList<>();
        public String groupId;      // owner UUID of the add-on group, if any
        public String lastTask = "";
        // identity / presence (Roster)
        public boolean online;
        public long lastSeenMs;
        public String lastDim = "";
        public double lastX, lastZ;
        public int reconnects, reconnectsHandled;
        public List<String> previousUuids = new ArrayList<>();
        // autonomy
        public boolean hasHome;
        public double homeX, homeZ;
        public String homeDim = "";
        public long nextWanderMs, lastOrderMs;
        // equipment assigned through this add-on (never overrides Unstable Kingdoms' own kits)
        public String kitName = "", kitRole = "";
    }

    public static class Rel {
        public String label = "";
        public int trust, fear, respect, friendship;   // -100..100
        public long lastSeenMs, lastGainMs, lastForgiveMs;
    }

    public static class Mem {
        public long atMs;
        public String kind;         // CHAT, WITNESSED, HEARD, ORDER
        public String text;
        public String about;
        public int confidence;      // 0..100
        public int hops;            // 0 = saw it myself
    }

    public static class Place {
        public String name, dim;
        public double x, y, z;
    }

    public static class Group {
        public String ownerUuid, ownerName, name;
        public Place base;
        public List<Place> outposts = new ArrayList<>();
        public List<String> members = new ArrayList<>();      // NPC keys
        public List<String> commanders = new ArrayList<>();   // NPC keys
        public List<String> allies = new ArrayList<>(), enemies = new ArrayList<>();
        public String goal = "";
    }

    public static class Squad {
        public String id, name, groupOwner, commander;
        public List<String> members = new ArrayList<>();      // NPC keys
        public String state = "PLANNED";                       // see mission.MissionState
        public String objective = "";                          // GO_TO, DEFEND, RETURN
        public String destName;
        public double destX, destZ, startX, startZ;
        public boolean returnAfter = true;
        public long createdMs, updatedMs, startedMs;
        public String outcome = "";
        public String lastReport = "";
        public long unreachableSinceMs;
    }

    public static class Agreement {
        public String id, kind = "AI_PERSONAL";   // add-on layer only; NOT an original faction alliance
        public List<String> parties = new ArrayList<>();
        public String terms, status = "PROPOSED", reason;
        public long createdMs;
        public List<String> history = new ArrayList<>();
    }
}
