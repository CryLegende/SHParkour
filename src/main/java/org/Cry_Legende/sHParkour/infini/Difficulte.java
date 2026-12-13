package org.Cry_Legende.sHParkour.infini;

import java.util.Locale;

/**
 * Difficulté d'une zone. Les quatre premières fixent l'écart entre deux blocs (réglé dans config.yml, {@code infini.sauts}) ;
 * {@link #PROGRESSIVE} commence facile et monte avec le score du joueur ({@code infini.progression}).
 */
public enum Difficulte {
    FACILE, MOYEN, DIFFICILE, EXPERT, PROGRESSIVE;

    /** Lit un nom (français ou anglais, majuscules ou non). Rend {@code null} s'il est inconnu. */
    public static Difficulte lire(String nom) {
        if (nom == null) {
            return null;
        }
        return switch (nom.strip().toLowerCase(Locale.ROOT)) {
            case "facile", "easy" -> FACILE;
            case "moyen", "medium" -> MOYEN;
            case "difficile", "hard" -> DIFFICILE;
            case "expert" -> EXPERT;
            case "progressive", "progressif", "balanced" -> PROGRESSIVE;
            default -> null;
        };
    }

    /** Nom écrit dans infini.yml. */
    public String nom() {
        return name().toLowerCase(Locale.ROOT);
    }
}
