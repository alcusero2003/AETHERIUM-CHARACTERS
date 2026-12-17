package com.aetherium.characters.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdventurerRankTest {
    @Test void parsesAllUpperRanks() {
        assertEquals(AdventurerRank.SSS_PLUS, AdventurerRank.parse("SSS+"));
        assertEquals(AdventurerRank.LEGENDARIO, AdventurerRank.parse("Legendario"));
        assertEquals(AdventurerRank.MITICO, AdventurerRank.parse("Mítico"));
    }
    @Test void progressionIsOrdered() {
        assertTrue(AdventurerRank.MITICO.atLeast(AdventurerRank.SSS_PLUS));
        assertFalse(AdventurerRank.A.atLeast(AdventurerRank.S));
    }
    @Test void rejectsUnknownRanks() {
        assertThrows(IllegalArgumentException.class, () -> AdventurerRank.parse("DIVINO"));
    }
}
