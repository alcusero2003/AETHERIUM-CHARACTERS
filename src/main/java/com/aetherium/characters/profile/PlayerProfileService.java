package com.aetherium.characters.profile;

import com.aetherium.characters.api.CharacterOption;
import com.aetherium.characters.api.AdventurerRankProvider;
import com.aetherium.characters.api.CharacterProfile;
import com.aetherium.characters.api.CharactersProvider;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Extended profile publisher. Race/class come from the authoritative CHARACTERS API,
 * while AC balance comes from AETHERIUM-ECONOMY-AC. The client is read-only.
 */
public final class PlayerProfileService implements Listener, CommandExecutor {
    public static final String PROFILE = "aetherium:player_profile";
    public static final String REQUEST = "aetherium:player_profile_request";
    private static final int VERSION = 2;
    private static final List<String> PACTS = List.of("DEIDAD", "DEMONIO", "OLVIDADO", "CONSTELACION",
            "ESPIRITU", "BESTIA_MITICA", "BESTIA_LEGENDARIA");
    private static final List<String> TITLES = List.of("NOBLE", "MILITAR", "LOGRO");
    private static final String ADMIN = "aetherium.characters.admin";

    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final java.util.Map<UUID, Long> lastRequest = new java.util.HashMap<>();
    private final AtomicBoolean economyWarningLogged = new AtomicBoolean();

    public PlayerProfileService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "profile-extra.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    public void register() {
        var messenger = plugin.getServer().getMessenger();
        messenger.registerOutgoingPluginChannel(plugin, PROFILE);
        messenger.registerIncomingPluginChannel(plugin, REQUEST, (channel, player, message) -> {
            long now = System.currentTimeMillis();
            Long before = lastRequest.put(player.getUniqueId(), now);
            if (before == null || now - before > 500) send(player);
        });
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        var command = plugin.getCommand("aeperfil");
        if (command != null) command.setExecutor(this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        lastRequest.remove(player.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) send(player);
        }, 60L);
    }

    private String path(UUID id, String key) {
        return id + "." + key;
    }

    /** Snapshot character/profile data on the server thread, query SQLite asynchronously, then send. */
    public void send(Player player) {
        UUID id = player.getUniqueId();
        CharacterSnapshot character = readCharacter(id);
        ProfileSnapshot snapshot = new ProfileSnapshot(
                character.race(),
                character.playerClass(),
                data.getString(path(id, "pact.type"), ""),
                data.getString(path(id, "pact.name"), ""),
                readOfficialRank(id),
                data.getString(path(id, "faction"), ""),
                data.getString(path(id, "guild"), ""),
                List.copyOf(data.getStringList(path(id, "titles")))
        );

        Object economyService = findEconomyService();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            BalanceSnapshot balance = readEconomyBalance(economyService, id);
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) sendSnapshot(player, snapshot, balance);
            });
        });
    }

    /** The adventurer rank is owned only by CHARACTERS' authoritative rank provider. */
    private String readOfficialRank(UUID playerId) {
        AdventurerRankProvider provider = Bukkit.getServicesManager().load(AdventurerRankProvider.class);
        return provider == null ? "" : safe(provider.rankOf(playerId));
    }

    private CharacterSnapshot readCharacter(UUID playerId) {
        CharactersProvider provider = plugin instanceof CharactersProvider characters
                ? characters : Bukkit.getServicesManager().load(CharactersProvider.class);
        if (provider == null) return CharacterSnapshot.empty();
        CharacterProfile profile = provider.getProfile(playerId).orElse(null);
        if (profile == null) return CharacterSnapshot.empty();

        String raceId = safe(profile.raceId());
        String classId = safe(profile.classId());
        String raceName = provider.findRace(raceId)
                .map(CharacterOption::name).orElse(raceId);
        String className = provider.findClass(classId)
                .map(CharacterOption::name).orElse(classId);
        return new CharacterSnapshot(raceName, className);
    }

    /** Resolve the plugin/service on the server thread; only the SQLite read runs asynchronously. */
    private Object findEconomyService() {
        Plugin economyPlugin = Bukkit.getPluginManager().getPlugin("AetheriumEconomy");
        if (economyPlugin == null || !economyPlugin.isEnabled()) return null;
        try {
            return economyPlugin.getClass().getMethod("economy").invoke(economyPlugin);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (economyWarningLogged.compareAndSet(false, true)) {
                plugin.getLogger().warning("No se pudo conectar con la API de Economy AC: "
                        + exception.getMessage());
            }
            return null;
        }
    }

    private BalanceSnapshot readEconomyBalance(Object service, UUID playerId) {
        if (service == null) return BalanceSnapshot.unavailable();
        try {
            Method getBalance = service.getClass().getMethod("getBalance", UUID.class);
            Object result = getBalance.invoke(service, playerId);
            if (!(result instanceof Number amount)) return BalanceSnapshot.unavailable();
            return new BalanceSnapshot(true, amount.longValue());
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (economyWarningLogged.compareAndSet(false, true)) {
                Throwable cause = exception instanceof InvocationTargetException invocation
                        && invocation.getCause() != null ? invocation.getCause() : exception;
                plugin.getLogger().warning("No se pudo consultar el saldo oficial de Economy AC: "
                        + cause.getMessage());
            }
            return BalanceSnapshot.unavailable();
        }
    }

    private void sendSnapshot(Player player, ProfileSnapshot profile, BalanceSnapshot balance) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(VERSION);
            out.writeUTF(profile.race());
            out.writeUTF(profile.playerClass());
            out.writeUTF(profile.pactType());
            out.writeUTF(profile.pactName());
            out.writeUTF(profile.rank());
            out.writeUTF(profile.faction());
            out.writeUTF(profile.guild());
            out.writeBoolean(balance.available());
            out.writeLong(balance.amount());
            int count = Math.min(profile.titles().size(), 12);
            out.writeByte(count);
            for (int i = 0; i < count; i++) {
                String[] parts = profile.titles().get(i).split("\\|", 2);
                out.writeUTF(parts[0]);
                out.writeUTF(parts.length > 1 ? parts[1] : "");
            }
            player.sendPluginMessage(plugin, PROFILE, bytes.toByteArray());
        } catch (IOException ignored) {
            // A memory buffer does not fail.
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException exception) {
            plugin.getLogger().warning("No se pudo guardar profile-extra.yml: " + exception.getMessage());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 && sender instanceof Player self) {
            summary(sender, self);
            return true;
        }
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage("§cNo tienes permiso.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("§e/aeperfil <jugador> <ver|pacto|titulo|rango|faccion|gremio> ...");
            return true;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null) {
            sender.sendMessage("§cJugador desconocido (debe haber entrado alguna vez).");
            return true;
        }
        UUID id = target.getUniqueId();
        String action = args[1].toLowerCase(Locale.ROOT);
        String text = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)).trim();
        switch (action) {
            case "ver" -> { if (target.getPlayer() != null) summary(sender, target.getPlayer()); }
            case "pacto" -> {
                if (args.length >= 3 && args[2].equalsIgnoreCase("quitar")) {
                    data.set(path(id, "pact"), null);
                } else if (args.length >= 4 && PACTS.contains(args[2].toUpperCase(Locale.ROOT))) {
                    data.set(path(id, "pact.type"), args[2].toUpperCase(Locale.ROOT));
                    data.set(path(id, "pact.name"), String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)));
                } else {
                    sender.sendMessage("§eTipos: " + String.join(", ", PACTS) + " | /aeperfil <j> pacto <tipo> <nombre> | quitar");
                    return true;
                }
            }
            case "titulo" -> {
                List<String> titles = new ArrayList<>(data.getStringList(path(id, "titles")));
                if (args.length >= 4 && args[2].equalsIgnoreCase("quitar")) {
                    String wanted = String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length));
                    titles.removeIf(t -> t.endsWith("|" + wanted));
                } else if (args.length >= 4 && TITLES.contains(args[2].toUpperCase(Locale.ROOT))) {
                    titles.add(args[2].toUpperCase(Locale.ROOT) + "|"
                            + String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)));
                } else {
                    sender.sendMessage("§eTipos: " + String.join(", ", TITLES) + " | /aeperfil <j> titulo <tipo> <texto> | quitar <texto>");
                    return true;
                }
                data.set(path(id, "titles"), titles);
            }
            case "rango" -> {
                sender.sendMessage("§cEl rango de aventurero no se edita desde el perfil.");
                sender.sendMessage("§eUsa /aerank set <jugador> <F..MITICO> para cambiar el rango oficial.");
                return true;
            }
            case "faccion", "gremio" ->
                    data.set(path(id, action), text.equalsIgnoreCase("quitar") ? null : text);
            case "dinero" -> {
                sender.sendMessage("§eEl saldo oficial lo administra AETHERIUM Economy. Usa /saldo.");
                return true;
            }
            default -> {
                sender.sendMessage("§cAcción desconocida.");
                return true;
            }
        }
        save();
        if (target.getPlayer() != null) send(target.getPlayer());
        sender.sendMessage("§aPerfil actualizado.");
        return true;
    }

    private void summary(CommandSender to, Player player) {
        UUID id = player.getUniqueId();
        CharacterSnapshot character = readCharacter(id);
        to.sendMessage("§6Perfil de " + player.getName());
        to.sendMessage("§7Raza: §f" + valueOrDash(character.race())
                + " §7Clase: §f" + valueOrDash(character.playerClass()));
        to.sendMessage("§7Pacto: §f" + data.getString(path(id, "pact.type"), "—")
                + " " + data.getString(path(id, "pact.name"), ""));
        to.sendMessage("§7Rango: §f" + valueOrDash(readOfficialRank(id))
                + " §7Facción: §f" + data.getString(path(id, "faction"), "—")
                + " §7Gremio: §f" + data.getString(path(id, "guild"), "—"));
        to.sendMessage("§7Dinero: §fConsulta /saldo (saldo oficial de Economy AC).");
        to.sendMessage("§7Títulos: §f" + data.getStringList(path(id, "titles")));
    }

    private static String valueOrDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private record CharacterSnapshot(String race, String playerClass) {
        static CharacterSnapshot empty() { return new CharacterSnapshot("", ""); }
    }
    private record ProfileSnapshot(String race, String playerClass, String pactType, String pactName,
                                   String rank, String faction, String guild, List<String> titles) { }
    private record BalanceSnapshot(boolean available, long amount) {
        static BalanceSnapshot unavailable() { return new BalanceSnapshot(false, 0L); }
    }
}
