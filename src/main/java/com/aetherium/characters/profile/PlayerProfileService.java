package com.aetherium.characters.profile;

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
 * Server-owned extended profile. Sends race/class and the authoritative AC balance
 * to the client; the client never calculates or modifies player data.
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

    /** Snapshot YAML on the server thread, query SQLite off-thread, then send on the server thread. */
    public void send(Player player) {
        UUID id = player.getUniqueId();
        ProfileSnapshot snapshot = new ProfileSnapshot(
                data.getString(path(id, "race"), ""),
                data.getString(path(id, "class"), ""),
                data.getString(path(id, "pact.type"), ""),
                data.getString(path(id, "pact.name"), ""),
                data.getString(path(id, "rank"), ""),
                data.getString(path(id, "faction"), ""),
                data.getString(path(id, "guild"), ""),
                List.copyOf(data.getStringList(path(id, "titles")))
        );

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            BalanceSnapshot balance = readEconomyBalance(id);
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) sendSnapshot(player, snapshot, balance);
            });
        });
    }

    private BalanceSnapshot readEconomyBalance(UUID playerId) {
        Plugin economyPlugin = Bukkit.getPluginManager().getPlugin("AetheriumEconomy");
        if (economyPlugin == null || !economyPlugin.isEnabled()) return BalanceSnapshot.unavailable();
        try {
            Object service = economyPlugin.getClass().getMethod("economy").invoke(economyPlugin);
            if (service == null) return BalanceSnapshot.unavailable();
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
            sender.sendMessage("§e/aeperfil <jugador> <ver|raza|clase|pacto|titulo|rango|faccion|gremio|dinero> ...");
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
            case "raza", "clase", "rango", "faccion", "gremio" ->
                    data.set(path(id, action.equals("clase") ? "class" : action.equals("raza") ? "race" : action),
                            text.isBlank() || text.equalsIgnoreCase("quitar") ? null : text);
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
            case "dinero" -> {
                sender.sendMessage("§eEl saldo oficial lo administra AETHERIUM Economy. Usa /saldo; este campo antiguo ya no alimenta el perfil.");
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

    private void summary(CommandSender to, Player p) {
        UUID id = p.getUniqueId();
        to.sendMessage("§6Perfil de " + p.getName());
        to.sendMessage("§7Raza: §f" + data.getString(path(id, "race"), "—")
                + " §7Clase: §f" + data.getString(path(id, "class"), "—"));
        to.sendMessage("§7Pacto: §f" + data.getString(path(id, "pact.type"), "—") + " " + data.getString(path(id, "pact.name"), ""));
        to.sendMessage("§7Rango: §f" + data.getString(path(id, "rank"), "—") + " §7Facción: §f" + data.getString(path(id, "faction"), "—")
                + " §7Gremio: §f" + data.getString(path(id, "guild"), "—"));
        to.sendMessage("§7Dinero: §fConsulta /saldo (saldo oficial de Economy AC).");
        to.sendMessage("§7Títulos: §f" + data.getStringList(path(id, "titles")));
    }

    private record ProfileSnapshot(String race, String playerClass, String pactType, String pactName,
                                   String rank, String faction, String guild, List<String> titles) { }
    private record BalanceSnapshot(boolean available, long amount) {
        static BalanceSnapshot unavailable() { return new BalanceSnapshot(false, 0L); }
    }
}
