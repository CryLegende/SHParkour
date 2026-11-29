package org.Cry_Legende.sHParkour.objects;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** La ligne sous l'arrivée : record battu ou non, première arrivée, médaille la plus facile encore à prendre. */
class ArriveeRecordTest {

    private static final ArriveeRecord.Textes TEXTES = new ArriveeRecord.Textes(
        "BATTU {time} {ecart}", "PAS {record} {ecart}", "MED {de}{medal} {seuil}");

    private static final List<Medal> MEDAILLES = List.of(
        new Medal("&6Bronze", 120_000, List.of()),
        new Medal("&fArgent", 90_000, List.of()),
        new Medal("&eOr", 60_500, List.of()));

    private static String ligne(long time, long avant, Set<Integer> obtenues) {
        return ArriveeRecord.ligne(time, avant, MEDAILLES, obtenues::contains, TEXTES);
    }

    @Test
    void recordBattuMontreLEcart() {
        assertEquals("BATTU 70.000 1.240", ArriveeRecord.ligne(70_000, 71_240, List.of(), p -> false, TEXTES));
    }

    @Test
    void recordNonBattuMontreLaDistance() {
        assertEquals("PAS 70.000 0.800", ArriveeRecord.ligne(70_800, 70_000, List.of(), p -> false, TEXTES));
    }

    @Test
    void memeTempsNEstPasUnRecord() {
        assertEquals("PAS 70.000 0.000", ArriveeRecord.ligne(70_000, 70_000, List.of(), p -> false, TEXTES));
    }

    @Test
    void premiereArriveeSansMedailleNeDitRien() {
        assertEquals("", ArriveeRecord.ligne(70_000, -1, List.of(), p -> false, TEXTES));
    }

    @Test
    void premiereArriveeMontreSeulementLaMedaille() {
        // 130 s n'atteint aucune médaille : la plus facile est le bronze
        assertEquals("MED de §6Bronze 120", ligne(130_000, -1, Set.of()));
    }

    @Test
    void medailleAjouteeALaMemeLigne() {
        assertEquals("PAS 100.000 5.000 MED d'§fArgent 90", ligne(105_000, 100_000, Set.of(0)));
    }

    @Test
    void medailleAtteinteParCetteArriveeNEstPasProposee() {
        // 80 s atteint bronze et argent (données juste après) : reste l'or
        assertEquals("BATTU 80.000 20.000 MED d'§eOr 60.500", ligne(80_000, 100_000, Set.of()));
    }

    @Test
    void toutesLesMedaillesObtenues() {
        assertEquals("PAS 50.000 1.000", ligne(51_000, 50_000, Set.of(0, 1, 2)));
        assertEquals("", ligne(51_000, -1, Set.of(0, 1, 2)));
    }

    @Test
    void medailleInvalideIgnoree() {
        List<Medal> medailles = List.of(new Medal("&6Bronze", 0, List.of()));
        assertNull(ArriveeRecord.prochaineMedaille(medailles, 70_000, p -> false));
    }

    @Test
    void laPlusFacileEstCelleDuTempsMaximalLePlusLong() {
        // l'ordre de la liste ne compte pas : or d'abord, bronze ensuite
        List<Medal> medailles = List.of(new Medal("Or", 60_000, List.of()), new Medal("Bronze", 120_000, List.of()));
        assertEquals("Bronze", ArriveeRecord.prochaineMedaille(medailles, 130_000, p -> false).name());
        assertEquals("Or", ArriveeRecord.prochaineMedaille(medailles, 130_000, p -> p == 1).name());
    }

    @Test
    void deOuDApostrophe() {
        assertEquals("d'", ArriveeRecord.de("Or"));
        assertEquals("d'", ArriveeRecord.de("Émeraude"));
        assertEquals("de ", ArriveeRecord.de("Bronze"));
        assertEquals("de ", ArriveeRecord.de(""));
        assertEquals("de ", ArriveeRecord.de(null));
    }

    @Test
    void seuilRondOuAvecDecimales() {
        assertEquals("90", ArriveeRecord.seuil(90_000));
        assertEquals("62.500", ArriveeRecord.seuil(62_500));
    }
}
