# AETHERIUM-CHARACTERS 0.6.0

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

## Comandos

- `/raza lista|info <id>|elegir <id>`
- `/clase lista|info <id>|elegir <id>`
- `/personaje`
- `/habilidad info|arbol|ranuras|especializar <id>|asignar <1-9> <id>|usar <1-9>`
- `/aerank info` y `/aerank set <jugador> <rango>`
- `/aeperfil` para consultar o administrar el perfil extendido.

Los datos se guardan por UUID. La autoridad de selección, progresión y combate permanece en Paper; el cliente solo recibe datos para mostrarlos.
