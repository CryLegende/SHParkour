package org.Cry_Legende.sHParkour.utils;

/**
 * Codes couleur « à l'ancienne » (&amp;a, &amp;l…) des fichiers de config, convertis sans passer par {@code org.bukkit.ChatColor}
 * (déprécié). Mêmes règles que lui : « &amp; » suivi d'un code (0-9, a-f, k-o, r, x, majuscule ou minuscule) devient « § » + le
 * code en minuscule ; le retrait enlève « § » et son code.
 */
public final class Couleurs {

    private static final char SECTION = '\u00A7';
    private static final String CODES = "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx";

    private Couleurs() {
    }

    /** Remplace les codes « &amp;x » par « §x ». */
    public static String colorer(String texte) {
        if (texte == null) {
            return null;
        }
        char[] lettres = texte.toCharArray();
        for (int i = 0; i < lettres.length - 1; i++) {
            if (lettres[i] == '&' && CODES.indexOf(lettres[i + 1]) > -1) {
                lettres[i] = SECTION;
                lettres[i + 1] = Character.toLowerCase(lettres[i + 1]);
            }
        }
        return new String(lettres);
    }

    /** Retire les codes « §x ». */
    public static String retirer(String texte) {
        if (texte == null) {
            return null;
        }
        StringBuilder sortie = new StringBuilder(texte.length());
        for (int i = 0; i < texte.length(); i++) {
            char c = texte.charAt(i);
            if (c == SECTION && i + 1 < texte.length() && CODES.indexOf(texte.charAt(i + 1)) > -1) {
                i++;
            } else {
                sortie.append(c);
            }
        }
        return sortie.toString();
    }
}
