package com.aetherium.characters.api;

import java.util.Optional;
import java.util.UUID;

public interface CharactersProvider {
    Optional<CharacterProfile> getProfile(UUID playerId);
    CharacterAttributes getAttributes(UUID playerId);
    boolean setRace(UUID playerId, String raceId);
    boolean setClass(UUID playerId, String classId);
}
