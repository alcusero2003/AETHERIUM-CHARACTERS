package com.aetherium.skills;

import com.aetherium.skills.api.AetheriumSkillLoadoutApi;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Persistent eight-slot skill bar. Every assignment is revalidated on the server. */
public final class SkillLoadoutManager implements AetheriumSkillLoadoutApi, CommandExecutor, TabCompleter {
    public static final int SLOT_COUNT = 8;
    private final JavaPlugin plugin;
    private final File file;
    private YamlConfiguration data;

    public SkillLoadoutManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "loadouts.yml");
        reload();
    }

    public void reload() {
        if (!file.exists()) {
            try {
                Files.createDirectories(file.toPath().getParent());
                Files.writeString(file.toPath(), "players: {}\n");
            } catch (IOException exception) {
                plugin.getLogger().severe("Could not create loadouts.yml: " + exception.getMessage());
            }
        }
        data = YamlConfiguration.loadConfiguration(file);
    }

    private String path(Player player, int slot) {
        return "players." + player.getUniqueId() + ".slots." + slot;
    }

    @Override
    public String[] getSlots(Player player) {
        String[] slots = new String[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) slots[i] = data.getString(path(player, i + 1), "");
        return slots;
    }

    private String normalizeAndValidate(Player player, String requested) {
        if (requested == null || !requested.matches("[a-zA-Z0-9_.:-]{1,80}")) return null;
        String type;
        String id;
        int colon = requested.indexOf(':');
        if (colon > 0) {
            type = requested.substring(0, colon).toLowerCase(Locale.ROOT);
            id = requested.substring(colon + 1).toLowerCase(Locale.ROOT);
        } else {
            id = requested.toLowerCase(Locale.ROOT);
            List<String> matches = new ArrayList<>();
            for (String candidate : List.of("ability", "spell", "evolution")) {
                if (exists(candidate, id)) matches.add(candidate);
            }
            if (matches.size() != 1) return null;
            type = matches.get(0);
        }
        if (!id.matches("[a-z0-9_.-]{1,64}") || !exists(type, id)) return null;

        return switch (type) {
            case "ability" -> {
                // The abilities registry is authoritative for enabled state and class access.
                if (!martialEntryEnabled(id)) yield null;
                if (!CharacterBridge.martialAllowed(player, martialRole(id))) yield null;
                yield "ability:" + id;
            }
            case "spell" -> {
                if (!spellEntryEnabled(id)) yield null;
                if (!CharacterBridge.spellAllowed(player, spellSchool(id))) yield null;
                yield "spell:" + id;
            }
            case "evolution" -> {
                String current = CharacterBridge.field(player, "evolution").trim().toLowerCase(Locale.ROOT);
                if (!current.equals(id)) yield null;
                yield "evolution:" + id;
            }
            default -> null;
        };
    }

    private boolean exists(String type, String id) {
        return switch (type) {
            case "ability" -> martialEntryEnabled(id);
            case "spell" -> spellEntryEnabled(id);
            case "evolution" -> evolutionEntryExists(id);
            default -> false;
        };
    }

    private ConfigurationSection section(String resource, String root) {
        File source = new File(plugin.getDataFolder(), resource);
        if (!source.exists()) return null;
        return YamlConfiguration.loadConfiguration(source).getConfigurationSection(root);
    }

    private boolean martialEntryEnabled(String id) {
        ConfigurationSection s = section("abilities.yml", "abilities." + id);
        return s != null && s.getBoolean("enabled", false);
    }
    private String martialRole(String id) {
        ConfigurationSection s = section("abilities.yml", "abilities." + id);
        return s == null ? "" : s.getString("role", "");
    }
    private boolean spellEntryEnabled(String id) {
        ConfigurationSection s = section("spells.yml", "spells." + id);
        return s != null && s.getBoolean("enabled", false);
    }
    private String spellSchool(String id) {
        ConfigurationSection s = section("spells.yml", "spells." + id);
        return s == null ? "" : s.getString("school", "");
    }
    private boolean evolutionEntryExists(String id) {
        return section("evolutions.yml", "skills." + id) != null;
    }

    @Override
    public AetheriumSkillLoadoutApi.Result equipFirstAvailable(Player player, String skillId) {
        if (!Bukkit.isPrimaryThread()) return new AetheriumSkillLoadoutApi.Result(false, "La barra solo puede modificarse en el hilo principal del servidor.");
        String normalized = normalizeAndValidate(player, skillId);
        if (normalized == null) return new AetheriumSkillLoadoutApi.Result(false, "Habilidad inexistente, desactivada o no compatible con tu clase/evolución.");
        String[] slots = getSlots(player);
        for (String equipped : slots) {
            if (normalized.equals(equipped)) return new AetheriumSkillLoadoutApi.Result(false, "Esa habilidad ya está equipada.");
        }
        for (int i = 1; i <= SLOT_COUNT; i++) {
            if (slots[i - 1].isBlank()) {
                if (write(player, i, normalized)) return new AetheriumSkillLoadoutApi.Result(true, "Habilidad equipada en el espacio " + i + ".");
                return new AetheriumSkillLoadoutApi.Result(false, "No se pudo guardar tu barra de habilidades. No se confirmó ningún cambio.");
            }
        }
        return new AetheriumSkillLoadoutApi.Result(false, "Tus ocho espacios están ocupados. Usa /skillbar set <1-8> <tipo:id> para reemplazar uno.");
    }

    public String assign(Player player, int slot, String skillId) {
        if (slot < 1 || slot > SLOT_COUNT) return "El espacio debe estar entre 1 y 8.";
        String normalized = normalizeAndValidate(player, skillId);
        if (normalized == null) return "Habilidad inexistente, desactivada o no compatible con tu clase/evolución.";
        String[] slots = getSlots(player);
        for (int i = 0; i < slots.length; i++) {
            if (i != slot - 1 && normalized.equals(slots[i])) return "Esa habilidad ya ocupa el espacio " + (i + 1) + ".";
        }
        if (normalized.equals(slots[slot - 1])) return "Esa habilidad ya está en ese espacio.";
        return write(player, slot, normalized)
                ? "Espacio " + slot + " actualizado: " + normalized + "."
                : "No se pudo guardar la barra. Se conservó la configuración anterior.";
    }

    public String clear(Player player, int slot) {
        if (slot < 1 || slot > SLOT_COUNT) return "El espacio debe estar entre 1 y 8.";
        if (getSlots(player)[slot - 1].isBlank()) return "Ese espacio ya está vacío.";
        return write(player, slot, "") ? "Espacio " + slot + " liberado." : "No se pudo guardar el cambio.";
    }

    private boolean write(Player player, int slot, String value) {
        String key = path(player, slot);
        String previous = data.getString(key);
        data.set(key, value == null || value.isBlank() ? null : value);
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try {
            data.save(temporary);
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            data.set(key, previous == null || previous.isBlank() ? null : previous);
            try { Files.deleteIfExists(temporary.toPath()); } catch (IOException ignored) {}
            plugin.getLogger().severe("Could not persist skill loadout for " + player.getUniqueId() + ": " + exception.getMessage());
            return false;
        }
    }

    @Override
    public void castSlot(Player player, int slot) {
        if (!Bukkit.isPrimaryThread()) return;
        cast(player, slot);
    }

    private boolean cast(Player player, int slot) {
        if (slot < 1 || slot > SLOT_COUNT) {
            player.sendMessage("§cEl espacio debe estar entre 1 y 8.");
            return true;
        }
        String value = data.getString(path(player, slot), "");
        if (value.isBlank()) {
            player.sendMessage("§7El espacio " + slot + " está vacío.");
            return true;
        }
        String[] parts = value.split(":", 2);
        if (parts.length != 2) {
            player.sendMessage("§cEl espacio contiene un dato inválido.");
            return true;
        }
        String command = switch (parts[0]) {
            case "ability" -> "ability " + parts[1];
            case "spell" -> "spell " + parts[1];
            case "evolution" -> {
                String current = CharacterBridge.field(player, "evolution").trim().toLowerCase(Locale.ROOT);
                if (!current.equals(parts[1])) {
                    player.sendMessage("§cTu evolución cambió. Configura de nuevo este espacio.");
                    yield null;
                }
                yield "evolution skill";
            }
            default -> null;
        };
        if (command == null) {
            if (!player.isOnline()) return true;
            player.sendMessage("§cLa habilidad equipada ya no es válida.");
            return true;
        }
        Bukkit.dispatchCommand(player, command);
        return true;
    }

    private void show(Player player) {
        String[] slots = getSlots(player);
        player.sendMessage("§6§lAETHERIUM §8| §eBarra de habilidades");
        for (int i = 0; i < SLOT_COUNT; i++) {
            player.sendMessage("§e" + (i + 1) + ". §f" + (slots[i].isBlank() ? "Vacío" : slots[i]));
        }
        player.sendMessage("§7/skillbar set <1-8> <ability|spell|evolution:id> · clear <1-8> · cast <1-8>");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Este comando solo está disponible para jugadores.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            show(player);
            return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        try {
            switch (action) {
                case "set" -> {
                    if (args.length != 3) { player.sendMessage("§cUso: /skillbar set <1-8> <ability|spell|evolution:id>"); return true; }
                    player.sendMessage("§a" + assign(player, Integer.parseInt(args[1]), args[2]));
                }
                case "clear" -> {
                    if (args.length != 2) { player.sendMessage("§cUso: /skillbar clear <1-8>"); return true; }
                    player.sendMessage("§a" + clear(player, Integer.parseInt(args[1])));
                }
                case "cast" -> {
                    if (args.length != 2) { player.sendMessage("§cUso: /skillbar cast <1-8>"); return true; }
                    return cast(player, Integer.parseInt(args[1]));
                }
                default -> player.sendMessage("§7Uso: /skillbar [list|set|clear|cast]");
            }
        } catch (NumberFormatException exception) {
            player.sendMessage("§cEl espacio debe ser un número del 1 al 8.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("list", "set", "clear", "cast").stream()
                .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && Set.of("set", "clear", "cast").contains(args[0].toLowerCase(Locale.ROOT)))
            return java.util.stream.IntStream.rangeClosed(1, SLOT_COUNT).mapToObj(String::valueOf)
                    .filter(s -> s.startsWith(args[1])).toList();
        return List.of();
    }
}
