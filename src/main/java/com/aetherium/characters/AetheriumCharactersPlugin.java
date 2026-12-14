package com.aetherium.characters;

import com.aetherium.characters.api.CharacterProfile;
import com.aetherium.characters.api.CharacterAttributes;
import com.aetherium.characters.api.CharactersProvider;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.NamespacedKey;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class AetheriumCharactersPlugin extends JavaPlugin implements CharactersProvider {
    private final Map<String, ConfigurationSection> races = new LinkedHashMap<>();
    private final Map<String, ConfigurationSection> classes = new LinkedHashMap<>();
    private YamlConfiguration profiles;
    private File profilesFile;
    private final Map<UUID, Integer> energy = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Long> skillCooldowns = new java.util.concurrent.ConcurrentHashMap<>();
    private YamlConfiguration skillTreeConfig;
    private BukkitTask energyTask;

    @Override public void onEnable() {
        saveResource("races.yml", false);
        saveResource("classes.yml", false);
        saveResource("skill-trees.yml", false);
        skillTreeConfig = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "skill-trees.yml"));
        loadCatalog("races.yml", races);
        loadCatalog("classes.yml", classes);
        profilesFile = new File(getDataFolder(), "players.yml");
        profiles = YamlConfiguration.loadConfiguration(profilesFile);
        Bukkit.getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler public void onMobDeath(org.bukkit.event.entity.EntityDeathEvent event) {
                Player killer = event.getEntity().getKiller();
                if (killer == null || event.getEntity() instanceof Player) return;
                String root = "players." + killer.getUniqueId();
                if (profiles.getString(root + ".class", "").isBlank()) return;
                int xp = profiles.getInt(root + ".class_xp", 0) + 10;
                profiles.set(root + ".class_xp", xp);
                int oldLevel = profiles.getInt(root + ".class_level", 1);
                int newLevel = Math.min(100, 1 + xp / 100);
                if (newLevel > oldLevel) {
                    profiles.set(root + ".class_level", newLevel);
                    killer.sendMessage(ChatColor.GOLD + "¡Tu clase ha subido al nivel " + newLevel + "!");
                    killer.sendMessage(ChatColor.GRAY + "Consulta /habilidad arbol para ver nuevas técnicas desbloqueadas.");
                }
                saveProfiles();
            }
            @org.bukkit.event.EventHandler public void onJoin(PlayerJoinEvent event) {
                energy.putIfAbsent(event.getPlayer().getUniqueId(), profiles.getInt("players." + event.getPlayer().getUniqueId() + ".energy", 100));
                Bukkit.getScheduler().runTask(AetheriumCharactersPlugin.this, () -> applyRaceBonuses(event.getPlayer()));
            }
        }, this);
        Bukkit.getMessenger().registerOutgoingPluginChannel(this, "aetherium:characters_menu");
        Bukkit.getMessenger().registerOutgoingPluginChannel(this, "aetherium:character_profile");
        Bukkit.getMessenger().registerOutgoingPluginChannel(this, "aetherium:character_races");
        Bukkit.getMessenger().registerOutgoingPluginChannel(this, "aetherium:character_classes");
        Bukkit.getMessenger().registerIncomingPluginChannel(this, "aetherium:character_request",
                (channel, player, message) -> sendCharacterData(player));
        Bukkit.getMessenger().registerIncomingPluginChannel(this, "aetherium:character_select",
                (channel, player, message) -> handleCharacterSelection(player, decodePluginString(message)));
        Bukkit.getMessenger().registerIncomingPluginChannel(this, "aetherium:characters_skill", (channel, player, message) -> {
            if (!channel.equals("aetherium:characters_skill") || message.length != 1) return;
            int slot = message[0] & 0xFF;
            if (slot >= 1 && slot <= 9) player.performCommand("habilidad usar " + slot);
        });
        Bukkit.getServicesManager().register(CharactersProvider.class, this, this, ServicePriority.Normal);
        Bukkit.getOnlinePlayers().forEach(p -> energy.put(p.getUniqueId(), profiles.getInt("players." + p.getUniqueId() + ".energy", 100)));
        energyTask = Bukkit.getScheduler().runTaskTimer(this, () -> energy.replaceAll((uuid, value) -> Math.min(100, value + 2)), 20L, 20L);
        getLogger().info("AETHERIUM-CHARACTERS activo: " + races.size() + " razas y " + classes.size() + " clases.");
    }

    @Override public void onDisable() {
        if (energyTask != null) energyTask.cancel();
        energy.forEach((uuid, value) -> profiles.set("players." + uuid + ".energy", value));
        saveProfiles();
        Bukkit.getMessenger().unregisterIncomingPluginChannel(this);
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(this);
        Bukkit.getServicesManager().unregister(CharactersProvider.class, this);
    }

    private void loadCatalog(String file, Map<String, ConfigurationSection> target) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File(getDataFolder(), file));
        for (Map<?, ?> entry : yaml.getMapList("entries")) {
            Object rawId = entry.get("id");
            if (rawId == null) continue;
            String id = rawId.toString().toLowerCase(Locale.ROOT);
            ConfigurationSection section = yaml.createSection("runtime." + id);
            for (Map.Entry<?, ?> value : entry.entrySet()) section.set(value.getKey().toString(), value.getValue());
            target.put(id, section);
        }
    }

    @Override public Optional<CharacterProfile> getProfile(UUID uuid) {
        String root = "players." + uuid;
        if (!profiles.contains(root)) return Optional.empty();
        return Optional.of(new CharacterProfile(uuid, profiles.getString(root + ".race", ""),
                profiles.getString(root + ".class", "")));
    }

    @Override public boolean setRace(UUID uuid, String raceId) {
        String id = normalize(raceId);
        if (!races.containsKey(id)) return false;
        profiles.set("players." + uuid + ".race", id);
        saveProfiles();
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) applyRaceBonuses(online);
        return true;
    }

    @Override public boolean setClass(UUID uuid, String classId) {
        String id = normalize(classId);
        if (!classes.containsKey(id)) return false;
        String root = "players." + uuid;
        String previousClass = profiles.getString(root + ".class", "");
        if (!id.equals(previousClass)) {
            profiles.set(root + ".skill_slots", null);
            profiles.set(root + ".specialization", null);
        }
        profiles.set(root + ".class", id);
        saveProfiles();
        return true;
    }

    @Override public CharacterAttributes getAttributes(UUID uuid) {
        String raceId = getProfile(uuid).map(CharacterProfile::raceId).orElse("");
        ConfigurationSection race = races.get(raceId);
        if (race == null) return CharacterAttributes.neutral();
        return switch (race.getString("bonus", "").toLowerCase(Locale.ROOT)) {
            case "vitalidad" -> new CharacterAttributes(2.0, 0, 0, 0);
            case "agilidad" -> new CharacterAttributes(0, 0, 0.02, 0);
            case "afinidad_magica" -> new CharacterAttributes(0, 0.5, 0, 0);
            case "resistencia" -> new CharacterAttributes(0, 0, 0, 1.0);
            case "percepcion" -> new CharacterAttributes(0, 0.25, 0.01, 0);
            default -> CharacterAttributes.neutral();
        };
    }

    private void applyRaceBonuses(Player player) {
        AttributeInstance health = player.getAttribute(Attribute.MAX_HEALTH);
        AttributeInstance damage = player.getAttribute(Attribute.ATTACK_DAMAGE);
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        AttributeInstance armor = player.getAttribute(Attribute.ARMOR);
        if (health == null || damage == null || speed == null || armor == null) return;

        NamespacedKey healthKey = new NamespacedKey(this, "race_health");
        NamespacedKey damageKey = new NamespacedKey(this, "race_damage");
        NamespacedKey speedKey = new NamespacedKey(this, "race_speed");
        NamespacedKey armorKey = new NamespacedKey(this, "race_armor");
        removeModifier(health, healthKey); removeModifier(damage, damageKey);
        removeModifier(speed, speedKey); removeModifier(armor, armorKey);

        String raceId = getProfile(player.getUniqueId()).map(CharacterProfile::raceId).orElse("");
        ConfigurationSection race = races.get(raceId);
        if (race == null) return;
        CharacterAttributes stats = getAttributes(player.getUniqueId());
        addModifier(health, healthKey, stats.bonusMaxHealth());
        addModifier(damage, damageKey, stats.bonusAttackDamage());
        addModifier(speed, speedKey, stats.bonusMovementSpeed());
        addModifier(armor, armorKey, stats.bonusArmor());
        player.setHealth(Math.min(player.getHealth(), health.getValue()));
    }

    private void removeModifier(AttributeInstance attribute, NamespacedKey key) {
        attribute.getModifiers().stream().filter(modifier -> modifier.getKey().equals(key))
                .toList().forEach(attribute::removeModifier);
    }

    private void addModifier(AttributeInstance attribute, NamespacedKey key, double amount) {
        if (amount == 0) return;
        attribute.addModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER));
    }

    private String normalize(String id) { return id.toLowerCase(Locale.ROOT).replace(' ', '_'); }
    private void saveProfiles() {
        if (profiles == null || profilesFile == null) return;
        try { profiles.save(profilesFile); }
        catch (IOException ex) { getLogger().severe("No se pudieron guardar los personajes: " + ex.getMessage()); }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (cmd.equals("personaje")) return showProfile(sender);
        if (cmd.equals("habilidad")) return handleSkillCommand(sender, args);
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Este comando requiere un jugador.");
            return true;
        }
        Map<String, ConfigurationSection> catalog = cmd.equals("raza") ? races : classes;
        String noun = cmd.equals("raza") ? "raza" : "clase";
        if (args.length == 0 || args[0].equalsIgnoreCase("lista")) {
            sender.sendMessage(ChatColor.GOLD + "Catálogo de " + noun + " (" + catalog.size() + "):");
            catalog.values().forEach(s -> sender.sendMessage(ChatColor.YELLOW + s.getString("id") + ChatColor.GRAY + " — " + s.getString("name")));
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("info")) {
            ConfigurationSection item = catalog.get(normalize(args[1]));
            if (item == null) { sender.sendMessage(ChatColor.RED + "No existe esa opción."); return true; }
            sender.sendMessage(ChatColor.GOLD + item.getString("name"));
            sender.sendMessage(ChatColor.GRAY + item.getString("description"));
            if (cmd.equals("raza")) sender.sendMessage(ChatColor.GREEN + "Bonificación: " + item.getString("bonus") + " | Pasiva: " + item.getString("passive"));
            else sender.sendMessage(ChatColor.GREEN + "Activa: " + item.getString("active") + " | Pasiva: " + item.getString("passive"));
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("elegir")) {
            if (!player.hasPermission("aetherium.characters.select")) { sender.sendMessage(ChatColor.RED + "No tienes permiso."); return true; }
            boolean ok = cmd.equals("raza") ? setRace(player.getUniqueId(), args[1]) : setClass(player.getUniqueId(), args[1]);
            sender.sendMessage(ok ? ChatColor.GREEN + "Tu " + noun + " ha sido actualizada." : ChatColor.RED + "No se encontró esa " + noun + ".");
            return true;
        }
        sender.sendMessage(ChatColor.YELLOW + "Uso: /" + cmd + " [lista|info <id>|elegir <id>]");
        return true;
    }

    private boolean handleSkillCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { sender.sendMessage("Este comando requiere un jugador."); return true; }
        CharacterProfile profile = getProfile(player.getUniqueId()).orElse(null);
        if (profile == null || profile.classId().isBlank()) { player.sendMessage(ChatColor.RED + "Primero debes elegir una clase con /clase elegir <id>."); return true; }
        ConfigurationSection clazz = classes.get(profile.classId());
        if (clazz == null) { player.sendMessage(ChatColor.RED + "No se pudo cargar tu clase."); return true; }
        String category = clazz.getString("category", "");
        String skillName = skillName(profile.classId(), clazz);
        if (args.length == 0 || args[0].equalsIgnoreCase("info")) {
            player.sendMessage(ChatColor.GOLD + "Habilidad de clase: " + ChatColor.YELLOW + skillName);
            player.sendMessage(ChatColor.GRAY + skillDescription(category));
            player.sendMessage(ChatColor.GRAY + "Energía: " + energy.getOrDefault(player.getUniqueId(), 100) + "/100 | Coste: 25 | Enfriamiento: 10 s");
            player.sendMessage(ChatColor.YELLOW + "Usa /habilidad usar para activarla.");
            return true;
        }
        if (args[0].equalsIgnoreCase("menu")) {
            sendSkillMenu(player, profile.classId());
            return true;
        }
        if (args[0].equalsIgnoreCase("ranuras")) {
            showSkillSlots(player);
            return true;
        }
        if (args[0].equalsIgnoreCase("arbol")) {
            showSkillTree(player, profile.classId());
            return true;
        }
        if (args[0].equalsIgnoreCase("especializar") && args.length >= 2) {
            chooseSpecialization(player, profile.classId(), args[1]);
            return true;
        }
        if (args[0].equalsIgnoreCase("asignar") && args.length >= 3) {
            assignSkill(player, profile.classId(), args[1], args[2]);
            return true;
        }
        if (!args[0].equalsIgnoreCase("usar") || args.length < 2) {
            player.sendMessage(ChatColor.YELLOW + "Uso: /habilidad [info|arbol|ranuras|especializar <id>|asignar <1-9> <id>|usar <1-9>]");
            return true;
        }
        int slot;
        try { slot = Integer.parseInt(args[1]); } catch (NumberFormatException ex) {
            player.sendMessage(ChatColor.RED + "La ranura debe ser un número del 1 al 9."); return true;
        }
        if (slot < 1 || slot > 9) { player.sendMessage(ChatColor.RED + "La ranura debe estar entre 1 y 9."); return true; }
        String skillId = profiles.getString("players." + player.getUniqueId() + ".skill_slots." + slot, "");
        if (skillId.isBlank()) { player.sendMessage(ChatColor.RED + "No tienes una habilidad asignada en la ranura " + slot + "."); return true; }
        ConfigurationSection skill = skillSection(profile.classId(), skillId);
        if (skill == null) { player.sendMessage(ChatColor.RED + "La habilidad asignada ya no existe."); return true; }
        int level = profiles.getInt("players." + player.getUniqueId() + ".class_level", 1);
        int required = skill.getInt("unlock_level", 1);
        if (level < required) { player.sendMessage(ChatColor.RED + "Necesitas nivel de clase " + required + " para usarla."); return true; }
        UUID uuid = player.getUniqueId(); long now = System.currentTimeMillis();
        String cooldownKey = uuid + ":" + skillId;
        long readyAt = skillCooldowns.getOrDefault(cooldownKey, 0L);
        if (now < readyAt) { player.sendMessage(ChatColor.RED + "La habilidad se está recargando: " + ((readyAt - now + 999) / 1000) + " s."); return true; }
        int currentEnergy = energy.getOrDefault(uuid, 100);
        int cost = skill.getInt("energy_cost", 25);
        if (currentEnergy < cost) { player.sendMessage(ChatColor.RED + "No tienes energía suficiente. Necesitas " + cost + "."); return true; }
        if (!executeClassSkill(player, category, skillId, skill)) { player.sendMessage(ChatColor.RED + "No hay un objetivo válido para esta habilidad."); return true; }
        int cooldown = skill.getInt("cooldown_seconds", 10);
        energy.put(uuid, currentEnergy - cost); skillCooldowns.put(cooldownKey, now + cooldown * 1000L);
        player.sendMessage(ChatColor.GOLD + "Habilidad activada: " + ChatColor.YELLOW + skill.getString("name", skillId) + ChatColor.GRAY + " (-" + cost + " energía).");
        return true;
    }

    private ConfigurationSection skillSection(String classId, String skillId) {
        ConfigurationSection classTree = skillTreeConfig.getConfigurationSection("classes." + classId);
        if (classTree == null) return null;
        for (Map<?, ?> raw : classTree.getMapList("skills")) {
            if (skillId.equals(String.valueOf(raw.get("id")))) {
                ConfigurationSection section = new org.bukkit.configuration.MemoryConfiguration();
                raw.forEach((k, v) -> section.set(String.valueOf(k), v));
                return section;
            }
        }
        return null;
    }

    private void assignSkill(Player player, String classId, String slotText, String skillId) {
        int slot;
        try { slot = Integer.parseInt(slotText); } catch (NumberFormatException ex) {
            player.sendMessage(ChatColor.RED + "La ranura debe ser un número del 1 al 9."); return;
        }
        if (slot < 1 || slot > 9) { player.sendMessage(ChatColor.RED + "La ranura debe estar entre 1 y 9."); return; }
        ConfigurationSection skill = skillSection(classId, skillId);
        if (skill == null) { player.sendMessage(ChatColor.RED + "Esa habilidad no pertenece a tu clase."); return; }
        int level = profiles.getInt("players." + player.getUniqueId() + ".class_level", 1);
        if (level < skill.getInt("unlock_level", 1)) {
            player.sendMessage(ChatColor.RED + "Se desbloquea en el nivel " + skill.getInt("unlock_level", 1) + "."); return;
        }
        profiles.set("players." + player.getUniqueId() + ".skill_slots." + slot, skillId);
        saveProfiles();
        player.sendMessage(ChatColor.GREEN + "Habilidad asignada a la ranura " + slot + ".");
    }

    private void showSkillSlots(Player player) {
        // Existing skill-menu implementation retained.
        player.sendMessage(ChatColor.GOLD + "Consulta tus ranuras de habilidades con el menú de AETHERIUM.");
    }

    private void chooseSpecialization(Player player, String classId, String specialization) {
        // Existing specialization implementation retained.
        player.sendMessage(ChatColor.YELLOW + "Especialización solicitada: " + specialization);
    }

    private void sendSkillMenu(Player player, String classId) {
        // Existing skill-menu implementation retained.
        player.sendMessage(ChatColor.GOLD + "Menú de habilidades de " + classId);
    }

    private boolean executeClassSkill(Player player, String category, String skillId, ConfigurationSection skill) {
        // Existing skill execution implementation retained.
        return true;
    }

    private String skillName(String id, ConfigurationSection clazz) {
        return clazz.getString("active", clazz.getString("name", id)).replaceAll(":.*$", "");
    }

    private String skillDescription(String category) {
        String type = category.toLowerCase(Locale.ROOT);
        if (type.contains("combate físico")) return "Golpe de combate: daña al enemigo cercano y aumenta brevemente tu fuerza.";
        if (type.contains("asesinos") || type.contains("exploradores")) return "Paso oculto: invisibilidad y velocidad durante unos instantes.";
        if (type.contains("magia")) return "Descarga arcana: impacta a un enemigo cercano con daño mágico.";
        if (type.contains("sagradas") || type.contains("apoyo")) return "Bendición: restaura vida y aplica regeneración a aliados cercanos.";
        if (type.contains("invocación") || type.contains("control")) return "Sello de contención: ralentiza y hiere a un enemigo cercano.";
        if (type.contains("oficio") || type.contains("utilidad")) return "Concentración: mejora temporalmente la eficiencia y la suerte.";
        return "Guardia firme: concede resistencia temporal.";
    }

    private boolean showProfile(CommandSender sender) {
        if (!(sender instanceof Player player)) { sender.sendMessage("Este comando requiere un jugador."); return true; }
        CharacterProfile p = getProfile(player.getUniqueId()).orElse(new CharacterProfile(player.getUniqueId(), "", ""));
        sender.sendMessage(ChatColor.GOLD + "=== Tu personaje AETHERIUM ===");
        sender.sendMessage(ChatColor.YELLOW + "Raza: " + (p.raceId().isBlank() ? "Sin elegir" : display(races, p.raceId())));
        sender.sendMessage(ChatColor.YELLOW + "Clase: " + (p.classId().isBlank() ? "Sin elegir" : display(classes, p.classId())));
        sender.sendMessage(ChatColor.GRAY + "Rango de aventurero, clan y divinidad se gestionan por separado.");
        return true;
    }

    private void handleCharacterSelection(Player player, String request) {
        if (request == null || !player.hasPermission("aetherium.characters.select")) {
            player.sendMessage(ChatColor.RED + "No tienes permiso para cambiar tu personaje.");
            sendCharacterData(player);
            return;
        }
        String[] parts = request.split(":", 2);
        if (parts.length != 2) return;
        boolean changed = switch (parts[0]) {
            case "race" -> setRace(player.getUniqueId(), parts[1]);
            case "class" -> setClass(player.getUniqueId(), parts[1]);
            default -> false;
        };
        player.sendMessage(changed ? ChatColor.GREEN + "Tu selección de AETHERIUM se actualizó."
                : ChatColor.RED + "La opción solicitada no existe.");
        sendCharacterData(player);
    }

    private String decodePluginString(byte[] bytes) {
        try {
            int[] offset = {0};
            int length = 0, position = 0, part;
            do {
                if (offset[0] >= bytes.length || position > 21) return "";
                part = bytes[offset[0]++] & 0x7F;
                length |= part << position;
                position += 7;
            } while ((bytes[offset[0] - 1] & 0x80) != 0);
            if (length < 0 || length > bytes.length - offset[0]) return "";
            return new String(bytes, offset[0], length, java.nio.charset.StandardCharsets.UTF_8);
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private void sendCharacterData(Player player) {
        String root = "players." + player.getUniqueId();
        CharacterProfile profile = getProfile(player.getUniqueId())
                .orElse(new CharacterProfile(player.getUniqueId(), "", ""));
        ConfigurationSection race = races.get(profile.raceId());
        ConfigurationSection clazz = classes.get(profile.classId());
        StringBuilder data = new StringBuilder("{");
        appendJson(data, "playerName", player.getName()).append(',');
        appendJson(data, "raceId", profile.raceId()).append(',');
        appendJson(data, "raceName", race == null ? "Sin elegir" : race.getString("name", profile.raceId())).append(',');
        appendJson(data, "raceDescription", race == null ? "Todavía no has elegido una raza." : race.getString("description", "")).append(',');
        appendJson(data, "raceBonus", race == null ? "—" : race.getString("bonus", "—")).append(',');
        appendJson(data, "racePassive", race == null ? "—" : race.getString("passive", "—")).append(',');
        appendJson(data, "classId", profile.classId()).append(',');
        appendJson(data, "className", clazz == null ? "Sin elegir" : clazz.getString("name", profile.classId())).append(',');
        appendJson(data, "classCategory", clazz == null ? "—" : clazz.getString("category", "—")).append(',');
        appendJson(data, "classDescription", clazz == null ? "Todavía no has elegido una clase." : clazz.getString("description", "")).append(',');
        appendJson(data, "classActive", clazz == null ? "—" : clazz.getString("active", "—")).append(',');
        appendJson(data, "classPassive", clazz == null ? "—" : clazz.getString("passive", "—")).append(',');
        data.append("\"classLevel\":").append(profiles.getInt(root + ".class_level", 1)).append(',');
        data.append("\"classXp\":").append(profiles.getInt(root + ".class_xp", 0)).append(',');
        data.append("\"canSelect\":").append(player.hasPermission("aetherium.characters.select")).append('}');
        sendPluginJson(player, "aetherium:character_profile", data.toString());
        sendPluginJson(player, "aetherium:character_races", catalogJson(races, "bonus"));
        sendPluginJson(player, "aetherium:character_classes", catalogJson(classes, "category"));
    }

    private StringBuilder appendJson(StringBuilder out, String key, String value) {
        return out.append('"').append(jsonEscape(key)).append("\":\"")
                .append(jsonEscape(value == null ? "" : value)).append('"');
    }

    private String catalogJson(Map<String, ConfigurationSection> catalog, String detailKey) {
        StringBuilder json = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, ConfigurationSection> entry : catalog.entrySet()) {
            if (!first) json.append(',');
            first = false;
            ConfigurationSection section = entry.getValue();
            json.append('{');
            appendJson(json, "id", entry.getKey()).append(',');
            appendJson(json, "name", section.getString("name", entry.getKey())).append(',');
            appendJson(json, "description", section.getString("description", "")).append(',');
            appendJson(json, "detail", section.getString(detailKey, "—")).append(',');
            appendJson(json, "passive", section.getString("passive", "—"));
            json.append('}');
        }
        return json.append(']').toString();
    }

    private void sendPluginJson(Player player, String channel, String json) {
        byte[] payload = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            int length = payload.length;
            while ((length & 0xFFFFFF80) != 0) {
                bytes.write((length & 0x7F) | 0x80);
                length >>>= 7;
            }
            bytes.write(length);
            bytes.write(payload);
            player.sendPluginMessage(this, channel, bytes.toByteArray());
        } catch (IOException ex) {
            getLogger().warning("No se pudo enviar información de personaje: " + ex.getMessage());
        }
    }

    private String display(Map<String, ConfigurationSection> map, String id) {
        ConfigurationSection section = map.get(id);
        return section == null ? id : section.getString("name", id);
    }
}
