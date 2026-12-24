package org.Cry_Legende.sHParkour.utils;

import java.util.Locale;

public class TimeUtil {

    /**
     * Formate les millisecondes en un total de secondes avec 3 décimales (ex: 123.456).
     *
     * @param millis Le temps en millisecondes.
     * @return Le temps formaté en String, ou "N/A" si invalide.
     */
    public static String formatTime(long millis) {
        if (millis < 0) return "N/A";

        // On convertit les millisecondes en secondes (double pour garder la précision)
        double seconds = millis / 1000.0;

        // On formate le double pour avoir exactement 3 décimales
        return String.format(Locale.ROOT, "%.3f", seconds);
    }

    /**
     * Un temps à lire d'un coup d'œil, avec son unité : « 58,42 s » sous la minute, « 5 min 12,45 s » au-delà.
     *
     * @param millis Le temps en millisecondes, négatif quand il n'y en a pas.
     * @param aucun  Texte rendu sans temps.
     * @param court  Format sous la minute ({s} secondes).
     * @param longue Format à partir d'une minute ({m} minutes, {s} secondes).
     */
    public static String duree(long millis, String aucun, String court, String longue) {
        if (millis < 0) {
            return aucun;
        }
        long centiemes = millis / 10;
        String secondes = String.format(Locale.FRANCE, "%.2f", (centiemes % 6000) / 100.0);
        return (centiemes < 6000 ? court : longue).replace("{m}", String.valueOf(centiemes / 6000)).replace("{s}", secondes);
    }

    /** Un temps qui reste, en secondes entières (« 45 s », « 9 min 56 s »), avec les mêmes formats que {@link #duree}. */
    public static String decompte(long millis, String court, String longue) {
        long secondes = Math.max(0, millis) / 1000;
        return (secondes < 60 ? court : longue).replace("{m}", String.valueOf(secondes / 60)).replace("{s}", String.valueOf(secondes % 60));
    }
}
