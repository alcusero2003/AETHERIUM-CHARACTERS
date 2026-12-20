package com.aetherium.characters.api;

/**
 * Read-only catalog entry for client UIs and integrations.
 * visualKey is a stable resource identifier; consumers may ignore it when no matching asset exists.
 */
public record CharacterOption(
        String id,
        String name,
        String category,
        String description,
        String primaryFeature,
        String secondaryFeature,
        String visualKey
) { }
