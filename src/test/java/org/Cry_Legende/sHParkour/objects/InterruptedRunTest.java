package org.Cry_Legende.sHParkour.objects;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Une course coupée se reprend pendant le délai, jamais au-delà du temps maximal du parcours, et son chrono n'a pas cessé de tourner. */
class InterruptedRunTest {

    private static final long MINUTE = 60_000L;
    private static final long DEPART = 1_766_600_000_000L;

    @Test
    void leDelaiCourtDepuisLaCoupure() {
        long coupure = DEPART + 5 * MINUTE;
        assertEquals(coupure + 10 * MINUTE, InterruptedRun.expiry(DEPART, coupure, 10 * MINUTE, 40 * MINUTE));
    }

    @Test
    void jamaisAuDelaDuTempsMaximal() {
        long coupure = DEPART + 35 * MINUTE;
        assertEquals(DEPART + 40 * MINUTE, InterruptedRun.expiry(DEPART, coupure, 10 * MINUTE, 40 * MINUTE));
        // Temps déjà épuisé : plus rien à reprendre
        long apres = DEPART + 41 * MINUTE;
        assertTrue(InterruptedRun.expiry(DEPART, apres, 10 * MINUTE, 40 * MINUTE) <= apres);
    }

    @Test
    void sansTempsMaximalSeulLeDelaiCompte() {
        long coupure = DEPART + 300 * MINUTE;
        assertEquals(coupure + 10 * MINUTE, InterruptedRun.expiry(DEPART, coupure, 10 * MINUTE, 0));
    }

    @Test
    void lAbsenceCompteDansLeChrono() {
        InterruptedRun course = new InterruptedRun("usine", "Usine", "5f3a", List.of(6_420L, 13_980L), DEPART, DEPART + 12 * MINUTE);
        assertEquals(1, course.checkpoint());
        assertEquals(9 * MINUTE, course.elapsed(DEPART + 9 * MINUTE));
        assertEquals(3 * MINUTE, course.remaining(DEPART + 9 * MINUTE));
        assertTrue(course.remaining(DEPART + 12 * MINUTE) <= 0);
    }
}
