package com.aetherium.characters.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public integration surface for AETHERIUM-CHARACTERS.
 * Implementations remain authoritative for character state and validation.
 */
public interface CharactersProvider {
    Optional<CharacterProfile> getProfile(UUID playerId);
    CharacterAttributes getAttributes(UUID playerId);
    boolean setRace(UUID playerId, String raceId);
    boolean setClass(UUID playerId, String classId);

    /** Immutable snapshots of the currently loaded race and class catalogs. */
    List<CharacterOption> getRaceCatalog();
    List<CharacterOption> getClassCatalog();
    Optional<CharacterOption> findRace(String raceId);
    Optional<CharacterOption> findClass(String classId);
}
