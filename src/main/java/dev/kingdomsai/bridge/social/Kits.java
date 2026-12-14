package dev.kingdomsai.bridge.social;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Role-based selection among REAL VexBot kits by classifying their actual contents (the shipped kit names
 * are player names, not roles). MC-free: the item list comes from a Source (KitBridge in-game).
 * Classification relies on item text containing the registry id (e.g. "minecraft:diamond_sword"); if a
 * Source returns nothing, the kit is unclassifiable and is skipped, never guessed.
 */
public final class Kits {
    public interface Source {
        List<String> names();
        boolean exists(String name);
        /** Item description strings for the kit's contents; empty if unreadable. */
        List<String> items(String name);
    }

    public record Profile(boolean known, boolean melee, boolean ranged, double armor, int pieces, boolean shield) {}

    private static final int SCAN_LIMIT = 60;
    private final Source src;
    private final Map<String, Profile> cache = new HashMap<>();

    public Kits(Source src) { this.src = src; }

    public static String canonicalRole(String r) {
        String x = r == null ? "" : r.toLowerCase(Locale.ROOT).trim();
        return switch (x) {
            case "archer", "bowman", "ranged", "bow", "crossbow" -> "archer";
            case "knight", "heavy", "tank", "paladin" -> "knight";
            case "scout", "light", "rogue" -> "light";
            case "", "soldier", "guard", "armor", "armour", "armed", "warrior", "fighter" -> "soldier";
            default -> x;
        };
    }

    public Profile classify(String kit) {
        return cache.computeIfAbsent(kit, k -> {
            boolean melee = false, ranged = false, shield = false; double total = 0; int pieces = 0;
            for (String raw : src.items(k)) {
                String s = raw.toLowerCase(Locale.ROOT);
                if (s.contains("sword") || s.contains("_axe") || s.contains("mace") || s.contains("trident") || s.contains("spear")) melee = true;
                if (s.contains("crossbow") || s.matches(".*\\bbow\\b.*") || s.contains("minecraft:bow")) ranged = true;
                if (s.contains("shield")) shield = true;
                if (s.contains("helmet") || s.contains("chestplate") || s.contains("leggings") || s.contains("boots")) {
                    pieces++;
                    total += s.contains("netherite") ? 4 : s.contains("diamond") ? 3 : (s.contains("iron") || s.contains("chainmail")) ? 2 : 1;
                }
            }
            return new Profile(!src.items(k).isEmpty(), melee, ranged, pieces == 0 ? 0 : total / pieces, pieces, shield);
        });
    }

    private static boolean matches(String role, Profile p) {
        if (!p.known()) return false;   // unreadable kit: never guess
        return switch (role) {
            case "archer" -> p.ranged();
            case "knight" -> p.melee() && p.pieces() >= 3 && p.armor() >= 3;
            case "soldier" -> p.melee() && p.pieces() >= 2 && p.armor() >= 2;
            case "light" -> p.pieces() <= 3 && p.armor() < 2;
            default -> false;
        };
    }

    /** Exact kit name (case-insensitive) wins; otherwise deterministic role pick for this NPC. */
    public Optional<String> select(String roleOrName, String npcKey, List<String> pool) {
        if (roleOrName != null) for (String n : src.names()) if (n.equalsIgnoreCase(roleOrName.trim()) && src.exists(n)) return Optional.of(n);
        String role = canonicalRole(roleOrName);
        List<String> names = new ArrayList<>();
        for (String n : src.names()) {
            if (!pool.isEmpty()) {
                boolean ok = false;
                for (String f : pool) if (n.toLowerCase(Locale.ROOT).contains(f.toLowerCase(Locale.ROOT))) ok = true;
                if (!ok) continue;
            }
            names.add(n);
        }
        if (names.isEmpty()) return Optional.empty();
        names.sort(String::compareTo);
        int start = Math.floorMod((npcKey + "|" + role).hashCode(), names.size());
        for (int i = 0; i < Math.min(SCAN_LIMIT, names.size()); i++) {
            String cand = names.get((start + i) % names.size());
            if (matches(role, classify(cand))) return Optional.of(cand);
        }
        return Optional.empty();
    }
}
