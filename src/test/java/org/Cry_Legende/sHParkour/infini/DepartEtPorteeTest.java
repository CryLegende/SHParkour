package org.Cry_Legende.sHParkour.infini;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Le départ sur une plateforme, et des sauts que tout joueur peut faire, même en s'arrêtant sur chaque bloc. */
class DepartEtPorteeTest {

    /** Les réglages du lobby : quatre blocs d'écart au plus, trois quand il faut monter. */
    private static final ReglesInfini.Ecart[] ECARTS = {
        new ReglesInfini.Ecart(2, 2), new ReglesInfini.Ecart(2, 3), new ReglesInfini.Ecart(3, 4), new ReglesInfini.Ecart(4, 4),
        new ReglesInfini.Ecart(2, 2)};
    private static final int MONTEE_MAX = 3;
    private static final int[] DEPARTS = {10, 30, 70};
    private static final Zone ZONE = new Zone("lobby", "world", new Bloc(-32, 112, -32), new Bloc(32, 136, 32), null, Difficulte.PROGRESSIVE, 0);

    /**
     * Distance parcourue par un joueur parti à l'arrêt du fond de son bloc, jusqu'à l'instant où ses pieds repassent la hauteur visée :
     * course, saut avec élan, puis chute, comme dans le jeu. {@code course} : la longueur qu'il a pour courir.
     */
    static double portee(int denivele, double course) {
        double mieux = 0;
        for (int k = 0; k < 40; k++) {
            double x = 0;
            double v = 0;
            for (int i = 0; i < k; i++) {
                v += 0.1274;
                x += v;
                v *= 0.546;
            }
            if (x > course) {
                break;
            }
            double vy = 0.42;
            double y = 0;
            v += 0.2 + 0.1274;
            boolean auSol = true;
            while (y > -5) {
                double avant = y;
                x += v;
                y += vy;
                v = v * (auSol ? 0.546 : 0.91) + 0.02548;
                auSol = false;
                vy = (vy - 0.08) * 0.98;
                if (vy < 0 && y <= denivele) {
                    if (avant >= denivele) {
                        mieux = Math.max(mieux, x);
                    }
                    break;
                }
            }
        }
        return mieux;
    }

    @Test
    void chaqueSautDuLobbySeFaitALArret() {
        Random hasard = new Random(5);
        // Le centre du joueur va d'un bord à l'autre de son bloc : 1,6 bloc de course, et autant de blocs à franchir que l'écart
        double[] portees = {portee(-1, 1.6), portee(0, 1.6), portee(1, 1.6)};
        Set<String> vus = new HashSet<>();
        for (int partie = 0; partie < 40; partie++) {
            Bloc avant = null;
            Bloc depuis = new Bloc(0, 124, 0);
            for (int score = 0; score < 300; score++) {
                Bloc b = GenerateurSauts.suivant(new GenerateurSauts.Contexte(ZONE, depuis, avant, hasard.nextFloat() * 360f - 180f, score,
                    Difficulte.PROGRESSIVE, ECARTS, MONTEE_MAX, DEPARTS, List.of(), 7, x -> true, hasard)).bloc();
                int ecart = Math.abs(b.x() - depuis.x()) + Math.abs(b.z() - depuis.z());
                int denivele = b.y() - depuis.y();
                double marge = portees[denivele + 1] - ecart;
                assertTrue(marge > 0.9, "écart " + ecart + ", dénivelé " + denivele + " : il reste " + marge + " bloc");
                assertTrue(ZONE.contient(b), "hors de la zone : " + b);
                vus.add(ecart + "/" + denivele);
                avant = depuis;
                depuis = b;
            }
        }
        assertEquals(Set.of("2/-1", "2/0", "2/1", "3/-1", "3/0", "3/1", "4/-1", "4/0"), vus);
    }

    @Test
    void laPorteeDitCeQueLeJeuPermet() {
        // Un saut de cinq blocs au même niveau ne passe pas à l'arrêt, il passe avec trois blocs de course
        assertTrue(portee(0, 1.6) < 5);
        assertTrue(portee(0, 3.6) > 5);
        assertTrue(portee(1, 1.6) - 4 < 0.2);
    }

    @Test
    void laPlateformeEstLibreEtLePremierBlocDevant() {
        Random hasard = new Random(9);
        List<Bloc> autres = List.of(new Bloc(10, 124, 10), new Bloc(-12, 122, 4));
        for (int i = 0; i < 3000; i++) {
            float yaw = hasard.nextFloat() * 720f - 360f;
            GenerateurSauts.Plateforme p = GenerateurSauts.plateforme(ZONE, 1, yaw, 2, autres, 7, b -> true, hasard);
            assertNotNull(p);
            assertEquals(8, p.autour().size());
            Set<Bloc> tous = new HashSet<>(p.autour());
            tous.add(p.centre());
            tous.add(p.premier());
            assertEquals(10, tous.size());
            tous.forEach(b -> assertTrue(ZONE.contient(b), "hors de la zone : " + b));
            // Un bloc de vide entre le bord de la plateforme et le premier bloc
            assertEquals(3, Math.abs(p.premier().x() - p.centre().x()) + Math.abs(p.premier().z() - p.centre().z()));
            assertEquals(p.centre().y(), p.premier().y());
            // Le regard suit la direction du premier bloc, la plus proche de celle qu'avait le joueur
            double rad = Math.toRadians(p.yaw());
            assertEquals(p.premier().x() - p.centre().x(), Math.round(-Math.sin(rad) * 3));
            assertEquals(p.premier().z() - p.centre().z(), Math.round(Math.cos(rad) * 3));
            float tourne = Math.abs(GenerateurSauts.normaliser(p.yaw() - yaw));
            assertTrue(tourne <= 45.01f, "regard tourné de " + tourne + " depuis " + yaw);
            for (Bloc a : autres) {
                assertTrue(a.distance(p.centre()) >= 8, "trop près d'un autre joueur");
            }
        }
    }

    @Test
    void sansPlaceDevantLePremierBlocPasseSurUnCote() {
        Random hasard = new Random(2);
        // Tout est plein au sud de z = 0 : un joueur tourné vers le sud et posé au bord part ailleurs
        int cotes = 0;
        for (int i = 0; i < 2000; i++) {
            GenerateurSauts.Plateforme p = GenerateurSauts.plateforme(ZONE, 1, 0f, 2, List.of(), 7, b -> b.z() < 0, hasard);
            assertNotNull(p);
            assertTrue(p.premier().z() < 0 && p.centre().z() + 1 < 0);
            if (p.yaw() != 0f) {
                cotes++;
            }
        }
        assertTrue(cotes > 0);
        assertNull(GenerateurSauts.plateforme(ZONE, 1, 0f, 2, List.of(), 7, b -> false, hasard));
    }

    @Test
    void leSonDuSautMontePendantDixSauts() {
        assertEquals(0.5f, ReglesInfini.hauteurDuSaut(1), 1e-4);
        assertEquals(2f, ReglesInfini.hauteurDuSaut(10), 1e-4);
        assertEquals(0.5f, ReglesInfini.hauteurDuSaut(11), 1e-4);
        for (int s = 2; s <= 10; s++) {
            assertTrue(ReglesInfini.hauteurDuSaut(s) > ReglesInfini.hauteurDuSaut(s - 1));
        }
    }
}
