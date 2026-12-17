package com.aetherium.characters;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class CharacterRegistry {
    public record Profile(UUID playerId, String raceId, String classId, List<String> equippedSkills,
                          String adventurerRank, long updatedAt) {
        public Profile { equippedSkills = List.copyOf(equippedSkills); }
    }

    private static final int SKILL_SLOTS = 9;
    private final JavaPlugin plugin;
    private final File file;
    private final Map<UUID, Profile> profiles = new HashMap<>();

    public CharacterRegistry(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "characters.yml");
    }

    public synchronized void load() {
        profiles.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("players");
        if (root == null) return;
        for (String raw : root.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(raw);
                ConfigurationSection s = root.getConfigurationSection(raw);
                if (s == null) continue;
                List<String> skills = s.getStringList("skills");
                if (skills.size() > SKILL_SLOTS) skills = skills.subList(0, SKILL_SLOTS);
                profiles.put(uuid, new Profile(uuid, s.getString("race", ""), s.getString("class", ""),
                        skills, s.getString("adventurer-rank", "F"), s.getLong("updated-at")));
            } catch (IllegalArgumentException ex) { plugin.getLogger().warning("Perfil inválido ignorado: " + raw); }
        }
    }

    public synchronized Profile getOrCreate(UUID playerId) {
        return profiles.computeIfAbsent(playerId, id -> new Profile(id, "", "", List.of(), "F", System.currentTimeMillis()));
    }

    public synchronized Profile chooseRace(UUID playerId, String raceId) {
        requireId(raceId);
        Profile old = getOrCreate(playerId);
        Profile next = new Profile(playerId, raceId, old.classId(), old.equippedSkills(), old.adventurerRank(), System.currentTimeMillis());
        profiles.put(playerId, next); save(); return next;
    }

    public synchronized Profile chooseClass(UUID playerId, String classId) {
        requireId(classId);
        Profile old = getOrCreate(playerId);
        Profile next = new Profile(playerId, old.raceId(), classId, old.equippedSkills(), old.adventurerRank(), System.currentTimeMillis());
        profiles.put(playerId, next); save(); return next;
    }

    public synchronized Profile setSkills(UUID playerId, List<String> skillIds) {
        if (skillIds == null || skillIds.size() > SKILL_SLOTS) throw new IllegalArgumentException("El equipamiento admite hasta nueve habilidades.");
        for (String id : skillIds) requireId(id);
        Profile old = getOrCreate(playerId);
        Profile next = new Profile(playerId, old.raceId(), old.classId(), skillIds, old.adventurerRank(), System.currentTimeMillis());
        profiles.put(playerId, next); save(); return next;
    }

    /** El rango de aventurero es independiente de raza y clase. */
    public synchronized Profile setAdventurerRank(UUID playerId, String rank) {
        if (rank == null || !rank.matches("F|E|D|C|B|A|S|SS|SSS|SSS\\+|LEGENDARIO|MITICO"))
            throw new IllegalArgumentException("Rango de aventurero inválido.");
        Profile old = getOrCreate(playerId);
        Profile next = new Profile(playerId, old.raceId(), old.classId(), old.equippedSkills(), rank, System.currentTimeMillis());
        profiles.put(playerId, next); save(); return next;
    }

    public synchronized Optional<Profile> find(UUID playerId) { return Optional.ofNullable(profiles.get(playerId)); }

    public synchronized void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Profile p : profiles.values()) {
            String path = "players." + p.playerId();
            y.set(path + ".race", p.raceId()); y.set(path + ".class", p.classId());
            y.set(path + ".skills", p.equippedSkills()); y.set(path + ".adventurer-rank", p.adventurerRank());
            y.set(path + ".updated-at", p.updatedAt());
        }
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) { plugin.getLogger().severe("No se pudo guardar characters.yml: " + ex.getMessage()); }
    }

    private static void requireId(String id) {
        if (id == null || !id.matches("[a-z0-9_.:-]{2,96}")) throw new IllegalArgumentException("ID namespaced inválido.");
    }
}
