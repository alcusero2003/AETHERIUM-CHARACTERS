package com.aetherium.characters;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class CatalogDeduplicationTest {
    private String resource(String name) throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(name)) {
            assertNotNull(stream, "Missing test resource: " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private List<String> listIds(String yaml) {
        Matcher matcher = Pattern.compile("(?m)^\\s+- id:\\s*([a-z0-9_]+)\\s*$").matcher(yaml);
        List<String> ids = new ArrayList<>();
        while (matcher.find()) ids.add(matcher.group(1));
        return ids;
    }

    private List<String> sectionIds(String yaml, String section) {
        boolean inSection = false;
        List<String> ids = new ArrayList<>();
        for (String line : yaml.split("\\R")) {
            if (line.equals(section + ":")) { inSection = true; continue; }
            if (inSection && !line.isEmpty() && !line.startsWith(" ")) break;
            if (inSection) {
                Matcher matcher = Pattern.compile("^  ([a-z0-9_]+):\\s*$").matcher(line);
                if (matcher.matches()) ids.add(matcher.group(1));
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

    private Set<String> treeSkillNames(String yaml) {
        Set<String> names = new HashSet<>();
        Matcher matcher = Pattern.compile("(?m)^\\s+name:\\s*\\"([^\\"]+)\\"").matcher(yaml);
        while (matcher.find()) names.add(normalizeName(matcher.group(1)));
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
            if (line.matches("^  [a-z0-9_]+:\\s*$")) {
                if (enabled && currentName != null) names.add(normalizeName(currentName));
                currentName = null;
                enabled = false;
            } else if (line.matches("^    name:\\s*\\".*\\"\\s*$")) {
                currentName = line.replaceFirst("^    name:\\s*\\"","").replaceFirst("\\"\\s*$","");
            } else if (line.trim().equals("enabled: true")) enabled = true;
        }
        if (enabled && currentName != null) names.add(normalizeName(currentName));
        return names;
    }

    @Test
    void classRaceAndSkillCatalogsContainNoDuplicateIdentifiers() throws IOException {
        List<String> classes = listIds(resource("classes.yml"));
        List<String> races = listIds(resource("races.yml"));
        List<String> treeSkills = listIds(resource("skill-trees.yml"));

        assertEquals(150, classes.size());
        assertEquals(100, races.size());
        assertEquals(1050, treeSkills.size());
        assertTrue(duplicates(classes).isEmpty());
        assertTrue(duplicates(races).isEmpty());
        assertTrue(duplicates(treeSkills).isEmpty());
        assertTrue(intersection(classes, races).isEmpty(), "A class ID must not be reused as a race ID");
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
