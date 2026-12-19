package com.aetherium.characters;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CatalogDeduplicationTest {
    private String resource(String name) throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(name)) {
            assertNotNull(stream, "Missing test resource: " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private List<String> listIds(String yaml) {
        List<String> ids = new ArrayList<>();
        for (String line : yaml.split("\\R")) {
            String value = line.trim();
            if (!value.startsWith("- id:")) continue;
            ids.add(value.substring("- id:".length()).trim());
        }
        return ids;
    }

    private List<String> sectionIds(String yaml, String section) {
        boolean inSection = false;
        List<String> ids = new ArrayList<>();
        for (String line : yaml.split("\\R")) {
            if (line.equals(section + ":")) { inSection = true; continue; }
            if (inSection && !line.isEmpty() && !line.startsWith(" ")) break;
            if (inSection && line.startsWith("  ") && !line.startsWith("    ") && line.trim().endsWith(":")) {
                ids.add(line.trim().substring(0, line.trim().length() - 1));
            }
        }
        return ids;
    }

    private Set<String> duplicates(List<String> values) {
        Set<String> seen = new HashSet<>(), duplicates = new TreeSet<>();
        for (String value : values) if (!seen.add(value)) duplicates.add(value);
        return duplicates;
    }

    private Set<String> intersection(Collection<String> left, Collection<String> right) {
        Set<String> result = new TreeSet<>(left);
        result.retainAll(new HashSet<>(right));
        return result;
    }

    private String normalizeName(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    private String quotedValue(String line) {
        int first = line.indexOf('"');
        int last = line.lastIndexOf('"');
        return first >= 0 && last > first ? line.substring(first + 1, last) : null;
    }

    private List<String> catalogNames(String yaml) {
        List<String> names = new ArrayList<>();
        for (String line : yaml.split("\\R")) {
            if (!line.trim().startsWith("name:")) continue;
            String value = quotedValue(line);
            if (value != null) names.add(normalizeName(value));
        }
        return names;
    }

    private Set<String> treeSkillNames(String yaml) {
        Set<String> names = new HashSet<>();
        for (String line : yaml.split("\\R")) {
            if (!line.trim().startsWith("name:")) continue;
            String value = quotedValue(line);
            if (value != null) names.add(normalizeName(value));
        }
        return names;
    }

    private Set<String> enabledEntryNames(String yaml, String section) {
        Set<String> names = new HashSet<>();
        boolean inSection = false;
        String currentName = null;
        boolean enabled = false;
        for (String line : yaml.split("\\R")) {
            if (line.equals(section + ":")) { inSection = true; continue; }
            if (inSection && !line.isEmpty() && !line.startsWith(" ")) break;
            if (!inSection) continue;
            if (line.startsWith("  ") && !line.startsWith("    ") && line.trim().endsWith(":")) {
                if (enabled && currentName != null) names.add(normalizeName(currentName));
                currentName = null;
                enabled = false;
            } else if (line.startsWith("    name:")) {
                currentName = quotedValue(line);
            } else if (line.trim().equals("enabled: true")) {
                enabled = true;
            }
        }
        if (enabled && currentName != null) names.add(normalizeName(currentName));
        return names;
    }

    @Test
    void classRaceAndSkillCatalogsContainNoDuplicateIdentifiers() throws IOException {
        String classesYaml = resource("classes.yml");
        String racesYaml = resource("races.yml");
        List<String> classes = listIds(classesYaml);
        List<String> races = listIds(racesYaml);
        List<String> classNames = catalogNames(classesYaml);
        List<String> raceNames = catalogNames(racesYaml);
        List<String> treeSkills = listIds(resource("skill-trees.yml"));

        assertEquals(150, classes.size());
        assertEquals(100, races.size());
        assertEquals(150, classNames.size());
        assertEquals(100, raceNames.size());
        assertEquals(1050, treeSkills.size());
        assertTrue(duplicates(classes).isEmpty());
        assertTrue(duplicates(races).isEmpty());
        assertTrue(duplicates(classNames).isEmpty(), "Class display names must be unique");
        assertTrue(duplicates(raceNames).isEmpty(), "Race display names must be unique");
        assertTrue(duplicates(treeSkills).isEmpty());
        assertTrue(intersection(classes, races).isEmpty(), "A class ID must not be reused as a race ID");
        assertTrue(intersection(classNames, raceNames).isEmpty(), "A class name must not be reused as a race name");
    }

    @Test
    void skillForgeAddsNoDuplicateActiveSkillsAndClassCollisionsStayEvolutionOnly() throws IOException {
        String treesYaml = resource("skill-trees.yml");
        List<String> treeSkills = listIds(treesYaml);
        List<String> classes = listIds(resource("classes.yml"));
        List<String> abilities = sectionIds(resource("abilities.yml"), "abilities");
        List<String> spells = sectionIds(resource("spells.yml"), "spells");
        List<String> evolutions = sectionIds(resource("evolutions.yml"), "skills");

        assertTrue(duplicates(abilities).isEmpty());
        assertTrue(duplicates(spells).isEmpty());
        assertTrue(duplicates(evolutions).isEmpty());
        assertTrue(intersection(treeSkills, abilities).isEmpty());
        assertTrue(intersection(treeSkills, spells).isEmpty());
        assertTrue(intersection(treeSkills, evolutions).isEmpty());
        assertEquals(Set.of("arquero_elemental", "berserker_runico", "exorcista", "invocador_celestial"),
                intersection(classes, evolutions));

        for (String evolution : evolutions) {
            String baseClass = com.aetherium.skills.EvolutionClassMap.baseClass(evolution);
            assertTrue(classes.contains(baseClass), "Evolution " + evolution + " maps to missing class " + baseClass);
        }

        Set<String> treeNames = treeSkillNames(treesYaml);
        Set<String> activeAbilityNames = enabledEntryNames(resource("abilities.yml"), "abilities");
        Set<String> activeSpellNames = enabledEntryNames(resource("spells.yml"), "spells");
        assertTrue(intersection(treeNames, activeAbilityNames).isEmpty(),
                "Active Skill-Forge techniques must not repeat a class-tree skill name");
        assertTrue(intersection(treeNames, activeSpellNames).isEmpty(),
                "Active Skill-Forge spells must not repeat a class-tree skill name");
        assertFalse(activeAbilityNames.contains(normalizeName("Ruptura de Guardia")),
                "The duplicate technique is retained as disabled data; the class-tree skill remains authoritative");
    }
}
