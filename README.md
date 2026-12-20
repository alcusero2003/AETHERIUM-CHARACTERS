# AETHERIUM-CHARACTERS 0.7.1

Plugin Paper 1.21.4 / Java 21 para progresión de personajes.

## Sistemas incluidos

- Catálogo de **100 razas** y **150 clases**.
- Selección independiente de raza y clase.
- Bonificaciones raciales aplicadas por el servidor.
- Árboles de habilidades por clase: cinco nodos base y dos especializaciones por clase, con ranuras persistentes.
- Progresión de clase, energía y enfriamientos.
- Rangos de aventurero F a MÍTICO, independientes de raza, clase, divinidad y clan.
- Perfil extendido con pactos, títulos, facción, gremio y dinero.
- API Bukkit para perfiles y atributos de personaje.
- Conexión opcional con AETHERIUM-CORE 0.4.x; el plugin funciona sin CORE.

## Skill-Forge integrado

- 24 técnicas marciales, 30 hechizos y 62 habilidades de evolución integradas en el mismo plugin.
- `/ability`, `/spell`, `/evolution`, `/skillbar` y `/partyability`.
- La barra rápida conserva ocho espacios; el árbol de clase mantiene sus nueve ranuras independientes.
- Skill-Forge consulta la clase, raza, nivel y atributos desde CHARACTERS; no depende de la antigua `AetheriumCoreAPI`.
- Las habilidades de party permanecen desactivadas por defecto y el PvP de habilidades está desactivado por defecto.

### Control de duplicados

- No hay IDs repetidos en las 150 clases, 100 razas ni 1.050 nodos/especializaciones del árbol.
- No hay IDs compartidos entre las habilidades del árbol y los catálogos de Skill-Forge.
- La técnica `Ruptura de Guardia` de Skill-Forge queda desactivada porque el árbol de clase ya contiene una habilidad con ese nombre.
- Cuatro IDs de evolución coinciden con clases existentes (`arquero_elemental`, `berserker_runico`, `exorcista`, `invocador_celestial`); se tratan como habilidades de evolución de esas clases, no como clases nuevas.

## Comandos

- `/raza lista|info <id>|elegir <id>`
- `/clase lista|info <id>|elegir <id>`
- `/personaje`
- `/habilidad info|arbol|ranuras|especializar <id>|asignar <1-9> <id>|usar <1-9>`
- `/aerank info` y `/aerank set <jugador> <rango>`
- `/aeperfil` para consultar o administrar el perfil extendido.

Los datos se guardan por UUID. La autoridad de selección, progresión y combate permanece en Paper; el cliente solo recibe datos para mostrarlos.


## Interoperability (0.7.1)

- Public Bukkit `CharactersProvider` service remains the integration point for other plugins.
- `CharacterChangedEvent` notifies adapters after a race or class change is saved.
- No commands or aliases were added or renamed; client/resource-pack adapters are optional and must use unique namespaced channels. See [docs/INTEROPERABILITY.md](docs/INTEROPERABILITY.md).
