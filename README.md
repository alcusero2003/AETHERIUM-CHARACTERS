# AETHERIUM-CHARACTERS

Plugin independiente de progresión de personajes para AETHERIUM.

- Paper 1.21.4 / Java 21.
- API Bukkit de rango autoritativo: `AdventurerRankProvider`, registrada como servicio por el plugin.
- Escalera: F, E, D, C, B, A, S, SS, SSS, SSS+, LEGENDARIO, MITICO.
- Persistencia por UUID en `adventurer-ranks.yml`; jugadores sin registro comienzan en F.
- Administración: `/aerank info` y `/aerank set <jugador> <rango>`.
- Raza y clase son independientes del rango, la divinidad y el clan.

El rango se consulta en el servidor; el cliente nunca puede declarar su propio rango.
