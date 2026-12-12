# AETHERIUM-CHARACTERS

Plugin independiente de progresión de personajes para AETHERIUM.

- Minecraft/Paper: 1.21.4
- Java: 21
- Razas: 100
- Clases: 150
- Rangos de aventurero: gestionados por un sistema separado.
- Clanes y gremios: gestionados por sistemas separados.

El desarrollo funcional se realiza en `feature/characters-system`; este commit inicial solo establece el punto de partida del repositorio.

## Principios
- Raza y clase son elecciones independientes.
- Las bonificaciones raciales no alteran el rango de aventurero, la divinidad ni el clan.
- Habilidades activas y pasivas configurables.
- Datos persistentes asociados al UUID.
- API pública para integración con otros plugins.


## Combat animation effects (0.4.0)

## Fixes (0.4.3)

- Hybrid classes now execute a combined physical/arcane attack instead of falling through to the generic resistance effect.
- Special and legendary classes now execute a distinct area technique instead of the generic fallback.
- Changing class clears the previous class skill slots and specialization so stale assignments cannot remain equipped.

- Physical class techniques use short, class-specific particle trails for lancer, monk/fighter, assassin/shadow, heavy-weapon, berserker and sword-style archetypes.
- Magical schools use distinct animated signatures: fire spirals, wind vortices, ice spokes, water orbits, lightning branches, earth fragments, abyss rings, light rays, time rings and illusion echoes.
- Animations run for a bounded number of server ticks, cancel automatically, and use vanilla Minecraft particles only. They do not replace blocks, add non-cubic world models, or require a client resource pack.
- Effects are intentionally brief and particle counts are kept modest for Paper 1.21.4 servers.


### Integración de menú (0.4.3)
- Canales Paper/Fabric `aetherium:character_request`, `character_select`, `character_profile`, `character_races` y `character_classes`.
- Envía perfil real, catálogos y estado de permiso; las selecciones se validan en el servidor; Gradle queda fijado a 8.12.1 y el workflow reintenta descargas transitorias.
- No mezcla raza/clase con rango aventurero, clan ni divinidad.
