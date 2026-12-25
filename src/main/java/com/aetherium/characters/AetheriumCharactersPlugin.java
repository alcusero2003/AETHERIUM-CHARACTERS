package com.aetherium.characters;

import com.aetherium.characters.api.CharacterProfile;
import com.aetherium.characters.api.CharacterOption;
import com.aetherium.characters.api.CharacterChangedEvent;
import com.aetherium.characters.api.CharacterAttributes;
import com.aetherium.characters.api.CharactersProvider;
import com.aetherium.characters.api.AdventurerRank;
import com.aetherium.characters.api.AdventurerRankProvider;
import com.aetherium.characters.profile.PlayerProfileService;
import com.aetherium.integration.AetheriumCoreLink;
import com.aetherium.skills.SkillForgeModule;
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
    private RankStore ranks;
    private AdventurerRankProvider rankProvider;
    private PlayerProfileService profileService;
    private AetheriumCoreLink coreLink;
    private SkillForgeModule skillForgeModule;

    @Override public void onEnable() {
        ranks = new RankStore(this);
        ranks.load();
        rankProvider = ranks::rankOf;
        Bukkit.getServicesManager().register(AdventurerRankProvider.class, rankProvider, this, ServicePriority.Normal);
        profileService = new PlayerProfileService(this);
        profileService.register();
        if (getCommand("aerank") != null) getCommand("aerank").setExecutor(this::onRankCommand);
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
        coreLink = AetheriumCoreLink.connect(this, "aetherium:characters");
        skillForgeModule = new SkillForgeModule(this);
        skillForgeModule.enable();
        getLogger().info("AETHERIUM-CHARACTERS 0.7.2 activo: " + races.size() + " razas y " + classes.size() + " clases; rangos, perfiles y CORE registrados.");
    }

    @Override public void onDisable() {
        if (skillForgeModule != null) skillForgeModule.disable();
        if (ranks != null) ranks.save();
        if (rankProvider != null) Bukkit.getServicesManager().unregister(AdventurerRankProvider.class, rankProvider);
        if (coreLink != null) coreLink.close();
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
        String previousRace = profiles.getString("players." + uuid + ".race", "");
        profiles.set("players." + uuid + ".race", id);
        saveProfiles();
        Bukkit.getPluginManager().callEvent(new CharacterChangedEvent(
                uuid, CharacterChangedEvent.ChangeType.RACE, previousRace, id));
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
            // Las ranuras y la especialización pertenecen a la clase anterior.
            profiles.set(root + ".skill_slots", null);
            profiles.set(root + ".specialization", null);
            profiles.set(root + ".evolution", null);
            profiles.set(root + ".evolution_disabled", null);
        }
        profiles.set(root + ".class", id);
        saveProfiles();
        Bukkit.getPluginManager().callEvent(new CharacterChangedEvent(
                uuid, CharacterChangedEvent.ChangeType.CLASS, previousClass, id));
        return true;
    }

    @Override public List<CharacterOption> getRaceCatalog() {
        return catalogSnapshot(races, true);
    }

    @Override public List<CharacterOption> getClassCatalog() {
        return catalogSnapshot(classes, false);
    }

    @Override public Optional<CharacterOption> findRace(String raceId) {
        return findCatalogEntry(races, raceId, true);
    }

    @Override public Optional<CharacterOption> findClass(String classId) {
        return findCatalogEntry(classes, classId, false);
    }

    private List<CharacterOption> catalogSnapshot(Map<String, ConfigurationSection> catalog, boolean race) {
        return catalog.values().stream()
                .map(section -> toCharacterOption(section, race))
                .toList();
    }

    private Optional<CharacterOption> findCatalogEntry(
            Map<String, ConfigurationSection> catalog, String rawId, boolean race) {
        if (rawId == null || rawId.isBlank()) return Optional.empty();
        ConfigurationSection section = catalog.get(normalize(rawId));
        return section == null ? Optional.empty() : Optional.of(toCharacterOption(section, race));
    }

    private CharacterOption toCharacterOption(ConfigurationSection section, boolean race) {
        String id = section.getString("id", "");
        String type = race ? "races" : "classes";
        String visualKey = section.getString("visual-key", "aetherium:characters/" + type + "/" + id);
        return new CharacterOption(
                id,
                section.getString("name", id),
                section.getString("category", ""),
                section.getString("description", ""),
                section.getString(race ? "bonus" : "active", ""),
                section.getString("passive", ""),
                visualKey
        );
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
        if (type.contains("híbridas")) return executeHybridSkill(player, classId, id);
        if (type.contains("especiales") || type.contains("legendarias")) return executeLegendarySkill(player, classId, id);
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

    /**
     * Las clases híbridas combinan desplazamiento físico y daño arcano.
     * El efecto se ejecuta en el servidor y solo utiliza partículas vanilla.
     */
    private boolean executeHybridSkill(Player player, String classId, String skillId) {
        LivingEntity target = nearestTarget(player, 12);
        if (target == null) return false;
        String stage = skillStage(skillId);
        org.bukkit.Location start = player.getEyeLocation();
        org.bukkit.Location end = target.getLocation().add(0, 1, 0);
        org.bukkit.util.Vector direction = end.toVector().subtract(start.toVector());
        double distance = direction.length();
        if (distance > 0.001) direction.normalize();
        for (double travelled = 0; travelled < distance; travelled += 0.65) {
            org.bukkit.Location point = start.clone().add(direction.clone().multiply(travelled));
            player.getWorld().spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, point, 1, .025, .025, .025, 0);
            player.getWorld().spawnParticle(org.bukkit.Particle.ENCHANT, point, 2, .04, .04, .04, .01);
        }
        double damage = switch (stage) {
            case "guardia" -> 4.0;
            case "contraataque" -> 7.0;
            case "ruptura" -> 10.0;
            case "tecnica_suprema" -> 14.0;
            default -> 5.0;
        };
        target.damage(damage, player);
        target.getWorld().spawnParticle(org.bukkit.Particle.END_ROD, end, stage.equals("tecnica_suprema") ? 48 : 22, .55, .65, .55, .08);
        target.getWorld().spawnParticle(org.bukkit.Particle.CRIT, end, stage.equals("tecnica_suprema") ? 32 : 12, .35, .45, .35, .12);
        target.getWorld().playSound(end, org.bukkit.Sound.ENTITY_EVOKER_CAST_SPELL, .9f, stage.equals("tecnica_suprema") ? .65f : 1.15f);
        if (stage.equals("ruptura") || stage.equals("tecnica_suprema")) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1, true, false, true));
        }
        if (classId.contains("paladin") || classId.contains("guardian") || classId.contains("templario")) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 50, 0, true, false, true));
        } else {
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 35, 0, true, false, true));
        }
        return true;
    }

    /**
     * Las clases especiales/legendarias concentran su técnica en un impacto
     * de área moderado; no caen en el efecto genérico de resistencia.
     */
    private boolean executeLegendarySkill(Player player, String classId, String skillId) {
        LivingEntity target = nearestTarget(player, 20);
        if (target == null) return false;
        String stage = skillStage(skillId);
        int radius = stage.equals("tecnica_suprema") ? 6 : stage.equals("ruptura") ? 4 : 3;
        double damage = switch (stage) {
            case "guardia" -> 4.0;
            case "contraataque" -> 7.0;
            case "ruptura" -> 10.0;
            case "tecnica_suprema" -> 13.0;
            default -> 6.0;
        };
        org.bukkit.Location center = target.getLocation().add(0, 1, 0);
        java.util.Set<UUID> hit = new java.util.HashSet<>();
        hit.add(target.getUniqueId());
        target.damage(damage, player);
        for (org.bukkit.entity.Entity entity : target.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living) || entity instanceof Player || living.equals(player)) continue;
            if (hit.add(living.getUniqueId())) living.damage(damage * .65, player);
        }
        int particles = stage.equals("tecnica_suprema") ? 70 : 36;
        player.getWorld().spawnParticle(org.bukkit.Particle.DRAGON_BREATH, center, particles, radius * .35, .45, radius * .35, .035);
        player.getWorld().spawnParticle(org.bukkit.Particle.TOTEM_OF_UNDYING, center, particles / 2, radius * .3, .5, radius * .3, .08);
        player.getWorld().playSound(center, org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, .55f, stage.equals("tecnica_suprema") ? .75f : 1.15f);
        if (stage.equals("ruptura") || stage.equals("tecnica_suprema")) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60, 0, true, false, true));
        }
        return true;
    }

    private boolean executeMartialSkill(Player player, String classId, String skillId) {
        LivingEntity target = nearestTarget(player, 6.5);
        String id = classId.toLowerCase(Locale.ROOT);
        String stage = skillStage(skillId);
        org.bukkit.Location origin = player.getLocation();
        org.bukkit.util.Vector forward = origin.getDirection().setY(0).normalize();
        if (forward.lengthSquared() < .01) forward = new org.bukkit.util.Vector(0, 0, 1);
        org.bukkit.util.Vector right = new org.bukkit.util.Vector(-forward.getZ(), 0, forward.getX());
        org.bukkit.util.Vector move = forward.clone();
        double lift = .10;
        org.bukkit.Particle trail = org.bukkit.Particle.SWEEP_ATTACK;
        org.bukkit.Particle accent = org.bukkit.Particle.CRIT;
        org.bukkit.Sound sound = org.bukkit.Sound.ENTITY_PLAYER_ATTACK_SWEEP;
        float pitch = 1.0f;
        double damage = 7.0;

        // Cada arquetipo tiene una silueta de movimiento distinta; las técnicas
        // avanzadas amplían esa firma en vez de usar una animación universal.
        if (id.contains("lancero") || id.contains("lanza")) {
            move = forward.clone().multiply(1.35); lift = .04;
            trail = org.bukkit.Particle.CRIT; accent = org.bukkit.Particle.END_ROD;
            sound = org.bukkit.Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK; pitch = 1.45f;
            damage = 8.0;
        } else if (id.contains("monje") || id.contains("luchador") || id.contains("artista_marcial")) {
            move = forward.clone().multiply(.48).add(right.clone().multiply(.12)); lift = .48;
            trail = org.bukkit.Particle.CLOUD; accent = org.bukkit.Particle.CRIT;
            sound = org.bukkit.Sound.ENTITY_PLAYER_ATTACK_STRONG; pitch = .72f;
            damage = 7.0;
        } else if (id.contains("berserker") || id.contains("barbaro") || id.contains("frenetico")) {
            move = forward.clone().multiply(1.0); lift = .22;
            trail = org.bukkit.Particle.FLAME; accent = org.bukkit.Particle.LAVA;
            sound = org.bukkit.Sound.ENTITY_RAVAGER_ATTACK; pitch = .82f;
            damage = 9.0;
        } else if (id.contains("espadachin") || id.contains("duelista") || id.contains("danzacuchillas") || id.contains("samurai")) {
            move = forward.clone().multiply(.72).add(right.clone().multiply(.42)); lift = .08;
            trail = org.bukkit.Particle.SWEEP_ATTACK; accent = org.bukkit.Particle.CRIT;
            sound = org.bukkit.Sound.ENTITY_PLAYER_ATTACK_SWEEP; pitch = 1.55f;
        } else if (id.contains("asesino") || id.contains("sombra") || id.contains("ninja")) {
            move = forward.clone().multiply(.55).add(right.clone().multiply(.92)); lift = .16;
            trail = org.bukkit.Particle.PORTAL; accent = org.bukkit.Particle.SMOKE;
            sound = org.bukkit.Sound.ENTITY_ENDERMAN_TELEPORT; pitch = 1.35f;
            damage = 8.0;
        } else if (id.contains("caballero") || id.contains("paladin") || id.contains("guardian")) {
            move = forward.clone().multiply(.82); lift = .06;
            trail = org.bukkit.Particle.SWEEP_ATTACK; accent = org.bukkit.Particle.TOTEM_OF_UNDYING;
            sound = org.bukkit.Sound.ITEM_SHIELD_BLOCK; pitch = .9f;
        } else if (id.contains("hacha") || id.contains("martillo") || id.contains("coloso")) {
            move = forward.clone().multiply(.62); lift = .14;
            trail = org.bukkit.Particle.BLOCK; accent = org.bukkit.Particle.CRIT;
            sound = org.bukkit.Sound.ENTITY_PLAYER_ATTACK_STRONG; pitch = .58f;
            damage = 9.0;
        }

        animateMartialTrail(player, id, stage, trail, accent, forward);

        if (stage.equals("guardia")) {
            org.bukkit.Location center = origin.clone().add(0, 1, 0);
            for (int point = 0; point < 28; point++) {
                double angle = Math.PI * point / 27.0;
                org.bukkit.Location arc = center.clone().add(Math.cos(angle) * 1.05, Math.sin(angle) * .75, 0);
                arc.setDirection(forward);
                player.getWorld().spawnParticle(accent, origin.clone().add(right.clone().multiply(Math.cos(angle) * 1.0)).add(0, .45 + Math.sin(angle) * .8, 0), 1, 0, 0, 0, 0);
            }
            player.getWorld().playSound(origin, id.contains("caballero") || id.contains("paladin") ? org.bukkit.Sound.ITEM_SHIELD_BLOCK : sound, 1f, .8f);
            player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 70, 1, true, false, true));
            return true;
        }

        if (stage.equals("contraataque")) {
            org.bukkit.util.Vector counter;
            if (id.contains("lancero") || id.contains("lanza")) counter = forward.clone().multiply(-.45).add(right.clone().multiply(.9));
            else if (id.contains("monje") || id.contains("luchador")) counter = forward.clone().multiply(.25).setY(.55);
            else if (id.contains("asesino") || id.contains("sombra") || id.contains("ninja")) counter = right.clone().multiply(-1.15).setY(.12);
            else counter = right.clone().multiply(-.72).add(forward.clone().multiply(.25)).setY(.16);
            player.setVelocity(counter);
            player.getWorld().spawnParticle(trail, origin.clone().add(0, 1, 0), 22, .35, .45, .35, .04);
            player.getWorld().playSound(origin, sound, 1f, pitch + .15f);
            if (target != null) {
                target.damage(damage, player);
                target.getWorld().spawnParticle(accent, target.getLocation().add(0, 1, 0), 18, .35, .45, .35, .12);
            }
            return true;
        }

        if (stage.equals("ruptura") || stage.equals("tecnica_suprema")) {
            if (id.contains("monje") || id.contains("luchador")) {
                move = forward.clone().multiply(stage.equals("ruptura") ? .75 : .95);
                lift = stage.equals("ruptura") ? .62 : .82;
            } else if (id.contains("asesino") || id.contains("sombra") || id.contains("ninja")) {
                move = forward.clone().multiply(.7).add(right.clone().multiply(.8));
                lift = .22;
            } else if (id.contains("espadachin") || id.contains("duelista") || id.contains("samurai")) {
                move = forward.clone().multiply(.55).add(right.clone().multiply(stage.equals("ruptura") ? .9 : 1.25));
                lift = .12;
            } else if (id.contains("lancero") || id.contains("lanza")) {
                move = forward.clone().multiply(stage.equals("ruptura") ? 1.75 : 2.0);
                lift = .08;
            } else {
                move = forward.clone().multiply(stage.equals("ruptura") ? 1.1 : .85);
                lift = stage.equals("ruptura") ? .3 : .18;
            }
            player.setVelocity(move.setY(lift));
            int points = stage.equals("tecnica_suprema") ? 48 : 28;
            double radius = stage.equals("tecnica_suprema") ? 2.2 : 1.15;
            for (int point = 0; point < points; point++) {
                double angle = Math.PI * 2 * point / points;
                org.bukkit.Location mark = origin.clone().add(Math.cos(angle) * radius, .25 + (point % 3) * .12, Math.sin(angle) * radius);
                player.getWorld().spawnParticle(trail, mark, 1, 0, 0, 0, 0);
            }
            player.getWorld().spawnParticle(accent, origin.clone().add(0, 1, 0), stage.equals("tecnica_suprema") ? 40 : 22, .8, .6, .8, .08);
            player.getWorld().playSound(origin, sound, 1f, stage.equals("tecnica_suprema") ? pitch * .72f : pitch);
            double hitDamage = stage.equals("tecnica_suprema") ? damage * 1.8 : damage * 1.35;
            double hitRadius = stage.equals("tecnica_suprema") ? 4.0 : 2.0;
            for (org.bukkit.entity.Entity entity : player.getNearbyEntities(hitRadius, 2.5, hitRadius)) {
                if (entity instanceof LivingEntity victim && !(victim instanceof Player)) {
                    victim.damage(hitDamage, player);
                    if (id.contains("berserker")) victim.setVelocity(victim.getLocation().toVector().subtract(origin.toVector()).normalize().multiply(.85).setY(.28));
                }
            }
            if (stage.equals("tecnica_suprema")) player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 80, 1, true, false, true));
            return true;
        }

        player.setVelocity(move.setY(lift));
        org.bukkit.Location strike = origin.clone().add(forward.clone().multiply(1.0)).add(0, 1, 0);
        if (id.contains("lancero") || id.contains("lanza")) {
            for (int i = 0; i < 7; i++) player.getWorld().spawnParticle(accent, strike.clone().add(forward.clone().multiply(i * .28)), 3, .06, .06, .06, .01);
        } else if (id.contains("monje") || id.contains("luchador")) {
            for (int i = 0; i < 3; i++) player.getWorld().spawnParticle(trail, origin.clone().add(0, .4 + i * .35, 0), 10, .35, .08, .35, .08);
        } else if (id.contains("asesino") || id.contains("sombra") || id.contains("ninja")) {
            player.getWorld().spawnParticle(trail, origin.clone().add(right.clone().multiply(.8)).add(0, 1, 0), 18, .12, .3, .12, .12);
            player.getWorld().spawnParticle(trail, origin.clone().subtract(right.clone().multiply(.8)).add(0, 1, 0), 18, .12, .3, .12, .12);
        } else if (id.contains("hacha") || id.contains("martillo") || id.contains("coloso")) {
            player.getWorld().spawnParticle(org.bukkit.Particle.BLOCK, strike, 18, .35, .2, .35, .12, org.bukkit.Material.STONE.createBlockData());
            player.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, strike, 16, .4, .2, .4, .08);
        } else {
            player.getWorld().spawnParticle(trail, strike, 20, .35, .3, .35, .03);
        }
        player.getWorld().playSound(origin, sound, 1f, pitch);
        if (target != null) {
            target.damage(damage, player);
            target.getWorld().spawnParticle(accent, target.getLocation().add(0, 1, 0), 14, .35, .45, .35, .1);
        }
        return true;
    }

    // Animaciones cortas y acotadas: se ejecutan en el hilo principal y se cancelan solas.
    // No cambian bloques ni modelos; conservan la estética cúbica y las partículas vanilla.
    private void animateMartialTrail(Player player, String style, String stage,
                                     org.bukkit.Particle main, org.bukkit.Particle accent,
                                     org.bukkit.util.Vector facing) {
        UUID playerId = player.getUniqueId();
        org.bukkit.util.Vector direction = facing.clone().setY(0).normalize();
        if (direction.lengthSquared() < .01) direction = new org.bukkit.util.Vector(0, 0, 1);
        final org.bukkit.util.Vector forward = direction;
        new org.bukkit.scheduler.BukkitRunnable() {
            private int frame = 0;
            @Override public void run() {
                Player caster = Bukkit.getPlayer(playerId);
                if (caster == null || !caster.isOnline() || frame >= 6) { cancel(); return; }
                org.bukkit.Location base = caster.getLocation().add(0, .9, 0);
                org.bukkit.util.Vector right = new org.bukkit.util.Vector(-forward.getZ(), 0, forward.getX());
                double phase = frame * .42;
                if (style.contains("lancero") || style.contains("lanza")) {
                    for (int point = 0; point < 7; point++) {
                        org.bukkit.Location mark = base.clone().add(forward.clone().multiply(point * .32 + phase * .35));
                        caster.getWorld().spawnParticle(accent, mark, 2, .035, .035, .035, .01);
                    }
                } else if (style.contains("monje") || style.contains("luchador")) {
                    for (int point = 0; point < 10; point++) {
                        double angle = Math.PI * 2 * point / 10.0 + phase;
                        caster.getWorld().spawnParticle(main, base.clone().add(Math.cos(angle) * .48, Math.sin(angle) * .65, Math.sin(angle) * .48), 1, .02, .02, .02, .01);
                    }
                } else if (style.contains("asesino") || style.contains("sombra") || style.contains("ninja")) {
                    for (int side = -1; side <= 1; side += 2) {
                        org.bukkit.Location echo = base.clone().add(right.clone().multiply(side * (.35 + frame * .09)));
                        caster.getWorld().spawnParticle(main, echo, 5, .09, .28, .09, .05);
                        caster.getWorld().spawnParticle(accent, echo, 2, .05, .16, .05, .02);
                    }
                } else if (style.contains("hacha") || style.contains("martillo") || style.contains("coloso")) {
                    for (int point = 0; point < 8; point++) {
                        double angle = Math.PI * 2 * point / 8.0 + phase;
                        org.bukkit.Location debris = base.clone().add(Math.cos(angle) * (.35 + frame * .08), -.35 + (point % 3) * .16, Math.sin(angle) * (.35 + frame * .08));
                        caster.getWorld().spawnParticle(org.bukkit.Particle.BLOCK, debris, 2, .04, .08, .04, .03, org.bukkit.Material.STONE.createBlockData());
                    }
                } else if (style.contains("berserker") || style.contains("barbaro")) {
                    caster.getWorld().spawnParticle(org.bukkit.Particle.FLAME, base, 5, .42, .45, .42, .025);
                    caster.getWorld().spawnParticle(org.bukkit.Particle.LAVA, base.clone().add(0, -.35, 0), 1, .3, .1, .3, 0);
                } else {
                    for (int point = 0; point < 12; point++) {
                        double angle = Math.PI * point / 11.0 + phase;
                        org.bukkit.Location arc = base.clone().add(right.clone().multiply(Math.cos(angle) * 1.05)).add(0, Math.sin(angle) * .72, 0);
                        caster.getWorld().spawnParticle(main, arc, 1, .015, .015, .015, 0);
                    }
                }
                frame++;
            }
        }.runTaskTimer(this, 1L, 1L);
    }

    private void animateMagicSignature(Player caster, org.bukkit.Location impact, String school,
                                       org.bukkit.Particle primary, org.bukkit.Particle accent, String stage) {
        final org.bukkit.Location center = impact.clone();
        final org.bukkit.World world = center.getWorld();
        if (world == null) return;
        final int duration = stage.equals("cataclismo") ? 10 : 7;
        new org.bukkit.scheduler.BukkitRunnable() {
            private int frame = 0;
            @Override public void run() {
                if (frame >= duration) { cancel(); return; }
                double phase = frame * .48;
                double scale = 1.0 + frame * .055;
                if (school.equals("fuego")) {
                    for (int p = 0; p < 12; p++) {
                        double angle = Math.PI * 2 * p / 12.0 + phase;
                        double y = .15 + frame * .12 + (p % 3) * .12;
                        world.spawnParticle(primary, center.clone().add(Math.cos(angle) * scale * .65, y, Math.sin(angle) * scale * .65), 1, .02, .03, .02, .01);
                    }
                } else if (school.equals("viento")) {
                    for (int p = 0; p < 14; p++) {
                        double angle = Math.PI * 2 * p / 14.0 + phase;
                        world.spawnParticle(accent, center.clone().add(Math.cos(angle) * (.25 + frame * .13), .1 + p * .035, Math.sin(angle) * (.25 + frame * .13)), 1, 0, 0, 0, 0);
                    }
                } else if (school.equals("hielo")) {
                    for (int arm = 0; arm < 6; arm++) {
                        double angle = Math.PI * arm / 3.0 + phase * .18;
                        world.spawnParticle(primary, center.clone().add(Math.cos(angle) * scale, .12 + (arm % 2) * .16, Math.sin(angle) * scale), 2, .02, .02, .02, 0);
                    }
                } else if (school.equals("agua")) {
                    for (int p = 0; p < 16; p++) {
                        double angle = Math.PI * 2 * p / 16.0 + phase;
                        double radius = .35 + (p % 4) * .16;
                        world.spawnParticle(accent, center.clone().add(Math.cos(angle) * radius, .1 + (p % 5) * .13, Math.sin(angle) * radius), 1, .025, .025, .025, .01);
                    }
                } else if (school.equals("rayo")) {
                    for (int p = 0; p < 8; p++) {
                        double angle = Math.PI * p / 4.0;
                        org.bukkit.Location spark = center.clone().add(Math.cos(angle) * (frame % 2 == 0 ? .8 : .45), .2 + ((p + frame) % 3) * .22, Math.sin(angle) * (frame % 2 == 0 ? .8 : .45));
                        world.spawnParticle(primary, spark, 2, .06, .08, .06, .04);
                    }
                } else if (school.equals("tierra")) {
                    for (int p = 0; p < 8; p++) {
                        double angle = Math.PI * 2 * p / 8.0;
                        org.bukkit.Location shard = center.clone().add(Math.cos(angle) * .9, -.25 + frame * .07, Math.sin(angle) * .9);
                        world.spawnParticle(primary, shard, 2, .07, .12, .07, .05, org.bukkit.Material.STONE.createBlockData());
                    }
                } else if (school.equals("abismo")) {
                    for (int p = 0; p < 18; p++) {
                        double angle = Math.PI * 2 * p / 18.0 - phase;
                        double radius = .25 + ((p + frame) % 5) * .16;
                        world.spawnParticle(primary, center.clone().add(Math.cos(angle) * radius, .12 + (p % 3) * .2, Math.sin(angle) * radius), 1, .015, .025, .015, .01);
                    }
                } else if (school.equals("luz")) {
                    for (int p = 0; p < 10; p++) {
                        double angle = Math.PI * 2 * p / 10.0;
                        world.spawnParticle(accent, center.clone().add(Math.cos(angle) * .75, .15 + frame * .12, Math.sin(angle) * .75), 1, .02, .02, .02, .01);
                    }
                } else if (school.equals("tiempo")) {
                    for (int p = 0; p < 20; p++) {
                        double angle = Math.PI * 2 * p / 20.0 + phase;
                        double radius = .35 + (p % 3) * .25;
                        world.spawnParticle(primary, center.clone().add(Math.cos(angle) * radius, .2 + (p % 4) * .14, Math.sin(angle) * radius), 1, 0, 0, 0, 0);
                    }
                } else if (school.equals("ilusion")) {
                    for (int side = -1; side <= 1; side += 2) {
                        org.bukkit.Location echo = center.clone().add(side * (.55 + frame * .06), .15, 0);
                        world.spawnParticle(primary, echo, 7, .12, .3, .12, .04);
                        world.spawnParticle(accent, echo, 3, .08, .2, .08, .03);
                    }
                } else {
                    for (int p = 0; p < 12; p++) {
                        double angle = Math.PI * 2 * p / 12.0 + phase;
                        world.spawnParticle(accent, center.clone().add(Math.cos(angle) * .7, .2 + (p % 4) * .13, Math.sin(angle) * .7), 1, .02, .02, .02, .01);
                    }
                }
                frame++;
            }
        }.runTaskTimer(this, 1L, 1L);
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
        LivingEntity target = nearestTarget(player, 16);
        if (target == null) return false;
        String id = classId.toLowerCase(Locale.ROOT);
        String stage = skillStage(skillId);
        org.bukkit.Location start = player.getEyeLocation();
        org.bukkit.Location caster = player.getLocation();
        org.bukkit.Location impact = target.getLocation().add(0, 1, 0);
        org.bukkit.util.Vector direction = target.getEyeLocation().toVector().subtract(start.toVector()).normalize();
        org.bukkit.Particle primary = org.bukkit.Particle.ENCHANT;
        org.bukkit.Particle accent = org.bukkit.Particle.END_ROD;
        org.bukkit.Sound sound = org.bukkit.Sound.ENTITY_EVOKER_CAST_SPELL;
        PotionEffectType debuff = PotionEffectType.WEAKNESS;
        String school = "arcana";

        if (id.contains("piro") || id.contains("fuego") || id.contains("llama")) {
            school = "fuego"; primary = org.bukkit.Particle.FLAME; accent = org.bukkit.Particle.SOUL_FIRE_FLAME;
            sound = org.bukkit.Sound.ENTITY_BLAZE_SHOOT; debuff = PotionEffectType.WEAKNESS;
        } else if (id.contains("aero") || id.contains("viento") || id.contains("vendaval")) {
            school = "viento"; primary = org.bukkit.Particle.CLOUD; accent = org.bukkit.Particle.SWEEP_ATTACK;
            sound = org.bukkit.Sound.ENTITY_PHANTOM_FLAP; debuff = PotionEffectType.LEVITATION;
        } else if (id.contains("crio") || id.contains("hielo") || id.contains("escarcha")) {
            school = "hielo"; primary = org.bukkit.Particle.SNOWFLAKE; accent = org.bukkit.Particle.END_ROD;
            sound = org.bukkit.Sound.BLOCK_GLASS_BREAK; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("hidro") || id.contains("agua") || id.contains("marea")) {
            school = "agua"; primary = org.bukkit.Particle.SPLASH; accent = org.bukkit.Particle.BUBBLE;
            sound = org.bukkit.Sound.ITEM_TRIDENT_RIPTIDE_1; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("electro") || id.contains("rayo") || id.contains("trueno")) {
            school = "rayo"; primary = org.bukkit.Particle.ELECTRIC_SPARK; accent = org.bukkit.Particle.CRIT;
            sound = org.bukkit.Sound.ENTITY_LIGHTNING_BOLT_THUNDER; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("geo") || id.contains("tierra") || id.contains("roca")) {
            school = "tierra"; primary = org.bukkit.Particle.BLOCK; accent = org.bukkit.Particle.CLOUD;
            sound = org.bukkit.Sound.BLOCK_STONE_BREAK; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("nigro") || id.contains("brujo") || id.contains("oscuro") || id.contains("vacio")) {
            school = "abismo"; primary = org.bukkit.Particle.SOUL_FIRE_FLAME; accent = org.bukkit.Particle.DRAGON_BREATH;
            sound = org.bukkit.Sound.ENTITY_WITHER_SHOOT; debuff = PotionEffectType.WITHER;
        } else if (id.contains("luz") || id.contains("sagrado") || id.contains("solar")) {
            school = "luz"; primary = org.bukkit.Particle.END_ROD; accent = org.bukkit.Particle.TOTEM_OF_UNDYING;
            sound = org.bukkit.Sound.BLOCK_BEACON_ACTIVATE; debuff = PotionEffectType.GLOWING;
        } else if (id.contains("crono") || id.contains("tiempo")) {
            school = "tiempo"; primary = org.bukkit.Particle.REVERSE_PORTAL; accent = org.bukkit.Particle.ENCHANT;
            sound = org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_RESONATE; debuff = PotionEffectType.SLOWNESS;
        } else if (id.contains("ilusion") || id.contains("espejo")) {
            school = "ilusion"; primary = org.bukkit.Particle.WITCH; accent = org.bukkit.Particle.PORTAL;
            sound = org.bukkit.Sound.ENTITY_ILLUSIONER_CAST_SPELL; debuff = PotionEffectType.BLINDNESS;
        } else if (id.contains("elementalista")) {
            school = "elemental";
            if (stage.equals("proyectil")) { primary = org.bukkit.Particle.FLAME; accent = org.bukkit.Particle.SOUL_FIRE_FLAME; }
            else if (stage.equals("canalizacion")) { primary = org.bukkit.Particle.SNOWFLAKE; accent = org.bukkit.Particle.END_ROD; }
            else if (stage.equals("explosion")) { primary = org.bukkit.Particle.SPLASH; accent = org.bukkit.Particle.BUBBLE; }
            else if (stage.equals("dominio")) { primary = org.bukkit.Particle.ELECTRIC_SPARK; accent = org.bukkit.Particle.ENCHANT; }
            else { primary = org.bukkit.Particle.DRAGON_BREATH; accent = org.bukkit.Particle.TOTEM_OF_UNDYING; }
        }

        // Trazado del hechizo: cada escuela dibuja una geometría reconocible.
        for (double t = 0; t <= 1.0; t += .045) {
            org.bukkit.Location point = start.clone().add(direction.clone().multiply(t * start.distance(target.getEyeLocation())));
            player.getWorld().spawnParticle(primary, point, 2, .035, .035, .035, .008);
            if (school.equals("rayo") && ((int)(t * 100) % 3 == 0)) {
                player.getWorld().spawnParticle(accent, point, 3, .12, .12, .12, .04);
            }
        }

        int stagePower = switch (stage) {
            case "cataclismo" -> 5;
            case "dominio" -> 4;
            case "explosion" -> 3;
            case "canalizacion" -> 2;
            default -> 1;
        };
        if (school.equals("fuego")) {
            for (int ring = 0; ring < stagePower + 1; ring++) {
                double radius = .35 + ring * .28;
                for (int p = 0; p < 22; p++) {
                    double angle = Math.PI * 2 * p / 22.0 + ring * .35;
                    org.bukkit.Location flame = caster.clone().add(Math.cos(angle) * radius, .25 + ring * .16, Math.sin(angle) * radius);
                    player.getWorld().spawnParticle(primary, flame, 2, .03, .08, .03, .01);
                }
            }
        } else if (school.equals("viento")) {
            for (int h = 0; h < 5; h++) for (int p = 0; p < 18; p++) {
                double angle = Math.PI * 2 * p / 18.0 + h * .55;
                double radius = .35 + h * .22;
                player.getWorld().spawnParticle(accent, caster.clone().add(Math.cos(angle) * radius, h * .35, Math.sin(angle) * radius), 1, 0, 0, 0, 0);
            }
        } else if (school.equals("hielo")) {
            for (int arm = 0; arm < 6; arm++) {
                double angle = Math.PI * arm / 3.0;
                for (int p = 1; p <= 5; p++) {
                    double radius = p * .28;
                    player.getWorld().spawnParticle(primary, caster.clone().add(Math.cos(angle) * radius, .7 + p * .08, Math.sin(angle) * radius), 2, .025, .025, .025, 0);
                }
            }
        } else if (school.equals("agua")) {
            for (int ring = 0; ring < 3; ring++) for (int p = 0; p < 28; p++) {
                double angle = Math.PI * 2 * p / 28.0 + ring * .45;
                double radius = .45 + ring * .32;
                player.getWorld().spawnParticle(accent, caster.clone().add(Math.cos(angle) * radius, .25 + ring * .42, Math.sin(angle) * radius), 2, .04, .04, .04, .02);
            }
        } else if (school.equals("rayo")) {
            for (int branch = 0; branch < 8; branch++) {
                org.bukkit.util.Vector side = new org.bukkit.util.Vector(Math.cos(branch * Math.PI / 4), 0, Math.sin(branch * Math.PI / 4));
                for (int p = 1; p <= 5; p++) player.getWorld().spawnParticle(primary, caster.clone().add(side.clone().multiply(p * .24)).add(0, .3 + (p % 2) * .22, 0), 2, .04, .08, .04, .03);
            }
        } else if (school.equals("tierra")) {
            for (int pillar = 0; pillar < 8; pillar++) {
                double angle = Math.PI * 2 * pillar / 8.0;
                org.bukkit.Location base = caster.clone().add(Math.cos(angle) * 1.15, .1, Math.sin(angle) * 1.15);
                player.getWorld().spawnParticle(primary, base, 14, .18, .55, .18, .12, org.bukkit.Material.STONE.createBlockData());
                player.getWorld().spawnParticle(accent, base, 8, .22, .1, .22, .04);
            }
        } else if (school.equals("abismo")) {
            for (int ring = 0; ring < 3; ring++) for (int p = 0; p < 36; p++) {
                double angle = Math.PI * 2 * p / 36.0;
                double radius = .55 + ring * .38;
                player.getWorld().spawnParticle(primary, caster.clone().add(Math.cos(angle) * radius, .15 + ring * .45, Math.sin(angle) * radius), 2, .02, .06, .02, .01);
            }
        } else if (school.equals("luz")) {
            for (int ray = 0; ray < 12; ray++) {
                double angle = Math.PI * 2 * ray / 12.0;
                for (int p = 1; p <= 4; p++) player.getWorld().spawnParticle(accent, caster.clone().add(Math.cos(angle) * p * .25, p * .42, Math.sin(angle) * p * .25), 2, .02, .02, .02, .01);
            }
        } else if (school.equals("tiempo")) {
            for (int ring = 0; ring < 3; ring++) for (int p = 0; p < 40; p++) {
                double angle = Math.PI * 2 * p / 40.0 + ring * .7;
                double radius = .45 + ring * .35;
                player.getWorld().spawnParticle(primary, caster.clone().add(Math.cos(angle) * radius, .25 + ring * .48, Math.sin(angle) * radius), 1, 0, 0, 0, 0);
            }
        } else if (school.equals("ilusion")) {
            for (int ghost = 0; ghost < 4; ghost++) {
                double angle = Math.PI * 2 * ghost / 4.0;
                org.bukkit.Location echo = caster.clone().add(Math.cos(angle) * 1.05, .2, Math.sin(angle) * 1.05);
                player.getWorld().spawnParticle(primary, echo, 18, .18, .5, .18, .08);
                player.getWorld().spawnParticle(accent, echo, 8, .08, .35, .08, .08);
            }
        } else {
            for (int ring = 0; ring < 3; ring++) for (int p = 0; p < 32; p++) {
                double angle = Math.PI * 2 * p / 32.0 + ring * .3;
                player.getWorld().spawnParticle(accent, caster.clone().add(Math.cos(angle) * (.45 + ring * .35), .25 + ring * .4, Math.sin(angle) * (.45 + ring * .35)), 1, 0, 0, 0, 0);
            }
        }

        int count = switch (stage) {
            case "cataclismo" -> 120;
            case "dominio" -> 84;
            case "explosion" -> 68;
            case "canalizacion" -> 48;
            default -> 28;
        };
        double spread = switch (stage) {
            case "cataclismo" -> 1.5;
            case "dominio" -> 1.15;
            case "explosion" -> .95;
            case "canalizacion" -> .7;
            default -> .42;
        };
        player.getWorld().spawnParticle(primary, impact, count, spread, spread, spread, .10);
        player.getWorld().spawnParticle(accent, impact, Math.max(16, count / 2), spread * .7, spread * .8, spread * .7, .06);
        player.getWorld().playSound(impact, sound, 1f, stage.equals("cataclismo") ? .62f : 1.05f);

        double damage = switch (stage) {
            case "cataclismo" -> 18;
            case "dominio" -> 11;
            case "explosion" -> 13;
            case "canalizacion" -> 9;
            default -> 7;
        };
        if (stage.equals("explosion") || stage.equals("dominio") || stage.equals("cataclismo")) {
            double radius = stage.equals("cataclismo") ? 6.0 : stage.equals("dominio") ? 4.2 : 3.2;
            for (org.bukkit.entity.Entity entity : target.getNearbyEntities(radius, radius, radius)) {
                if (entity instanceof LivingEntity victim && !(victim instanceof Player)) victim.damage(damage * .65, player);
            }
        }
        target.damage(damage, player);
        if (debuff == PotionEffectType.WITHER) target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 80, 0, true, true, true));
        else if (debuff == PotionEffectType.GLOWING) target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 120, 0, true, true, true));
        else if (debuff == PotionEffectType.BLINDNESS) target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0, true, true, true));
        else if (debuff == PotionEffectType.LEVITATION) target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 35, 0, true, true, true));
        else target.addPotionEffect(new PotionEffect(debuff, 70, stage.equals("cataclismo") ? 1 : 0, true, true, true));
        if (stage.equals("cataclismo")) {
            player.getWorld().spawnParticle(org.bukkit.Particle.FLASH, impact, 1, 0, 0, 0, 0);
            player.getWorld().playSound(impact, org.bukkit.Sound.ENTITY_GENERIC_EXPLODE, .8f, .65f);
        }
        animateMagicSignature(player, impact, school, primary, accent, stage);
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


    private boolean onRankCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("info")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Uso: /aerank info <jugador> o /aerank set <jugador> <rango>");
                return true;
            }
            sender.sendMessage("§6Tu rango de aventurero: §e" + ranks.rankOf(player.getUniqueId()));
            return true;
        }
        if (args[0].equalsIgnoreCase("set") && args.length == 3) {
            if (!sender.hasPermission("aetherium.characters.rank.admin")) {
                sender.sendMessage("§cNo tienes permiso.");
                return true;
            }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            try {
                AdventurerRank rank = AdventurerRank.parse(args[2]);
                ranks.set(target.getUniqueId(), rank);
                Player onlineTarget = target.getPlayer();
                if (onlineTarget != null && profileService != null) profileService.send(onlineTarget);
                sender.sendMessage("§aRango de " + args[1] + " actualizado a §e" + rank.name() + "§a.");
            } catch (IllegalArgumentException ex) {
                sender.sendMessage("§c" + ex.getMessage());
            }
            return true;
        }
        sender.sendMessage("§eUso: /aerank info | /aerank set <jugador> <F..MITICO>");
        return true;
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


    /** Authoritative character data exposed to the embedded Skill-Forge engines. */
    public String characterField(UUID uuid, String field) {
        String root = "players." + uuid;
        String key = field == null ? "" : field.toLowerCase(Locale.ROOT);
        return switch (key) {
            case "class" -> profiles.getString(root + ".class", "");
            case "race" -> profiles.getString(root + ".race", "");
            case "evolution" -> {
                if (profiles.getBoolean(root + ".evolution_disabled", false)) yield "";
                String selected = profiles.getString(root + ".evolution", "");
                if (!selected.isBlank()) yield selected;
                String classId = profiles.getString(root + ".class", "");
                yield Set.of("arquero_elemental", "exorcista", "berserker_runico", "invocador_celestial").contains(classId)
                        ? classId : "";
            }
            case "role" -> profiles.getString(root + ".role", inferredRole(profiles.getString(root + ".class", "")));
            default -> profiles.getString(root + "." + key, "");
        };
    }

    public int characterLevel(UUID uuid) {
        return Math.max(1, Math.min(100, profiles.getInt("players." + uuid + ".class_level", 1)));
    }

    public int characterAttribute(UUID uuid, String attribute) {
        String root = "players." + uuid + ".attributes.";
        String key = attribute == null ? "" : attribute.toLowerCase(Locale.ROOT);
        int configured = profiles.getInt(root + key, -1);
        if (configured >= 0) return Math.min(100, configured);
        String raceId = profiles.getString("players." + uuid + ".race", "");
        ConfigurationSection race = races.get(raceId);
        String bonus = race == null ? "" : race.getString("bonus", "");
        return switch (key) {
            case "vitality" -> bonus.equals("vitalidad") ? 10 : 0;
            case "agility" -> bonus.equals("agilidad") ? 10 : 0;
            case "intellect", "spirit" -> bonus.equals("afinidad_magica") ? 10 : 0;
            case "defense", "resilience" -> bonus.equals("resistencia") ? 10 : 0;
            case "precision", "luck" -> bonus.equals("percepcion") ? 10 : 0;
            default -> 0;
        };
    }

    public boolean validateClassWeapon(Player player) {
        return player != null && player.isOnline()
                && classes.containsKey(characterField(player.getUniqueId(), "class"));
    }

    public boolean permittedEffect(Player attacker, LivingEntity target) {
        return validSkillTarget(attacker, target);
    }

    public boolean dealSkillDamage(Player attacker, LivingEntity target, double damage) {
        if (!validSkillTarget(attacker, target)) return false;
        target.damage(Math.max(0.1, Math.min(20.0, damage)), attacker);
        return true;
    }

    private boolean validSkillTarget(Player attacker, LivingEntity target) {
        if (attacker == null || target == null || !attacker.isOnline() || attacker.equals(target)
                || target.isDead() || target.isInvulnerable()) return false;
        if (target.hasMetadata("NPC") || target.hasMetadata("CitizensNPC") || target.hasMetadata("protected")) return false;
        if (target instanceof org.bukkit.entity.ArmorStand || target instanceof org.bukkit.entity.Villager
                || target instanceof org.bukkit.entity.WanderingTrader || target instanceof org.bukkit.entity.Tameable
                || target instanceof org.bukkit.entity.AbstractHorse) return false;
        if (target instanceof Player other) {
            if (!attacker.getWorld().getPVP() || other.getGameMode() == org.bukkit.GameMode.CREATIVE
                    || other.getGameMode() == org.bukkit.GameMode.SPECTATOR) return false;
            org.bukkit.scoreboard.Team own = attacker.getScoreboard().getEntryTeam(attacker.getName());
            org.bukkit.scoreboard.Team theirs = other.getScoreboard().getEntryTeam(other.getName());
            if (own != null && theirs != null && own.getName().equals(theirs.getName())) return false;
        }
        return true;
    }

    private String inferredRole(String classId) {
        if (Set.of("caballero", "guardia", "guardia_real", "guardia_de_hierro", "protector", "paladin",
                "maestro_de_escudo", "hoplita", "guardian_espectral", "guardian_del_santuario",
                "guardian_de_los_mundos", "caballero_juramentado").contains(classId)) return "tanque";
        if (Set.of("clerigo", "sanador", "sacerdote", "oraculo", "bendecidor", "luminar",
                "cantor_sagrado", "medico_de_campana").contains(classId)) return "sanador";
        if (Set.of("arquero", "ballestero", "cazador", "explorador", "francotirador", "rastreador",
                "trampero", "tirador_de_elite", "arquero_de_guerra").contains(classId)) return "arquero";
        if (Set.of("asesino", "picaro", "ninja", "sombra", "saboteador", "espia", "danzacuchillas",
                "acechador", "caminante_de_sombras").contains(classId)) return "asesino";
        if (Set.of("lancero", "lanzahechizos", "hoplita").contains(classId)) return "lancero";
        if (Set.of("monje", "luchador", "puno_de_acero", "maestro_de_chakras", "luchador_de_arena").contains(classId)) return "monje";
        return classId.isBlank() ? "" : "dano";
    }

    public boolean canChooseEvolution(UUID uuid, String evolutionId) {
        String id = normalize(evolutionId);
        File evolutionFile = new File(getDataFolder(), "evolutions.yml");
        if (!evolutionFile.isFile()) return false;
        YamlConfiguration evolutionCatalog = YamlConfiguration.loadConfiguration(evolutionFile);
        if (evolutionCatalog.getConfigurationSection("skills." + id) == null) return false;
        String baseClass = evolutionCatalog.getString("skills." + id + ".base-class", "");
        if (baseClass.isBlank()) baseClass = com.aetherium.skills.EvolutionClassMap.baseClass(id);
        String currentClass = profiles.getString("players." + uuid + ".class", "");
        return !baseClass.isBlank() && baseClass.equals(currentClass);
    }

    public boolean setCharacterEvolution(UUID uuid, String evolutionId) {
        String id = normalize(evolutionId);
        if (!canChooseEvolution(uuid, id)) return false;
        profiles.set("players." + uuid + ".evolution", id);
        profiles.set("players." + uuid + ".evolution_disabled", false);
        saveProfiles();
        return true;
    }

    public boolean clearCharacterEvolution(UUID uuid) {
        profiles.set("players." + uuid + ".evolution", null);
        profiles.set("players." + uuid + ".evolution_disabled", true);
        saveProfiles();
        return true;
    }

    private String display(Map<String, ConfigurationSection> map, String id) {
        ConfigurationSection section = map.get(id);
        return section == null ? id : section.getString("name", id);
    }
}
