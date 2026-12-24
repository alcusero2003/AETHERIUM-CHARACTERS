package com.aetherium.characters;

import com.aetherium.integration.AetheriumCoreLink;

import com.aetherium.characters.api.AdventurerRank;
import com.aetherium.characters.api.AdventurerRankProvider;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

public final class AetheriumCharactersPlugin extends JavaPlugin {
    private RankStore ranks;
    private AdventurerRankProvider provider;
    private AetheriumCoreLink coreLink;

    @Override public void onEnable() {
        ranks = new RankStore(this);
        ranks.load();
        provider = ranks::rankOf;
        getServer().getServicesManager().register(AdventurerRankProvider.class, provider, this, ServicePriority.Normal);
        if (getCommand("aerank") != null) getCommand("aerank").setExecutor(this::onRankCommand);
        new com.aetherium.characters.profile.PlayerProfileService(this).register();
        coreLink = AetheriumCoreLink.connect(this, "aetherium:characters");
        getLogger().info("AETHERIUM-CHARACTERS 0.5.1 habilitado; perfiles v2 y consulta opcional de Economy AC registrados.");
    }

    @Override public void onDisable() {
        if (ranks != null) ranks.save();
        if (provider != null) getServer().getServicesManager().unregister(AdventurerRankProvider.class, provider);
        if (coreLink != null) coreLink.close();
    }

    private boolean onRankCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("info")) {
            if (!(sender instanceof org.bukkit.entity.Player player)) { sender.sendMessage("Uso: /aerank info <jugador> o /aerank set <jugador> <rango>"); return true; }
            sender.sendMessage("§6Tu rango de aventurero: §e" + ranks.rankOf(player.getUniqueId()));
            return true;
        }
        if (args[0].equalsIgnoreCase("set") && args.length == 3) {
            if (!sender.hasPermission("aetherium.characters.rank.admin")) { sender.sendMessage("§cNo tienes permiso."); return true; }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            if (target.getUniqueId() == null) { sender.sendMessage("§cJugador no encontrado."); return true; }
            try {
                AdventurerRank rank = AdventurerRank.parse(args[2]);
                ranks.set(target.getUniqueId(), rank);
                sender.sendMessage("§aRango de " + args[1] + " actualizado a §e" + rank.name() + "§a.");
            } catch (IllegalArgumentException ex) { sender.sendMessage("§c" + ex.getMessage()); }
            return true;
        }
        sender.sendMessage("§eUso: /aerank info | /aerank set <jugador> <F..MITICO>");
        return true;
    }
}
