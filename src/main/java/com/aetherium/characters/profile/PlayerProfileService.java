package com.aetherium.characters.profile;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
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
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Pact, titles, adventurer rank, faction, guild and money of each player.
 * The server owns the data; the client only displays it (protocol v1).
 */
public final class PlayerProfileService implements Listener, CommandExecutor {
    public static final String PROFILE = "aetherium:player_profile";
    public static final String REQUEST = "aetherium:player_profile_request";
    private static final int VERSION = 1;
    private static final List<String> PACTS = List.of("DEIDAD", "DEMONIO", "OLVIDADO", "CONSTELACION",
            "ESPIRITU", "BESTIA_MITICA", "BESTIA_LEGENDARIA");
    private static final List<String> TITLES = List.of("NOBLE", "MILITAR", "LOGRO");
    private static final String ADMIN = "aetherium.characters.admin";

    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final java.util.Map<UUID, Long> lastRequest = new java.util.HashMap<>();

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

    public void send(Player player) {
        UUID id = player.getUniqueId();
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(VERSION);
            out.writeUTF(data.getString(path(id, "pact.type"), ""));
            out.writeUTF(data.getString(path(id, "pact.name"), ""));
            out.writeUTF(data.getString(path(id, "rank"), ""));
            out.writeUTF(data.getString(path(id, "faction"), ""));
            out.writeUTF(data.getString(path(id, "guild"), ""));
            out.writeDouble(data.getDouble(path(id, "money"), 0));
            List<String> titles = data.getStringList(path(id, "titles"));
            int count = Math.min(titles.size(), 12);
            out.writeByte(count);
            for (int i = 0; i < count; i++) {
                String[] parts = titles.get(i).split("\\|", 2);
                out.writeUTF(parts[0]);
                out.writeUTF(parts.length > 1 ? parts[1] : "");
            }
            player.sendPluginMessage(plugin, PROFILE, bytes.toByteArray());
        } catch (IOException ignored) {
            // A memory buffer does not fail.
        }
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
            sender.sendMessage("§e/aeperfil <jugador> <ver|pacto|titulo|rango|faccion|gremio|dinero> ...");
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
            case "rango", "faccion", "gremio" -> data.set(path(id, action), text.equalsIgnoreCase("quitar") ? null : text);
            case "dinero" -> {
                try {
                    data.set(path(id, "money"), Double.parseDouble(text));
                } catch (NumberFormatException exception) {
                    sender.sendMessage("§cCantidad no válida.");
                    return true;
                }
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

    private void summary(CommandSender to, Player p) {
        UUID id = p.getUniqueId();
        to.sendMessage("§6Perfil de " + p.getName());
        to.sendMessage("§7Pacto: §f" + data.getString(path(id, "pact.type"), "—") + " " + data.getString(path(id, "pact.name"), ""));
        to.sendMessage("§7Rango: §f" + data.getString(path(id, "rank"), "—") + " §7Facción: §f" + data.getString(path(id, "faction"), "—")
                + " §7Gremio: §f" + data.getString(path(id, "guild"), "—"));
        to.sendMessage("§7Dinero: §f" + data.getDouble(path(id, "money"), 0));
        to.sendMessage("§7Títulos: §f" + data.getStringList(path(id, "titles")));
    }
}
