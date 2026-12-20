# Interoperability contract — AETHERIUM-CHARACTERS 0.7.1

## Compatibility guarantees

- CHARACTERS remains the authoritative owner of race, class, progression and character attributes.
- This release adds **no commands, aliases, permissions, dependencies or listeners owned by other plugins**. Existing commands remain unchanged for backward compatibility.
- Other Paper plugins should integrate through Bukkit's `ServicesManager` and the public `CharactersProvider` interface, not by copying CHARACTERS command handlers or editing its YAML files.
- `CharactersProvider` exposes immutable race/class catalog snapshots and ID lookups through `getRaceCatalog()`, `getClassCatalog()`, `findRace()` and `findClass()`. Each `CharacterOption` includes a stable ID, display name, category, description, primary/secondary feature labels and a namespaced `visualKey` (`aetherium:characters/races/<id>` or `aetherium:characters/classes/<id>` by default).
- Race/class changes publish `CharacterChangedEvent` after persistence. The event is synchronous and contains the player UUID, change type, previous ID and current ID.
- Optional integrations must soft-depend on CHARACTERS or discover its service at runtime. If it is absent, they must continue operating independently.

## Paper plugin integration

Register a listener for `CharacterChangedEvent` and query the provider service when current data is needed. Do not treat a copied command or a cached profile as authoritative.

```java
public final class MyCharactersListener implements Listener {
    @EventHandler
    public void onCharacterChanged(CharacterChangedEvent event) {
        // Refresh this player's UI, cosmetics, permissions or other derived data.
        // Use event.getPlayerId() and event.getCurrentId().
    }
}

// Resolve the API at runtime; CHARACTERS is optional.
RegisteredServiceProvider<CharactersProvider> registration =
    Bukkit.getServicesManager().getRegistration(CharactersProvider.class);
if (registration != null) {
    CharactersProvider characters = registration.getProvider();
}
```

Compile against the CHARACTERS API when distributing a plugin adapter; do not shade or bundle a second copy of Bukkit API classes. If an integration cannot compile against this API, use a small adapter plugin rather than reflecting into private implementation classes.

## Client mods and resource packs

The server remains authoritative. Client mods should request profile/catalog data from the server and render it; they must never decide a player's race, class, stats or skill permissions locally. Existing plugin-message channels are:

- Client to server: `aetherium:character_request`, `aetherium:character_select`, `aetherium:characters_skill`.
- Server to client: `aetherium:characters_menu`, `aetherium:character_profile`, `aetherium:character_races`, `aetherium:character_classes`.

A client adapter should register only the channels it consumes, validate payload lengths and IDs, and tolerate unknown fields/channels. Do not reuse another plugin's channel identifier. New protocol revisions should use a new versioned channel or an explicit protocol-version field; never silently change the meaning of an existing payload.

A resource pack is a data/art asset, not a plugin and cannot listen to Bukkit events or plugin messages. For race/class-specific textures or models, the server owner must provide a compatible resource pack and a client-side mod or vanilla resource-pack mechanism that maps the stable race/class IDs to assets. Do not force a resource-pack URL from CHARACTERS: another plugin may already manage the server pack prompt. Pack delivery therefore remains opt-in and owned by the server's pack-management layer.

## Conflict-avoidance rules

1. Do not add generic commands such as `/class`, `/profile` or `/skills` to integration adapters.
2. Do not overwrite another plugin's commands, aliases, permissions, plugin-message channels or resource-pack settings.
3. Use unique namespaced IDs (`namespace:path`) for adapter channels and visual asset IDs.
4. Treat unavailable integrations as optional; CHARACTERS must start and work without CORE, client mods, resource packs or third-party plugins.
5. Keep all gameplay validation on Paper. Visual adapters may display data but cannot grant abilities or alter server-authoritative progression.

## Current scope

This release exposes race/class change events and preserves the existing Bukkit service API. It does not claim automatic compatibility with every third-party plugin, mod or pack: each external system needs an adapter that implements this contract. The protocol documentation describes the current legacy channels; a future negotiated, versioned sync endpoint must be added before changing those payloads.
