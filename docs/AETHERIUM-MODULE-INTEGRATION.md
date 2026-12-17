# Integración AETHERIUM — contrato 0.4.5

Esta rama parte de la implementación funcional 0.4.4; no sustituye el catálogo ni los canales Paper/Fabric existentes.

## Responsabilidad del módulo
- Catálogo objetivo: 100 razas y 150 clases.
- La raza y la clase son elecciones independientes.
- Las bonificaciones raciales no modifican rango de aventurero, divinidad, clan ni facción.
- El jugador puede configurar hasta nueve habilidades equipadas.
- La activación de habilidades se valida en Paper; Fabric solo presenta selección, animaciones y efectos.
- Rangos de aventurero: F, E, D, C, B, A, S, SS, SSS, SSS+, Legendario y Mítico. El rango no se deduce de la raza ni de la clase.
- Clanes/gremios y divinidades pertenecen a módulos separados.

## Integración con los nuevos módulos
- **AETHERIUM-ECONOMY-AC**: recompensas, costes de entrenamiento, tiendas y objetos; todo cargo/recompensa se solicita mediante API del módulo económico.
- **AETHERIUM-GRIETAS**: progreso, clasificación y recompensas de expedición; nunca aceptar puntos enviados directamente por el cliente.
- **AETHERIUM-DIVINIDADES-**: bendiciones o habilidades otorgadas por pactos se registran como fuentes externas de habilidad/favor; la propiedad de la divinidad permanece en su módulo.
- **AETHERIUM-CIVILIZATIONS**: ciudadanía, reputación, profesiones y títulos sociales no sustituyen la progresión de aventurero.
- **AETHERIUM-VISUALS**: pantallas de perfil, inventario y selección de habilidades.
- **Aetherium-3D**: animaciones y FX de habilidades físicas/mágicas, con límites de partículas configurables.

## Reglas de interoperabilidad
1. Los datos de perfil se asocian al UUID.
2. Ningún módulo escribe directamente el YAML/SQLite privado de otro.
3. La desconexión o ausencia de un módulo opcional no debe borrar el perfil.
4. El servidor valida permisos, desbloqueos, enfriamientos, energía, objetivo y alcance.
5. Un efecto visual nunca confirma daño ni éxito de una habilidad.
