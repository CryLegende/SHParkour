package org.Cry_Legende.sHParkour.infini;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GenerateurSautsTest {

    private static final ReglesInfini.Ecart[] ECARTS = {
        new ReglesInfini.Ecart(2, 2), new ReglesInfini.Ecart(2, 3), new ReglesInfini.Ecart(3, 4), new ReglesInfini.Ecart(4, 5),
        new ReglesInfini.Ecart(2, 2)};
    private static final int[] DEPARTS = {10, 30, 70};
    private static final Zone ZONE = new Zone("secret", "spawn", new Bloc(-36, 115, -11), new Bloc(-6, 137, 24), null, Difficulte.PROGRESSIVE, 0);

    private static GenerateurSauts.Choix pas(Bloc depuis, Bloc avant, int score, Difficulte d, Random hasard, java.util.function.Predicate<Bloc> libre,
                                            List<Bloc> autres, float yaw) {
        return GenerateurSauts.suivant(new GenerateurSauts.Contexte(ZONE, depuis, avant, yaw, score, d, ECARTS, 4, DEPARTS, autres, 7, libre, hasard));
    }

    @Test
    void chaqueSautEstFaisableEtDansLaZone() {
        Random hasard = new Random(42);
        for (Difficulte d : Difficulte.values()) {
            Bloc avant = null;
            Bloc depuis = new Bloc(-21, 126, 6);
            int montees = 0;
            for (int i = 0; i < 4000; i++) {
                var choix = pas(depuis, avant, i, d, hasard, b -> true, List.of(), hasard.nextFloat() * 360f - 180f);
                Bloc b = choix.bloc();
                int dx = Math.abs(b.x() - depuis.x());
                int dz = Math.abs(b.z() - depuis.z());
                int dy = b.y() - depuis.y();
                // Un seul axe, jamais de saut en diagonale
                assertTrue((dx == 0) != (dz == 0), "axe : " + depuis + " -> " + b);
                int r = dx + dz;
                var ecart = GenerateurSauts.ecart(d, i, ECARTS, DEPARTS);
                assertTrue(r >= ecart.min() && r <= Math.min(5, ecart.max()), "écart " + r + " hors de " + ecart + " en " + d);
                assertTrue(Math.abs(dy) <= 1, "dénivelé " + dy);
                if (dy != 0) {
                    assertTrue(r <= 4, "dénivelé avec un écart de " + r);
                }
                if (avant != null && depuis.y() - avant.y() > 0) {
                    assertEquals(0, dy, "deux montées de suite");
                }
                assertTrue(ZONE.contient(b), "hors de la zone : " + b + " (note " + choix.note() + ")");
                if (dy > 0) montees++;
                avant = depuis;
                depuis = b;
            }
            assertTrue(montees > 0, "aucune montée en " + d);
        }
    }

    @Test
    void laDifficulteProgressiveMonteAvecLeScore() {
        assertEquals(ECARTS[Difficulte.FACILE.ordinal()], GenerateurSauts.ecart(Difficulte.PROGRESSIVE, 0, ECARTS, DEPARTS));
        assertEquals(ECARTS[Difficulte.FACILE.ordinal()], GenerateurSauts.ecart(Difficulte.PROGRESSIVE, 9, ECARTS, DEPARTS));
        assertEquals(ECARTS[Difficulte.MOYEN.ordinal()], GenerateurSauts.ecart(Difficulte.PROGRESSIVE, 10, ECARTS, DEPARTS));
        assertEquals(ECARTS[Difficulte.DIFFICILE.ordinal()], GenerateurSauts.ecart(Difficulte.PROGRESSIVE, 30, ECARTS, DEPARTS));
        assertEquals(ECARTS[Difficulte.EXPERT.ordinal()], GenerateurSauts.ecart(Difficulte.PROGRESSIVE, 70, ECARTS, DEPARTS));
        assertEquals(ECARTS[Difficulte.MOYEN.ordinal()], GenerateurSauts.ecart(Difficulte.MOYEN, 500, ECARTS, DEPARTS));
    }

    @Test
    void unBlocReelSurLaColonneEcarteLeCandidat() {
        Random hasard = new Random(7);
        Bloc depuis = new Bloc(-21, 126, 6);
        // Tout ce qui est à l'est est plein : jamais un candidat à l'est tant qu'un autre est libre
        for (int i = 0; i < 500; i++) {
            var choix = pas(depuis, null, 0, Difficulte.FACILE, hasard, b -> b.x() <= depuis.x() + 1, List.of(), 0f);
            assertTrue(choix.bloc().x() <= depuis.x() + 1, "bloc dans un mur : " + choix.bloc());
            assertTrue(choix.note() > 0);
        }
    }

    @Test
    void leDemiTourEstLeMoinsProbable() {
        Random hasard = new Random(3);
        Bloc depuis = new Bloc(-21, 126, 6);
        // Regard vers le sud (yaw 0) : le bloc suivant est rarement au nord
        int nord = 0;
        int sud = 0;
        for (int i = 0; i < 4000; i++) {
            var choix = pas(depuis, null, 0, Difficulte.FACILE, hasard, b -> true, List.of(), 0f);
            if (choix.bloc().z() < depuis.z()) nord++;
            if (choix.bloc().z() > depuis.z()) sud++;
        }
        assertTrue(nord < sud, "nord " + nord + " sud " + sud);
        assertTrue(nord < 4000 / 8, "demi-tour trop fréquent : " + nord);
    }

    @Test
    void lesBlocsDesAutresJoueursSontEvites() {
        Random hasard = new Random(11);
        Bloc depuis = new Bloc(-21, 126, 6);
        List<Bloc> autres = List.of(new Bloc(-19, 126, 6), new Bloc(-19, 127, 6), new Bloc(-19, 125, 6));
        int proches = 0;
        for (int i = 0; i < 1000; i++) {
            var choix = pas(depuis, null, 0, Difficulte.FACILE, hasard, b -> true, autres, 0f);
            if (choix.bloc().distance(autres.get(0)) < 2.5) proches++;
        }
        assertEquals(0, proches);
    }

    @Test
    void laCleDeBlocEstUniqueMemeEnNegatif() {
        Set<Long> cles = new HashSet<>();
        List<Bloc> blocs = new ArrayList<>();
        for (int x = -40; x <= 40; x += 3) {
            for (int z = -40; z <= 40; z += 3) {
                for (int y = -64; y <= 320; y += 17) {
                    blocs.add(new Bloc(x, y, z));
                    cles.add(Bloc.cle(x, y, z));
                }
            }
        }
        assertEquals(blocs.size(), cles.size());
    }

    @Test
    void lesNomsDeDifficulteSeLisentEnFrancaisEtEnAnglais() {
        assertEquals(Difficulte.PROGRESSIVE, Difficulte.lire("BALANCED"));
        assertEquals(Difficulte.PROGRESSIVE, Difficulte.lire("progressive"));
        assertEquals(Difficulte.EXPERT, Difficulte.lire(" Expert "));
        assertEquals(Difficulte.FACILE, Difficulte.lire("easy"));
        assertNull(Difficulte.lire("impossible"));
        assertNull(Difficulte.lire(null));
    }
}
