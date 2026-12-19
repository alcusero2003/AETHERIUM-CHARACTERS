package com.aetherium.skills.api;

import org.bukkit.entity.Player;

/** Public Skill-Forge loadout service for AETHERIUM integrations. */
public interface AetheriumSkillLoadoutApi {
    record Result(boolean accepted, String message) {}

    /** Auto-equips into the first free slot; returns a rejection if validation or saving fails. */
    Result equipFirstAvailable(Player player, String skillId);

    /** Returns exactly eight entries; empty slots are empty strings. */
    String[] getSlots(Player player);

    /** Executes one slot through the existing validated ability/spell/evolution command path. */
    void castSlot(Player player, int slot);
}
