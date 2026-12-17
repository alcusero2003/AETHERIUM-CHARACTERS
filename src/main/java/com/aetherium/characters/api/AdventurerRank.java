package com.aetherium.characters.api;

import java.util.Locale;

public enum AdventurerRank {
    F(0), E(1), D(2), C(3), B(4), A(5), S(6), SS(7), SSS(8), SSS_PLUS(9), LEGENDARIO(10), MITICO(11);
    private final int order;
    AdventurerRank(int order) { this.order = order; }
    public int order() { return order; }
    public boolean atLeast(AdventurerRank required) { return order >= required.order; }
    public static AdventurerRank parse(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Rango vacío.");
        String id = value.trim().toUpperCase(Locale.ROOT).replace("+", "_PLUS").replace("Í", "I");
        return switch (id) {
            case "F" -> F; case "E" -> E; case "D" -> D; case "C" -> C; case "B" -> B; case "A" -> A;
            case "S" -> S; case "SS" -> SS; case "SSS" -> SSS; case "SSS_PLUS" -> SSS_PLUS;
            case "LEGENDARIO", "LEGENDARY" -> LEGENDARIO; case "MITICO", "MYTHIC" -> MITICO;
            default -> throw new IllegalArgumentException("Rango desconocido: " + value);
        };
    }
}
