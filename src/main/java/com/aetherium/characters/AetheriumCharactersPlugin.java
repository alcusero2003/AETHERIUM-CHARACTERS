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
        profiles.set("players." + uuid + ".class", id);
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
        player.sendMessage(ChatColor.GREEN + "Ranura " + slot + ": " + skill.getString("name", skillId));
        sendSkillMenu(player, classId);
    }

    private void sendSkillMenu(Player player, String classId) {
        ConfigurationSection tree = skillTreeConfig.getConfigurationSection("classes." + classId);
        if (tree == null) return;
        int level = profiles.getInt("players." + player.getUniqueId() + ".class_level", 1);
        StringBuilder json = new StringBuilder();
        json.append('{').append('"').append("classId").append('"').append(':').append('"')
                .append(jsonEscape(classId)).append('"').append(',');
        json.append('"').append("className").append('"').append(':').append('"')
                .append(jsonEscape(display(classes, classId))).append('"').append(',');
        json.append('"').append("level").append('"').append(':').append(level).append(',');
        json.append('"').append("skills").append('"').append(':').append('[');
        List<Map<?, ?>> skills = tree.getMapList("skills");
        for (int i = 0; i < skills.size(); i++) {
            Map<?, ?> skill = skills.get(i);
            if (i > 0) json.append(',');
            json.append('{')
                    .append('"').append("id").append('"').append(':').append('"').append(jsonEscape(String.valueOf(skill.get("id")))).append('"').append(',')
                    .append('"').append("name").append('"').append(':').append('"').append(jsonEscape(String.valueOf(skill.get("name")))).append('"').append(',')
                    .append('"').append("description").append('"').append(':').append('"').append(jsonEscape(String.valueOf(skill.get("description")))).append('"').append(',')
                    .append('"').append("unlockLevel").append('"').append(':').append(skill.get("unlock_level")).append(',')
                    .append('"').append("energyCost").append('"').append(':').append(skill.get("energy_cost")).append(',')
                    .append('"').append("cooldown").append('"').append(':').append(skill.get("cooldown_seconds"))
                    .append('}');
        }
        json.append(']').append(',').append('"').append("slots").append('"').append(':').append('{');
        for (int slot = 1; slot <= 9; slot++) {
            if (slot > 1) json.append(',');
            String skillId = profiles.getString("players." + player.getUniqueId() + ".skill_slots." + slot, "");
            json.append('"').append(slot).append('"').append(':').append('"').append(jsonEscape(skillId)).append('"');
        }
        json.append('}').append('}');
        byte[] payload = json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            int length = payload.length;
            while ((length & 0xFFFFFF80) != 0) {
                bytes.write((length & 0x7F) | 0x80);
                length >>>= 7;
            }
            bytes.write(length);
            bytes.write(payload);
            player.sendPluginMessage(this, "aetherium:characters_menu", bytes.toByteArray());
        } catch (IOException ex) {
            getLogger().warning("No se pudo enviar el menú de habilidades: " + ex.getMessage());
        }
    }

    private String jsonEscape(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') escaped.append("\\\\");
            else if (c == '"') escaped.append("\\\"");
            else if (c == '\n') escaped.append("\\n");
            else if (c == '\r') escaped.append("\\r");
            else escaped.append(c);
        }
        return escaped.toString();
    }

    private void showSkillSlots(Player player) {
        player.sendMessage(ChatColor.GOLD + "=== Tus 9 habilidades equipadas ===");
        for (int i = 1; i <= 9; i++) {
            String id = profiles.getString("players." + player.getUniqueId() + ".skill_slots." + i, "");
            ConfigurationSection skill = id.isBlank() ? null :
                    skillSection(profiles.getString("players." + player.getUniqueId() + ".class", ""), id);
            player.sendMessage(ChatColor.YELLOW + "" + i + ". " + ChatColor.WHITE +
                    (skill == null ? "Vacía" : skill.getString("name", id)));
        }
    }

    private void chooseSpecialization(Player player, String classId, String specializationId) {
        String root = "players." + player.getUniqueId();
        ConfigurationSection tree = skillTreeConfig.getConfigurationSection("classes." + classId);
        if (tree == null) { player.sendMessage(ChatColor.RED + "No existe el árbol de tu clase."); return; }
        int level = profiles.getInt(root + ".class_level", 1);
        for (Map<?, ?> raw : tree.getMapList("specializations")) {
            if (!specializationId.equals(String.valueOf(raw.get("id")))) continue;
            int required = raw.get("unlock_level") instanceof Number n ? n.intValue() : 15;
            if (level < required) {
                player.sendMessage(ChatColor.RED + "Esta especialización se desbloquea en el nivel " + required + ".");
                return;
            }
            String chosen = profiles.getString(root + ".specialization", "");
            if (!chosen.isBlank() && !chosen.equals(specializationId)) {
                player.sendMessage(ChatColor.RED + "Ya elegiste una especialización. No puedes cambiarla todavía.");
                return;
            }
            profiles.set(root + ".specialization", specializationId);
            saveProfiles();
            player.sendMessage(ChatColor.GOLD + "Especialización elegida: " + ChatColor.YELLOW + raw.get("name"));
            player.sendMessage(ChatColor.GRAY + String.valueOf(raw.get("bonus")));
            return;
        }
        player.sendMessage(ChatColor.RED + "Esa especialización no pertenece a tu clase.");
    }

    private void showSkillTree(Player player, String classId) {
        int level = profiles.getInt("players." + player.getUniqueId() + ".class_level", 1);
        ConfigurationSection tree = skillTreeConfig.getConfigurationSection("classes." + classId);
        if (tree == null) { player.sendMessage(ChatColor.RED + "No hay árbol de habilidades para tu clase."); return; }
        player.sendMessage(ChatColor.GOLD + "=== Árbol de " + display(classes, classId) + " | Nivel " + level + " ===");
        for (Map<?, ?> raw : tree.getMapList("skills")) {
            String id = String.valueOf(raw.get("id"));
            String name = String.valueOf(raw.get("name"));
            int required = raw.get("unlock_level") instanceof Number n ? n.intValue() : 1;
            player.sendMessage((level >= required ? ChatColor.GREEN : ChatColor.DARK_GRAY) +
                    name + ChatColor.GRAY + " — nivel " + required + (level >= required ? " [DESBLOQUEADA]" : " [BLOQUEADA]"));
            player.sendMessage(ChatColor.GRAY + "  /habilidad asignar <1-9> " + id);
        }
        player.sendMessage(ChatColor.AQUA + "Especializaciones:");
        for (Map<?, ?> raw : tree.getMapList("specializations")) {
            String id = String.valueOf(raw.get("id"));
            String name = String.valueOf(raw.get("name"));
            int required = raw.get("unlock_level") instanceof Number n ? n.intValue() : 15;
            player.sendMessage((level >= required ? ChatColor.GREEN : ChatColor.DARK_GRAY) +
                    name + ChatColor.GRAY + " — nivel " + required + " | /habilidad especializar " + id);
        }
        String chosen = profiles.getString("players." + player.getUniqueId() + ".specialization", "");
        player.sendMessage(ChatColor.GRAY + "Elegida: " + (chosen.isBlank() ? "ninguna" : chosen));
    }
    /**
     * Skill visuals are server-side vanilla particles/sounds, so every nearby player
     * sees them without requiring a resource pack. Physical skills use distinct
     * movement profiles instead of reusing the vanilla hand-swing animation.
     */
    private boolean executeClassSkill(Player player, String category, String skillId, ConfigurationSection skill) {
        String type = category.toLowerCase(Locale.ROOT);
        String id = skillId.toLowerCase(Locale.ROOT);
        String classId = getProfile(player.getUniqueId()).map(CharacterProfile::classId).orElse("");
        if (type.contains("combate físico")) return executeMartialSkill(player, classId, id);
        if (type.contains("asesinos") || type.contains("exploradores")) return executeAgilitySkill(player, id);
        if (type.contains("magia")) return executeMagicSkill(player, classId, id);
        if (type.contains("sagradas") || type.contains("apoyo")) return executeHolySkill(player, id);
        if (type.contains("invocación") || type.contains("control")) return executeControlSkill(player, id);
        if (type.contains("oficio") || type.contains("utilidad")) {
            player.getWorld().spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1, 0), 18, .6, .8, .6, .02);
            player.getWorld().playSound(player.getLocation(), org.bukkit.Sound.BLOCK_BEACON_POWER_SELECT, .8f, 1.4f);
            player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 240, 1, true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.LUCK, 240, 0, true, false, true));
            return true;
        }
        player.getWorld().spawnParticle(org.bukkit.Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1, 0), 30, .7, 1, .7, .1);
        player.getWorld().playSound(player.getLocation(), org.bukkit.Sound.ITEM_TOTEM_USE, .7f, 1.2f);
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100, 0, true, false, true));
        return true;
    }

    private boolean executeMartialSkill(Player player, String classId, String skillId) {
        LivingEntity target = nearestTarget(player, 5.5);
        String stage = skillStage(skillId);
        String martialStyle = classId.toLowerCase(Locale.ROOT);
        org.bukkit.Location origin = player.getLocation();
        org.bukkit.util.Vector forward = origin.getDirection().setY(0).normalize();
        if (forward.lengthSquared() < .01) forward = new org.bukkit.util.Vector(0, 0, 1);

        switch (stage) {
            case "guardia" -> {
                player.getWorld().spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, origin.clone().add(0, 1, 0), 14, .8, .5, .8, .02);
                player.getWorld().spawnParticle(org.bukkit.Particle.CRIT, origin.clone().add(0, 1, 0), 20, .65, .8, .65, .12);
                player.getWorld().playSound(origin, org.bukkit.Sound.ITEM_SHIELD_BLOCK, 1f, .8f);
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 1, true, false, true));
                return true;
            }
            case "contraataque" -> {
                org.bukkit.util.Vector side = new org.bukkit.util.Vector(-forward.getZ(), 0, forward.getX()).multiply(.8);
                player.setVelocity(side.add(forward.multiply(.35)).setY(.12));
                player.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, origin, 18, .35, .25, .35, .08);
                player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.35f);
                if (target != null) {
                    target.damage(7.0, player);
                    target.getWorld().spawnParticle(org.bukkit.Particle.CRIT, target.getLocation().add(0, 1, 0), 16, .4, .5, .4, .15);
                }
                return true;
            }
            case "ruptura" -> {
                player.setVelocity(forward.multiply(1.25).setY(.28));
                player.getWorld().spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, origin.clone().add(0, 1, 0), 24, .9, .55, .9, .03);
                player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, .7f);
                if (target != null) {
                    target.damage(9.0, player);
                    target.setVelocity(target.getLocation().toVector().subtract(origin.toVector()).normalize().multiply(.9).setY(.28));
                }
                return true;
            }
            case "tecnica_suprema" -> {
                player.getWorld().spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, origin.clone().add(0, 1, 0), 42, 1.5, .7, 1.5, .04);
                player.getWorld().spawnParticle(org.bukkit.Particle.CRIT, origin.clone().add(0, 1, 0), 35, 1.2, .8, 1.2, .18);
                player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, .55f);
                boolean hit = false;
                for (org.bukkit.entity.Entity entity : player.getNearbyEntities(3.5, 2.5, 3.5)) {
                    if (entity instanceof LivingEntity victim && !(victim instanceof Player)) {
                        victim.damage(10.0, player);
                        hit = true;
                    }
                }
                player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 100, 1, true, false, true));
                return hit || true;
            }
            default -> {
                if (martialStyle.contains("lancero")) {
                    player.setVelocity(forward.multiply(1.15).setY(.08));
                    player.getWorld().spawnParticle(org.bukkit.Particle.CRIT, origin.clone().add(forward.clone().multiply(1.2)).add(0, 1, 0), 18, .12, .2, .12, .08);
                    player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, .9f, 1.35f);
                } else if (martialStyle.contains("luchador") || martialStyle.contains("monje")) {
                    player.setVelocity(forward.multiply(.35).setY(.48));
                    player.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, origin, 22, .45, .15, .45, .12);
                    player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, .75f);
                } else if (martialStyle.contains("berserker")) {
                    player.setVelocity(forward.multiply(.8).setY(.16));
                    player.getWorld().spawnParticle(org.bukkit.Particle.FLAME, origin.clone().add(0, 1, 0), 20, .5, .6, .5, .04);
                    player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_RAVAGER_ATTACK, 1f, .8f);
                } else if (martialStyle.contains("espadachin") || martialStyle.contains("duelista") || martialStyle.contains("danzacuchillas")) {
                    org.bukkit.util.Vector side = new org.bukkit.util.Vector(-forward.getZ(), 0, forward.getX()).multiply(.35);
                    player.setVelocity(forward.multiply(.65).add(side).setY(.1));
                    player.getWorld().spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, origin.clone().add(0, 1, 0), 20, .65, .4, .65, .03);
                    player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.4f);
                } else {
                    player.setVelocity(forward.multiply(.65).setY(.12));
                    player.getWorld().spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, origin.clone().add(0, 1, 0), 12, .45, .35, .45, .02);
                    player.getWorld().playSound(origin, org.bukkit.Sound.ENTITY_PLAYER_ATTACK_STRONG, .9f, 1.1f);
                }
                player.getWorld().spawnParticle(org.bukkit.Particle.CRIT, origin.clone().add(0, 1, 0), 10, .3, .4, .3, .1);
                if (target == null) return true;
                target.damage(martialStyle.contains("berserker") ? 8.0 : 6.0, player);
                player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 60, 0, true, false, true));
                return true;
            }
        }
    }

    private boolean executeAgilitySkill(Player player, String skillId) {
        org.bukkit.Location loc = player.getLocation();
        org.bukkit.util.Vector direction = loc.getDirection().normalize();
        String stage = skillStage(skillId);
        if (stage.equals("acecho") || stage.equals("paso_definitivo")) {
            player.setVelocity(direction.multiply(stage.equals("paso_definitivo") ? 1.45 : .9).setY(.12));
            player.getWorld().spawnParticle(org.bukkit.Particle.PORTAL, loc, 30, .35, .6, .35, .25);
            player.getWorld().playSound(loc, org.bukkit.Sound.ENTITY_ENDERMAN_TELEPORT, .8f, 1.4f);
            player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 60, 0, true, false, true));
        } else if (stage.equals("evasión")) {
            org.bukkit.util.Vector side = new org.bukkit.util.Vector(-direction.getZ(), 0, direction.getX()).multiply(1.1);
            player.setVelocity(side.setY(.2));
            player.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, loc, 24, .4, .5, .4, .08);
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, 1, true, false, true));
        } else if (stage.equals("marca")) {
            LivingEntity target = nearestTarget(player, 12);
            if (target == null) return false;
            target.getWorld().spawnParticle(org.bukkit.Particle.GLOW, target.getLocation().add(0, 1, 0), 24, .4, .7, .4, .03);
            target.getWorld().playSound(target.getLocation(), org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_CHIME, .8f, 1.6f);
            target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0, true, false, true));
            target.damage(4.0, player);
        } else {
            LivingEntity target = nearestTarget(player, 5);
            if (target != null) {
                player.setVelocity(direction.multiply(1.1).setY(.18));
                target.damage(8.0, player);
                target.getWorld().spawnParticle(org.bukkit.Particle.CRIT, target.getLocation().add(0, 1, 0), 20, .4, .5, .4, .15);
            }
        }
        return true;
    }

    private boolean executeMagicSkill(Player player, String classId, String skillId) {
        LivingEntity target = nearestTarget(player, 14);
        if (target == null) return false;
        String stage = skillStage(skillId);
        org.bukkit.Location start = player.getEyeLocation();
        org.bukkit.util.Vector direction = target.getEyeLocation().toVector().subtract(start.toVector()).normalize();
        String id = classId.toLowerCase(Locale.ROOT);
        org.bukkit.Particle primary = org.bukkit.Particle.ENCHANT;
        org.bukkit.Particle secondary = org.bukkit.Particle.END_ROD;
        org.bukkit.Sound sound = org.bukkit.Sound.ENTITY_EVOKER_CAST_SPELL;
        PotionEffectType debuff = PotionEffectType.WEAKNESS;
        if (id.contains("piro") || id.contains("fuego")) {
            primary = org.bukkit.Particle.FLAME; secondary = org.bukkit.Particle.SOUL_FIRE_FLAME;
            sound = org.bukkit.Sound.ENTITY_BLAZE_SHOOT; debuff = PotionEffectType.FIRE_RESISTANCE;
        } else if (id.contains("aero") || id.contains("viento")) {
            primary = org.bukkit.Particle.CLOUD; secondary = org.bukkit.Particle.SWEEP_ATTACK;
            sound = org.bukkit.Sound.ENTITY_PHANTOM_FLAP; debuff = PotionEffectType.LEVITATION;
        } else if (id.contains("elementalista")) {
            if (stage.equals("proyectil")) { primary = org.bukkit.Particle.FLAME; secondary = org.bukkit.Particle.SOUL_FIRE_FLAME; }
            else if (stage.equals("canalizacion")) { primary = org.bukkit.Particle.SNOWFLAKE; secondary = org.bukkit.Particle.END_ROD; }
            else if (stage.equals("explosion")) { primary = org.bukkit.Particle.SPLASH; secondary = org.bukkit.Particle.BUBBLE; }
            else if (stage.equals("dominio")) { primary = org.bukkit.Particle.ELECTRIC_SPARK; secondary = org.bukkit.Particle.ENCHANT; }
            else { primary = org.bukkit.Particle.DRAGON_BREATH; secondary = org.bukkit.Particle.TOTEM_OF_UNDYING; }
        } else if (id.contains("crio") || id.contains("hielo")) {
            primary = org.bukkit.Particle.SNOWFLAKE; secondary = org.bukkit.Particle.END_ROD;
            sound = org.bukkit.Sound.BLOCK_GLASS_BREAK; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("hidro") || id.contains("agua")) {
            primary = org.bukkit.Particle.SPLASH; secondary = org.bukkit.Particle.BUBBLE;
            sound = org.bukkit.Sound.ITEM_TRIDENT_RIPTIDE_1; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("electro") || id.contains("rayo")) {
            primary = org.bukkit.Particle.ELECTRIC_SPARK; secondary = org.bukkit.Particle.CRIT;
            sound = org.bukkit.Sound.ENTITY_LIGHTNING_BOLT_THUNDER; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("geo") || id.contains("tierra")) {
            primary = org.bukkit.Particle.CLOUD; secondary = org.bukkit.Particle.CRIT;
            sound = org.bukkit.Sound.BLOCK_STONE_BREAK; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("nigro") || id.contains("brujo") || id.contains("oscuro")) {
            primary = org.bukkit.Particle.SOUL_FIRE_FLAME; secondary = org.bukkit.Particle.DRAGON_BREATH;
            sound = org.bukkit.Sound.ENTITY_WITHER_SHOOT; debuff = PotionEffectType.WITHER;
        } else if (id.contains("luz") || id.contains("sagrado")) {
            primary = org.bukkit.Particle.END_ROD; secondary = org.bukkit.Particle.TOTEM_OF_UNDYING;
            sound = org.bukkit.Sound.BLOCK_BEACON_ACTIVATE; debuff = PotionEffectType.GLOWING;
        } else if (id.contains("crono") || id.contains("tiempo")) {
            primary = org.bukkit.Particle.REVERSE_PORTAL; secondary = org.bukkit.Particle.ENCHANT;
            sound = org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_RESONATE; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("ilusion")) {
            primary = org.bukkit.Particle.WITCH; secondary = org.bukkit.Particle.PORTAL;
            sound = org.bukkit.Sound.ENTITY_ILLUSIONER_CAST_SPELL; debuff = PotionEffectType.BLINDNESS;
        }

        int count = switch (stage) {
            case "cataclismo" -> 110;
            case "dominio" -> 78;
            case "explosion" -> 64;
            case "canalizacion" -> 42;
            default -> 26;
        };
        double spread = switch (stage) {
            case "cataclismo" -> 1.45;
            case "dominio" -> 1.1;
            case "explosion" -> .95;
            case "canalizacion" -> .65;
            default -> .45;
        };
        if (stage.equals("canalizacion")) {
            for (int ring = 0; ring < 3; ring++) {
                double radius = .35 + ring * .25;
                for (int point = 0; point < 18; point++) {
                    double angle = (Math.PI * 2 * point / 18.0) + ring;
                    org.bukkit.Location orbit = player.getLocation().add(Math.cos(angle) * radius, .35 + ring * .35, Math.sin(angle) * radius);
                    player.getWorld().spawnParticle(secondary, orbit, 2, .04, .04, .04, .01);
                }
            }
        }
        if (stage.equals("dominio") || stage.equals("cataclismo")) {
            org.bukkit.Location caster = player.getLocation();
            int points = stage.equals("cataclismo") ? 72 : 48;
            double radius = stage.equals("cataclismo") ? 5.0 : 3.2;
            for (int point = 0; point < points; point++) {
                double angle = Math.PI * 2 * point / points;
                org.bukkit.Location ringPoint = caster.clone().add(Math.cos(angle) * radius, .12, Math.sin(angle) * radius);
                player.getWorld().spawnParticle(secondary, ringPoint, 2, .08, .05, .08, .01);
            }
        }
        for (double t = 0; t < 1.0; t += .055) {
            org.bukkit.Location point = start.clone().add(direction.clone().multiply(t * start.distance(target.getEyeLocation())));
            player.getWorld().spawnParticle(primary, point, 2, spread * .18, spread * .18, spread * .18, .015);
        }
        org.bukkit.Location impact = target.getLocation().add(0, 1, 0);
        target.getWorld().spawnParticle(primary, impact, count, spread, spread, spread, .12);
        target.getWorld().spawnParticle(secondary, impact, Math.max(12, count / 2), spread * .7, spread * .8, spread * .7, .08);
        target.getWorld().playSound(impact, sound, 1f, stage.equals("tecnica_suprema") ? .65f : 1.1f);
        double damage = switch (stage) {
            case "cataclismo" -> 18;
            case "dominio" -> 10;
            case "explosion" -> 12;
            case "canalizacion" -> 8;
            default -> 7;
        };
        if (stage.equals("explosion") || stage.equals("dominio") || stage.equals("cataclismo")) {
            double radius = stage.equals("cataclismo") ? 6.0 : stage.equals("dominio") ? 4.0 : 3.0;
            for (org.bukkit.entity.Entity entity : target.getNearbyEntities(radius, radius, radius)) {
                if (entity instanceof LivingEntity victim && !(victim instanceof Player)) victim.damage(damage * .65, player);
            }
            target.damage(damage, player);
        } else {
            target.damage(damage, player);
        }
        if (debuff == PotionEffectType.FIRE_RESISTANCE) target.setFireTicks(80);
        else if (debuff == PotionEffectType.WITHER) target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 0, true, true, true));
        else if (debuff == PotionEffectType.GLOWING) target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0, true, true, true));
        else target.addPotionEffect(new PotionEffect(debuff, 60, stage.equals("tecnica_suprema") ? 1 : 0, true, true, true));
        if (stage.equals("cataclismo") || stage.equals("tecnica_suprema")) {
            player.getWorld().spawnParticle(org.bukkit.Particle.FLASH, impact, 1, 0, 0, 0, 0);
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, true, false, true));
        }
        return true;
    }

    private boolean executeHolySkill(Player player, String skillId) {
        String stage = skillStage(skillId);
        org.bukkit.Location center = player.getLocation();
        int radius = stage.equals("tecnica_suprema") ? 9 : 6;
        boolean affected = false;
        for (org.bukkit.entity.Entity entity : player.getNearbyEntities(radius, 4, radius)) {
            if (entity instanceof Player ally) {
                org.bukkit.Location at = ally.getLocation().add(0, 1, 0);
                ally.getWorld().spawnParticle(org.bukkit.Particle.END_ROD, at, 22, .6, .8, .6, .05);
                ally.getWorld().spawnParticle(org.bukkit.Particle.HEART, at, 5, .4, .7, .4, .02);
                double max = ally.getAttribute(Attribute.MAX_HEALTH).getValue();
                ally.setHealth(Math.min(max, ally.getHealth() + (stage.equals("tecnica_suprema") ? 10 : 6)));
                ally.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 120, 1, true, false, true));
                affected = true;
            }
        }
        double max = player.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (player.getHealth() < max || stage.equals("tecnica_suprema")) {
            player.setHealth(Math.min(max, player.getHealth() + 6));
            player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 120, 1, true, false, true));
            affected = true;
        }
        player.getWorld().spawnParticle(org.bukkit.Particle.TOTEM_OF_UNDYING, center.add(0, 1, 0), 35, 1.2, 1, 1.2, .08);
        player.getWorld().playSound(center, org.bukkit.Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.3f);
        return affected || true;
    }

    private boolean executeControlSkill(Player player, String skillId) {
        LivingEntity target = nearestTarget(player, 12);
        if (target == null) return false;
        String stage = skillStage(skillId);
        org.bukkit.Location at = target.getLocation().add(0, .2, 0);
        target.getWorld().spawnParticle(org.bukkit.Particle.REVERSE_PORTAL, at, stage.equals("tecnica_suprema") ? 55 : 28, .7, .8, .7, .12);
        target.getWorld().spawnParticle(org.bukkit.Particle.SOUL, at, 18, .5, .8, .5, .05);
        target.getWorld().playSound(at, org.bukkit.Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, .8f, .7f);
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, stage.equals("tecnica_suprema") ? 3 : 1, true, true, true));
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 80, 0, true, false, true));
        target.damage(stage.equals("tecnica_suprema") ? 8 : 3, player);
        if (stage.equals("ruptura") || stage.equals("tecnica_suprema")) {
            target.setVelocity(new org.bukkit.util.Vector(0, .45, 0));
        }
        return true;
    }

    private String skillStage(String skillId) {
        if (skillId.endsWith("_proyectil_arcano")) return "proyectil";
        if (skillId.endsWith("_canalizacion")) return "canalizacion";
        if (skillId.endsWith("_explosion_elemental")) return "explosion";
        if (skillId.endsWith("_dominio_arcano")) return "dominio";
        if (skillId.endsWith("_cataclismo")) return "cataclismo";
        if (skillId.endsWith("_guardia")) return "guardia";
        if (skillId.endsWith("_contraataque")) return "contraataque";
        if (skillId.endsWith("_ruptura")) return "ruptura";
        if (skillId.endsWith("_tecnica_suprema")) return "tecnica_suprema";
        if (skillId.endsWith("_acecho")) return "acecho";
        if (skillId.endsWith("_evasión") || skillId.endsWith("_evasion")) return "evasión";
        if (skillId.endsWith("_marca")) return "marca";
        if (skillId.endsWith("_paso_definitivo")) return "paso_definitivo";
        return "ataque";
    }

    private LivingEntity nearestTarget(Player player, double range) {
        return player.getNearbyEntities(range, range, range).stream()
                .filter(entity -> entity instanceof LivingEntity && !(entity instanceof Player))
                .map(entity -> (LivingEntity) entity)
                .filter(entity -> entity.getLocation().distanceSquared(player.getLocation()) <= range * range)
                .min(Comparator.comparingDouble(entity -> entity.getLocation().distanceSquared(player.getLocation())))
                .orElse(null);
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

    private String display(Map<String, ConfigurationSection> map, String id) {
        ConfigurationSection section = map.get(id);
        return section == null ? id : section.getString("name", id);
    }
}
