package com.aetherium.skills;

import java.util.Map;

/**
 * Default progression links for Skill-Forge evolutions.
 * Existing class IDs remain classes; when an evolution shares a class ID it is
 * treated as that class's signature evolution skill, never as a second class.
 */
public final class EvolutionClassMap {
    private EvolutionClassMap() {}

    private static final Map<String, String> BASE_CLASSES = Map.ofEntries(
        Map.entry("espadachin_arcano", "espadachin"),
        Map.entry("espada_ignea", "espadachin"),
        Map.entry("caballero_umbrio", "caballero"),
        Map.entry("arquero_elemental", "arquero_elemental"),
        Map.entry("guardabosques_espiritual", "cazador"),
        Map.entry("segador_nocturno", "asesino"),
        Map.entry("bastion_runico", "guardia"),
        Map.entry("mago_de_batalla", "mago"),
        Map.entry("conjurador_de_bestias", "conjurador"),
        Map.entry("exorcista", "exorcista"),
        Map.entry("maestro_del_chi", "monje"),
        Map.entry("lancero_astral", "lancero"),
        Map.entry("senor_de_espectros", "nigromante"),
        Map.entry("guardian_celestial", "protector"),
        Map.entry("guerrero_alquimico", "alquimista"),
        Map.entry("templario_de_escarcha", "paladin"),
        Map.entry("cazador_de_tormentas", "cazador"),
        Map.entry("tejedor_de_suenos", "ilusionista"),
        Map.entry("duelista_celestial", "duelista"),
        Map.entry("oraculo_de_vida", "oraculo"),
        Map.entry("berserker_runico", "berserker_runico"),
        Map.entry("espadachin_del_vacio", "espadachin"),
        Map.entry("cazador_de_almas", "cazador"),
        Map.entry("arquero_celestial", "arquero"),
        Map.entry("danzante_de_dagas", "asesino"),
        Map.entry("asesino_fantasma", "asesino"),
        Map.entry("hechicero_del_caos", "hechicero"),
        Map.entry("cronista_arcano", "arcanista"),
        Map.entry("invocador_celestial", "invocador_celestial"),
        Map.entry("chaman_del_bosque", "druida"),
        Map.entry("lancero_de_escarcha", "lancero"),
        Map.entry("sacerdote_de_las_estrellas", "sacerdote"),
        Map.entry("furia_abisal", "berserker"),
        Map.entry("furia_de_cenizas", "berserker"),
        Map.entry("hoja_de_loto", "monje"),
        Map.entry("filo_de_trueno", "espadachin"),
        Map.entry("caballero_del_alba", "caballero"),
        Map.entry("caballero_de_la_niebla", "caballero"),
        Map.entry("guardian_de_raices", "guardia"),
        Map.entry("centinela_estelar", "guardia"),
        Map.entry("duelista_de_llamas", "duelista"),
        Map.entry("samurai_de_escarcha", "espadachin"),
        Map.entry("ronin_del_eclipse", "espadachin"),
        Map.entry("gladiador_runico", "gladiador"),
        Map.entry("punos_de_tormenta", "monje"),
        Map.entry("ninja_espectral", "ninja"),
        Map.entry("cazador_de_quimeras", "cazador"),
        Map.entry("ballestero_alquimico", "ballestero"),
        Map.entry("tirador_astral", "tirador_de_elite"),
        Map.entry("explorador_de_espiritus", "explorador"),
        Map.entry("rastreador_de_sombras", "rastreador"),
        Map.entry("druida_de_lunas", "druida"),
        Map.entry("chaman_de_ancestros", "druida"),
        Map.entry("elementalista_primordial", "elementalista_primordial"),
        Map.entry("piromante_del_fenix", "piromante"),
        Map.entry("criomante_del_invierno", "criomante"),
        Map.entry("electromante_del_cielo", "electromante"),
        Map.entry("nigromante_de_reliquias", "nigromante"),
        Map.entry("ilusionista_del_espejo", "ilusionista"),
        Map.entry("arcanista_del_vacio", "arcanista"),
        Map.entry("alquimista_de_guerra", "alquimista"),
        Map.entry("bardo_de_constelaciones", "bardo")
    );

    public static String baseClass(String evolutionId) {
        return BASE_CLASSES.getOrDefault(evolutionId, "");
    }
}
