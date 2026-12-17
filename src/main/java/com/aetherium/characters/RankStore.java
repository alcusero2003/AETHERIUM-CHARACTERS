package com.aetherium.characters;

import com.aetherium.characters.api.AdventurerRank;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class RankStore {
    private final JavaPlugin plugin;
    private final File file;
    private final Map<UUID, AdventurerRank> ranks = new HashMap<>();
    RankStore(JavaPlugin plugin) { this.plugin = plugin; this.file = new File(plugin.getDataFolder(), "adventurer-ranks.yml"); }
    synchronized void load() {
        ranks.clear();
        if (!file.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String id : yaml.getKeys(false)) try {
            ranks.put(UUID.fromString(id), AdventurerRank.parse(yaml.getString(id, "F")));
        } catch (RuntimeException ex) { plugin.getLogger().warning("Rango ignorado por datos inválidos: " + id); }
    }
    synchronized String rankOf(UUID id) { return ranks.getOrDefault(id, AdventurerRank.F).name(); }
    synchronized void set(UUID id, AdventurerRank rank) { ranks.put(id, rank); save(); }
    synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        ranks.forEach((id, rank) -> yaml.set(id.toString(), rank.name()));
        try {
            if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) throw new IOException("No se pudo crear la carpeta del plugin.");
            yaml.save(file);
        } catch (IOException ex) { plugin.getLogger().severe("No se pudieron guardar rangos: " + ex.getMessage()); }
    }
}
