package org.Cry_Legende.sHParkour.infini;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Choix du bloc suivant d'un parcours infini. Le bloc est à {@code r} blocs du précédent sur l'axe X ou Z (r = 2 laisse un bloc
 * de vide), au même niveau, un cran plus haut ou un cran plus bas ; jamais deux montées de suite, ni de dénivelé au-delà de
 * quatre blocs d'écart, ni de montée au-delà de {@code sauts.montee-max}. Chaque candidat reçoit une note : l'un des six blocs au-dessus et en dessous doit être libre, la direction
 * où regarde le joueur est tirée au sort un peu plus rarement que les côtés, le demi-tour est le moins probable, on s'éloigne des
 * parois de la zone et des blocs des autres joueurs (à {@code distance-autres-joueurs} blocs au moins, autant que possible). Le meilleur candidat gagne, au hasard entre égaux.
 * <p>
 * Pur calcul : le monde est lu par {@code libre}, le hasard est passé en paramètre (tests).
 */
public final class GenerateurSauts {

    private GenerateurSauts() {
    }

    /** Ce dont le calcul a besoin pour choisir le bloc qui suit {@code depuis}. */
    public record Contexte(Zone zone, Bloc depuis, Bloc avant, float yaw, int score, Difficulte difficulte,
                           ReglesInfini.Ecart[] ecarts, int monteeMax, int[] departs, List<Bloc> autres, int distanceAutres,
                           Predicate<Bloc> libre, Random hasard) {
    }

    /** Un bloc candidat et sa note ; une note négative veut dire qu'un bloc réel gêne ou que le bloc sort de la zone. */
    public record Choix(Bloc bloc, int note) {
    }

    /**
     * Le départ d'une partie sur une plateforme : son centre, les autres blocs qui la forment, le premier bloc à atteindre, droit
     * devant, et la direction où tourner le joueur pour qu'il le voie.
     */
    public record Plateforme(Bloc centre, List<Bloc> autour, Bloc premier, float yaw) {
    }

    /** Difficulté réellement appliquée : celle de la zone, ou celle que le score a atteint si la zone est progressive. */
    public static Difficulte difficulte(Difficulte zone, int score, int[] departs) {
        if (zone != Difficulte.PROGRESSIVE) {
            return zone;
        }
        Difficulte d = Difficulte.FACILE;
        if (score >= departs[0]) d = Difficulte.MOYEN;
        if (score >= departs[1]) d = Difficulte.DIFFICILE;
        if (score >= departs[2]) d = Difficulte.EXPERT;
        return d;
    }

    public static ReglesInfini.Ecart ecart(Difficulte difficulte, int score, ReglesInfini.Ecart[] ecarts, int[] departs) {
        return ecarts[difficulte(difficulte, score, departs).ordinal()];
    }

    /** Les quatre directions : x, z et l'angle de vue qui les regarde. */
    private static final int[][] SENS = {{0, 1, 0}, {-1, 0, 90}, {0, -1, 180}, {1, 0, -90}};

    /**
     * Une plateforme de {@code rayon} blocs autour de son centre, tirée au hasard loin des parois, et le premier bloc à {@code ecart}
     * de son bord : devant le joueur si la place est libre, sinon sur un côté, en dernier derrière lui. {@code null} si la zone n'a
     * la place nulle part.
     */
    public static Plateforme plateforme(Zone zone, int rayon, float yaw, int ecart, List<Bloc> autres, int distanceAutres,
                                        Predicate<Bloc> libre, Random hasard) {
        int devant = Math.floorMod(Math.round(normaliser(yaw) / 90f), 4);
        int cote = hasard.nextBoolean() ? 1 : 3;
        int[] ordre = {devant, (devant + cote) % 4, (devant + 4 - cote) % 4, (devant + 2) % 4};
        int marge = Math.min(8, zone.plusPetitCote() / 3);
        for (int essai = 0; essai < 80; essai++) {
            Bloc centre = zone.auHasard(hasard, marge);
            // Loin des autres joueurs tant qu'il reste des essais
            if (essai < 60 && autres.stream().anyMatch(a -> a.distance(centre) < distanceAutres + rayon)) {
                continue;
            }
            List<Bloc> autour = new ArrayList<>();
            boolean place = true;
            for (int dx = -rayon; dx <= rayon && place; dx++) {
                for (int dz = -rayon; dz <= rayon && place; dz++) {
                    Bloc b = centre.decale(dx, 0, dz);
                    place = colonneLibre(b, libre);
                    if (dx != 0 || dz != 0) {
                        autour.add(b);
                    }
                }
            }
            if (!place) {
                continue;
            }
            for (int i : ordre) {
                Bloc premier = centre.decale(SENS[i][0] * (rayon + ecart), 0, SENS[i][1] * (rayon + ecart));
                if (zone.contient(premier) && colonneLibre(premier, libre)) {
                    return new Plateforme(centre, List.copyOf(autour), premier, SENS[i][2]);
                }
            }
        }
        return null;
    }

    /** Les six blocs d'une colonne (deux dessous, le bloc, trois dessus) sont libres : le joueur y saute et s'y tient sans rien toucher. */
    private static boolean colonneLibre(Bloc bloc, Predicate<Bloc> libre) {
        for (int dy = -2; dy <= 3; dy++) {
            if (!libre.test(bloc.decale(0, dy, 0))) {
                return false;
            }
        }
        return true;
    }

    public static Choix suivant(Contexte c) {
        ReglesInfini.Ecart ecart = ecart(c.difficulte(), c.score(), c.ecarts(), c.departs());
        int maxY = 1;
        int r = entre(c.hasard(), ecart.min(), ecart.max());
        if (r > 4) {
            maxY = 0;
        }
        if (r >= 5) {
            r = 5;
            maxY = 0;
        }
        // Deux montées de suite : pas de dénivelé cette fois
        if (c.avant() != null && c.depuis().y() - c.avant().y() > 0) {
            maxY = 0;
        }
        // Monter de trop loin demande de l'élan : interdit au-delà de l'écart choisi
        int haut = r > c.monteeMax() ? 0 : maxY;
        Bloc d = c.depuis();
        List<Bloc> candidats = new ArrayList<>(13);
        candidats.add(d.decale(r, 0, 0));
        candidats.add(d.decale(-r, 0, 0));
        candidats.add(d.decale(r, haut, 0));
        candidats.add(d.decale(-r, haut, 0));
        candidats.add(d.decale(r, -maxY, 0));
        candidats.add(d.decale(-r, -maxY, 0));
        candidats.add(d.decale(0, haut, r));
        candidats.add(d.decale(0, -maxY, r));
        candidats.add(d.decale(0, haut, -r));
        candidats.add(d.decale(0, -maxY, -r));
        candidats.add(d.decale(0, 0, r));
        candidats.add(d.decale(0, 0, -r));

        Map<Bloc, Integer> notes = new HashMap<>();
        Map<Bloc, Boolean> vus = new HashMap<>();
        Predicate<Bloc> libre = b -> vus.computeIfAbsent(b, c.libre()::test);
        List<Bloc> distincts = new ArrayList<>();
        for (Bloc candidat : candidats) {
            if (notes.containsKey(candidat)) {
                continue;
            }
            notes.put(candidat, note(candidat, c, libre));
            distincts.add(candidat);
        }
        int meilleure = Integer.MIN_VALUE;
        for (Bloc candidat : distincts) {
            meilleure = Math.max(meilleure, notes.get(candidat));
        }
        List<Bloc> ex = new ArrayList<>();
        for (Bloc candidat : distincts) {
            if (notes.get(candidat) == meilleure) {
                ex.add(candidat);
            }
        }
        return new Choix(ex.get(c.hasard().nextInt(ex.size())), meilleure);
    }

    /** Note d'un candidat (10 au départ). */
    static int note(Bloc bloc, Contexte c, Predicate<Bloc> libre) {
        int note = 10;
        // Les six blocs de la colonne (deux dessous, le bloc, trois dessus) doivent être libres
        boolean gene = false;
        for (int dy = -2; dy <= 3; dy++) {
            if (!libre.test(bloc.decale(0, dy, 0))) {
                gene = true;
                note -= 50;
            }
        }
        if (gene) {
            return note;
        }
        note += direction(bloc, c.depuis(), c.yaw(), c.hasard());

        // Les blocs des autres joueurs : on reste à plus de sept blocs d'eux autant que possible
        if (!c.autres().isEmpty()) {
            double plusProche = Double.MAX_VALUE;
            for (Bloc autre : c.autres()) {
                plusProche = Math.min(plusProche, bloc.distance(autre));
            }
            long penalite = c.distanceAutres() - Math.round(plusProche);
            if (penalite > 0) {
                note -= (int) penalite;
            }
        }

        // Les parois de la zone
        int d = (int) Math.round(c.zone().distanceParoi(bloc));
        if (!c.zone().contient(bloc)) {
            d = Math.abs(d) * -1;
            note = -10;
        }
        if (d <= 0) {
            d -= 10;
        }
        if (d < 7 && d >= 0) {
            note -= 7 - d;
        } else if (d < 0) {
            note += d;
        }
        return note;
    }

    /**
     * Bonus ou malus selon la direction du saut par rapport à celle où regarde le joueur : devant, un tirage de -10 à +1 ; sur les
     * côtés -3 ; demi-tour -7.
     */
    static int direction(Bloc bloc, Bloc depuis, float yaw, Random hasard) {
        int xc = depuis.x() - bloc.x();
        int zc = depuis.z() - bloc.z();
        // Direction du saut, dans le repère où le regard vers le sud vaut 0, l'est 90, le nord 180 et l'ouest -90
        float saut;
        if (zc > 0 && xc == 0) saut = 180f;
        else if (xc < 0 && zc == 0) saut = 90f;
        else if (zc < 0 && xc == 0) saut = 0f;
        else if (xc > 0 && zc == 0) saut = -90f;
        else return 0;
        float regard = -normaliser(yaw);
        float[] cardinaux = {0f, 90f, 180f, -180f, -90f};
        int idx = 0;
        float distance = Math.abs(cardinaux[0] - regard);
        for (int i = 1; i < cardinaux.length; i++) {
            float candidate = Math.abs(cardinaux[i] - regard);
            if (candidate < distance) {
                idx = i;
                distance = candidate;
            }
        }
        float ecart = Math.abs(saut - cardinaux[idx]);
        if (ecart > 180f) {
            ecart = 360f - ecart;
        }
        if (ecart < 1f) {
            return entre(hasard, -10, 1);
        }
        return ecart < 135f ? -3 : -7;
    }

    /** Ramène un angle de visée dans ]-180 ; 180]. */
    static float normaliser(float yaw) {
        float a = yaw % 360f;
        if (a < 0f) a += 360f;
        if (a > 180f) a -= 360f;
        return a;
    }

    private static int entre(Random hasard, int min, int max) {
        return min >= max ? min : min + hasard.nextInt(max - min + 1);
    }
}
