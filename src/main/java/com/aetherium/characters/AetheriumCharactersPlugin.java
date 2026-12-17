package com.aetherium.characters;

import org.bukkit.plugin.java.JavaPlugin;

public final class AetheriumCharactersPlugin extends JavaPlugin {
    private CharacterRegistry registry;

    @Override public void onEnable() {
        registry = new CharacterRegistry(this);
        registry.load();
        getLogger().info("AETHERIUM-CHARACTERS 0.1.0 habilitado.");
    }

    @Override public void onDisable() { if (registry != null) registry.save(); }
    public CharacterRegistry registry() { return registry; }
}
