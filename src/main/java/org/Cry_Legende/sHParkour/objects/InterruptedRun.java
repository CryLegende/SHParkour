package org.Cry_Legende.sHParkour.objects;

import java.util.List;

/**
 * Course coupée par une déconnexion ou un arrêt du serveur, que le joueur peut reprendre à son dernier checkpoint. Le chrono ne
 * s'arrête pas pendant son absence : les dates sont à l'horloge du système (ms), la seule qui survit à un redémarrage.
 * Rien de Bukkit : la logique se teste seule.
 *
 * @param parkour     nom interne du parcours
 * @param displayName nom affiché, pour en parler même quand le parcours n'est pas chargé
 * @param layout      points du parcours au moment de la coupure ({@link Parkour#getLayout()}) : changés depuis, rien à reprendre
 * @param passages    temps à chaque checkpoint franchi, dans l'ordre ; au moins un
 * @param startedAt   départ de la course
 * @param expiresAt   dernier moment pour la reprendre
 */
public record InterruptedRun(String parkour, String displayName, String layout, List<Long> passages, long startedAt, long expiresAt) {

    /** Dernier checkpoint atteint, à partir de 0. */
    public int checkpoint() {
        return passages.size() - 1;
    }

    /** Temps de la course à cet instant, absence comprise. */
    public long elapsed(long now) {
        return now - startedAt;
    }

    /** Temps qu'il reste pour la reprendre ; 0 ou moins : trop tard. */
    public long remaining(long now) {
        return expiresAt - now;
    }

    /**
     * Dernier moment pour reprendre une course coupée à {@code now} : après le délai, et jamais au-delà du temps maximal du parcours.
     *
     * @param maxTime temps maximal du parcours, 0 s'il n'en a pas
     */
    public static long expiry(long startedAt, long now, long delay, long maxTime) {
        return maxTime > 0 ? Math.min(now + delay, startedAt + maxTime) : now + delay;
    }
}
