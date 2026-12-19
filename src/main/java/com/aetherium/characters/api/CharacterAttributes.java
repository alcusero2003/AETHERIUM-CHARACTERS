package com.aetherium.characters.api;

/**
 * Bonificaciones raciales efectivas expresadas en unidades de atributos de Minecraft.
 * Estos valores se suman a los atributos base; no modifican rangos, clanes ni divinidad.
 */
public record CharacterAttributes(
        double bonusMaxHealth,
        double bonusAttackDamage,
        double bonusMovementSpeed,
        double bonusArmor
) {
    public static CharacterAttributes neutral() {
        return new CharacterAttributes(0, 0, 0, 0);
    }
}