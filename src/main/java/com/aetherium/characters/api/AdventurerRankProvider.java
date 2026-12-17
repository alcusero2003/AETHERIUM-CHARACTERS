package com.aetherium.characters.api;

import java.util.UUID;

/** Server-authoritative source of a player's adventurer rank. */
@FunctionalInterface
public interface AdventurerRankProvider {
    /** Returns a canonical rank ID (F..MYTHIC); never accepts client-supplied values. */
    String rankOf(UUID playerId);
}
