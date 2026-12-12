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

## Datos del submenú visual
- Canal servidor → cliente: `aetherium:characters_menu`.
- El plugin envía JSON con clase, nivel, 5 habilidades de clase, coste, enfriamiento y asignaciones 1–9.
- El menú Fabric abre nueve ranuras; cada ranura abre el selector de habilidades de la clase. Al seleccionar, envía `/habilidad asignar <ranura> <id>` y vuelve a las ranuras.

## Presentación de técnicas
- Magia: proyectiles, canalización, explosiones elementales, dominios y cataclismos usan trayectorias de partículas, anillos, impactos, sonidos y efectos de estado según la afinidad de la clase.
- Combate físico: ataque con avance, guardia con partículas de defensa, contraataque con desplazamiento lateral, ruptura con embestida y técnica suprema con barrido circular y daño de área.
- Las partículas son vanilla y las genera Paper; otros jugadores pueden verlas sin instalar el mod cliente.
- La activación del mod consume el clic izquierdo como inicio de selección cuando ya hay habilidades equipadas; después consume una tecla numérica 1–9 para mandar la ranura al servidor. El servidor sigue siendo la autoridad del uso.
