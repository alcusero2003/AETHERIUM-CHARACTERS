# Skill-Forge integration — AETHERIUM-CHARACTERS 0.6.0

## Integration boundary

Skill-Forge runs inside the AETHERIUM-CHARACTERS Paper plugin JAR. It does not register a second plugin or create a second source of truth for class and race identity.

The CHARACTERS profile is authoritative for:
- selected class and race;
- class level;
- selected evolution;
- race-derived attributes and role inference.

Skill-Forge reads those values through the local CharacterBridge. It does not require the legacy external `AetheriumCoreAPI`. AETHERIUM-CORE remains optional and is used only through the existing module connector.

## Imported catalogs

| Catalog | Entries | Owner |
|---|---:|---|
| Classes | 150 | CHARACTERS |
| Races | 100 | CHARACTERS |
| Class skill-tree nodes and specializations | 1,050 | CHARACTERS |
| Martial techniques | 24 | Skill-Forge |
| Spells | 30 | Skill-Forge |
| Evolution abilities | 62 | Skill-Forge |

Class and race catalogs are preserved from the existing CHARACTERS system branch. Skill-Forge does not add new classes or races.

## Duplicate-resolution rules

1. Duplicate IDs within a catalog are rejected by automated tests.
2. Class IDs and race IDs must remain disjoint.
3. Skill-tree node IDs must not collide with martial, spell, or evolution IDs.
4. Four evolution IDs also exist as class IDs: `arquero_elemental`, `berserker_runico`, `exorcista`, and `invocador_celestial`. They are treated as signature evolution abilities for those existing classes, not as additional classes.
5. `Ruptura de Guardia` appears in both the class tree and Skill-Forge's martial list. The Skill-Forge copy is retained as disabled data; the class-tree implementation remains active.
6. Every evolution ID maps to an existing base class through `EvolutionClassMap`; the catalog test verifies all mappings.

## Commands and storage

- `/habilidad`: existing class skill tree, nine slots.
- `/ability`: Skill-Forge martial techniques.
- `/spell`: Skill-Forge spells.
- `/evolution choose <id>`: choose an evolution only when its mapped base class matches the player's current class.
- `/evolution skill`: activate the selected evolution ability.
- `/skillbar`: Skill-Forge's separate eight-slot bar.
- `/partyability`: party aura and technique commands; disabled by default in `config.yml`.
- `/askill`: administrator template registry. Enabling a template does not execute an effect whose engine is not implemented.

Profiles and loadouts are persisted by player UUID. Changing class clears class-specific slots, specialization, and the selected evolution. PvP skills remain disabled by default.

## Verification

The Gradle test suite checks catalog sizes, duplicate IDs, class/race separation, exact class/evolution collisions, evolution-to-class mappings, and duplicate active skill names. A successful CI build verifies compilation and tests; live Paper-server balance and gameplay testing are still required before production use.
