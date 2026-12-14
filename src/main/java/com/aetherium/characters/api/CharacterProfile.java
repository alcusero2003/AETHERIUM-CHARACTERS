package com.aetherium.characters.api;

import java.util.UUID;

public record CharacterProfile(UUID playerId, String raceId, String classId) { }
