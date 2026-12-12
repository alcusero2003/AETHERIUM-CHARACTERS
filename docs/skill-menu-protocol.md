# Integración del menú de habilidades Fabric

Canal de payload cliente → servidor: `aetherium:characters_skill`.

## Formato
- Payload de exactamente 1 byte.
- Valor unsigned `1..9`: ranura que el jugador desea activar.
- El servidor valida clase, habilidad equipada, nivel, energía y enfriamiento.
- El cliente no envía IDs de habilidades ni efectos; no puede elegir habilidades arbitrarias mediante el paquete.

## Flujo de interfaz esperado
1. El menú principal abre **Habilidades**.
2. **Equipar habilidades** abre el submenú de ranuras (1–9).
3. Al pulsar una ranura se abre el catálogo/árbol de habilidades de la clase.
4. Al elegir una habilidad, el cliente envía la selección al servidor mediante el comando `/habilidad asignar <ranura> <id>` (o el futuro payload de selección autenticado) y vuelve a la pantalla de ranuras.
5. En juego, el jugador pulsa primero el botón izquierdo del ratón y después una tecla numérica 1–9. El mod cancela el ataque normal mientras espera la tecla, consume esa pulsación y envía el byte de la ranura por `aetherium:characters_skill`.
6. El servidor activa únicamente la habilidad previamente guardada en esa ranura.

## Comandos de respaldo / administración
- `/habilidad arbol`
- `/habilidad ranuras`
- `/habilidad asignar <1-9> <id>`
- `/habilidad usar <1-9>`
- `/habilidad especializar <id>`

Las ranuras y la especialización se guardan por UUID en `players.yml`. Este protocolo no toca los rangos de aventurero, razas, clanes ni divinidades.
