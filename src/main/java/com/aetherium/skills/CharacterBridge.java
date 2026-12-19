package com.aetherium.skills;

import com.aetherium.characters.AetheriumCharactersPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Bridge to the authoritative CHARACTERS plugin; no legacy Core API dependency. */
final class CharacterBridge {
    private CharacterBridge() {}

    private static AetheriumCharactersPlugin characters() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("AETHERIUM-CHARACTERS");
        return plugin instanceof AetheriumCharactersPlugin characters && plugin.isEnabled() ? characters : null;
    }

    static String field(Player player, String name) {
        AetheriumCharactersPlugin api = characters();
        return api == null ? "" : api.characterField(player.getUniqueId(), name);
    }

    static int level(Player player) {
        AetheriumCharactersPlugin api = characters();
        return api == null ? 1 : api.characterLevel(player.getUniqueId());
    }

    static int stat(Player player, String name) {
        AetheriumCharactersPlugin api = characters();
        return api == null ? 0 : api.characterAttribute(player.getUniqueId(), name);
    }

    static boolean validateWeapon(Player player) {
        AetheriumCharactersPlugin api = characters();
        return api != null && api.validateClassWeapon(player);
    }

    static boolean combat(Player player, LivingEntity target, String method, double damage) {
        AetheriumCharactersPlugin api = characters();
        if (api == null) return false;
        return method.equals("dealSkillDamage")
                ? api.dealSkillDamage(player, target, damage)
                : api.permittedEffect(player, target);
    }

    static boolean chooseEvolution(Player player, String evolutionId) {
        AetheriumCharactersPlugin api = characters();
        return api != null && api.setCharacterEvolution(player.getUniqueId(), evolutionId);
    }

    static boolean chooseEvolutionPreview(CommandSender sender, String evolutionId) {
        if (!(sender instanceof Player player)) return false;
        AetheriumCharactersPlugin api = characters();
        return api != null && api.canChooseEvolution(player.getUniqueId(), evolutionId);
    }

    static boolean clearEvolution(Player player) {
        AetheriumCharactersPlugin api = characters();
        return api != null && api.clearCharacterEvolution(player.getUniqueId());
    }

    static boolean spellAllowed(Player player, String school) {
        String clazz = field(player, "class").toLowerCase(Locale.ROOT);
        String evolution = field(player, "evolution").toLowerCase(Locale.ROOT);
        if (clazz.isBlank()) return false;

        if (Set.of("espadachin_arcano", "lancero_astral", "mago_de_batalla").contains(evolution) && school.equals("arcano")) return true;
        if (evolution.equals("espada_ignea") && school.equals("fuego")) return true;
        if (Set.of("caballero_umbrio", "segador_nocturno", "senor_de_espectros").contains(evolution) && school.equals("oscuro")) return true;
        if (Set.of("guardabosques_espiritual", "oraculo_de_vida").contains(evolution) && school.equals("naturaleza")) return true;
        if (Set.of("guardian_celestial", "duelista_celestial", "exorcista").contains(evolution) && school.equals("divino")) return true;
        if (Set.of("templario_de_escarcha", "arquero_elemental").contains(evolution) && school.equals("hielo")) return true;

        return switch (school) {
            case "arcano" -> Set.of("mago", "hechicero", "brujo", "elementalista", "arcanista", "cronomante",
                    "runista", "encantador", "ilusionista", "mago_de_sangre", "mago_de_tormentas", "mago_de_espejos",
                    "mago_de_gravedad", "mago_de_cristales", "mago_de_ceniza", "hechicero_de_batalla",
                    "pistolero_arcano", "ladron_de_mana", "espadachin_magico", "cazador_arcano", "lanzahechizos").contains(clazz);
            case "fuego" -> Set.of("mago", "hechicero", "brujo", "elementalista", "piromante", "alquimista",
                    "mago_de_ceniza", "mago_de_sangre", "hechicero_de_batalla", "electromante").contains(clazz);
            case "hielo" -> Set.of("mago", "hechicero", "elementalista", "criomante", "hidromante",
                    "mago_de_tormentas", "mago_de_cristales", "mago_de_gravedad").contains(clazz);
            case "oscuro" -> Set.of("brujo", "nigromante", "sombra", "asesino", "paladin_oscuro",
                    "soberano_de_sombras", "segador_de_almas", "caminante_de_sombras", "heraldo_del_caos",
                    "mago_de_sangre", "vastago_del_vacio").contains(clazz);
            case "naturaleza" -> Set.of("druida", "herbolario", "domador", "conjurador", "invocador",
                    "maestro_de_espiritus", "senor_de_bestias", "pastor_de_espiritus", "vinculador",
                    "guardian_espectral", "maestro_de_familiares", "invocador_de_totems").contains(clazz);
            case "divino" -> Set.of("clerigo", "paladin", "sanador", "sacerdote", "oraculo", "bendecidor",
                    "luminar", "cantor_sagrado", "guardian_del_santuario", "medico_de_campana",
                    "avatar_celestial", "avatar_draconico", "soberano_del_firmamento").contains(clazz);
            default -> false;
        };
    }

    static boolean martialAllowed(Player player, String specialization) {
        String clazz = field(player, "class").toLowerCase(Locale.ROOT);
        String role = field(player, "role").toLowerCase(Locale.ROOT);
        String evolution = field(player, "evolution").toLowerCase(Locale.ROOT);
        if (clazz.isBlank()) return false;
        if (evolution.equals("mago_de_batalla") && specialization.equals("espadachin")) return true;

        return switch (specialization) {
            case "espadachin" -> Set.of("guerrero", "paladin", "espadachin", "duelista", "gladiador",
                    "maestro_de_armas", "vanguardia", "rompeescudos", "guardia_real", "campeon", "espadon",
                    "caballero", "caballero_runico", "espadachin_magico", "paladin_oscuro", "berserker",
                    "berserker_runico", "espadachin_veloz", "rey_de_la_espada").contains(clazz);
            case "arquero" -> Set.of("arquero", "cazador", "ballestero", "francotirador", "explorador",
                    "rastreador", "trampero", "arquero_de_guerra", "tirador_de_elite", "cazador_de_monstruos",
                    "cazador_de_reliquias", "guia_de_expedicion", "arquero_de_sombras").contains(clazz);
            case "asesino" -> Set.of("asesino", "picaro", "ninja", "sombra", "saboteador", "espia",
                    "danzacuchillas", "acechador", "caminante_de_sombras", "asesino_mistico").contains(clazz);
            case "tanque" -> Set.of("guerrero", "paladin", "caballero", "guardia", "protector", "guardia_real",
                    "campeon", "vanguardia", "rompeescudos", "guardia_draconico", "guardian_espectral",
                    "maestro_de_escudo", "hoplita", "guardia_de_hierro", "caballero_juramentado",
                    "guardian_del_santuario", "guardian_de_los_mundos", "caballero_runico").contains(clazz)
                    || role.equals("tanque");
            case "lancero" -> Set.of("lancero", "hoplita", "guardia", "guardia_real", "guardia_de_hierro",
                    "caballero", "guerrero", "caballero_juramentado", "lanzahechizos").contains(clazz);
            case "monje" -> Set.of("monje", "luchador", "puno_de_acero", "maestro_de_chakras",
                    "luchador_de_arena", "bailarin_de_guerra", "monje_astral").contains(clazz);
            default -> false;
        };
    }
}
