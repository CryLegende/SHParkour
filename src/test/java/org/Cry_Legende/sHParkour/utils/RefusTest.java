package org.Cry_Legende.sHParkour.utils;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RefusTest {

    private static final List<Map<?, ?>> REGLES = List.of(
        Map.of("placeholder", "%shcombat_en_combat%", "valeurs", List.of("oui"), "message", "reprise.refus-combat"),
        Map.of("metadonnee", "shduels.active", "message", "reprise.refus-duel"));

    @Test
    void placeholderQuiVautUneDesValeurs() {
        assertEquals("reprise.refus-combat", Refus.cle(REGLES, p -> "OUI", m -> false));
        assertNull(Refus.cle(REGLES, p -> "non", m -> false));
    }

    @Test
    void placeholderNonResolu() {
        assertNull(Refus.cle(REGLES, p -> p, m -> false));
    }

    @Test
    void metadonneeDUnAutrePlugin() {
        assertEquals("reprise.refus-duel", Refus.cle(REGLES, p -> "non", "shduels.active"::equals));
    }
}
