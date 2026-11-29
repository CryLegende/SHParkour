package org.Cry_Legende.sHParkour.objects;

import org.Cry_Legende.sHParkour.utils.TimeUtil;
import org.bukkit.ChatColor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.IntPredicate;

/**
 * La ligne affichée sous l'arrivée d'un parcours : le record battu (ou la distance qui reste pour le battre) et la médaille
 * la plus facile que le joueur n'a pas encore. Rien de Bukkit à part les codes couleur : la logique se teste seule.
 */
public final class ArriveeRecord {

    /**
     * Textes de messages.yml, codes couleur déjà traduits.
     * Variables : {time} temps de l'arrivée, {record} meilleur temps, {ecart} écart en secondes, {medal} nom de la médaille
     * avec sa couleur, {de} « de » ou « d' » devant ce nom, {seuil} temps à faire en secondes.
     */
    public record Textes(String battu, String nonBattu, String medaille) {
    }

    private static final String VOYELLES = "aeiouyàâäéèêëîïôöùûüœ";

    private ArriveeRecord() {
    }

    /**
     * Ligne à envoyer au joueur, vide s'il n'y a rien à lui dire (première arrivée sur un parcours sans médaille à prendre).
     *
     * @param timeMs         temps de cette arrivée
     * @param previousBestMs son record avant cette arrivée, -1 s'il n'en avait pas
     * @param medals         médailles du parcours
     * @param obtenue        médaille (position) que le joueur a déjà
     */
    public static String ligne(long timeMs, long previousBestMs, List<Medal> medals, IntPredicate obtenue, Textes textes) {
        StringBuilder ligne = new StringBuilder();
        if (previousBestMs >= 0) {
            if (timeMs < previousBestMs) {
                ligne.append(textes.battu()
                    .replace("{time}", TimeUtil.formatTime(timeMs))
                    .replace("{ecart}", TimeUtil.formatTime(previousBestMs - timeMs)));
            } else {
                ligne.append(textes.nonBattu()
                    .replace("{record}", TimeUtil.formatTime(previousBestMs))
                    .replace("{ecart}", TimeUtil.formatTime(timeMs - previousBestMs)));
            }
        }
        Medal prochaine = prochaineMedaille(medals, timeMs, obtenue);
        if (prochaine != null) {
            if (ligne.length() > 0) {
                ligne.append(' ');
            }
            String nom = ChatColor.translateAlternateColorCodes('&', prochaine.name());
            ligne.append(textes.medaille()
                .replace("{de}", de(ChatColor.stripColor(nom)))
                .replace("{medal}", nom)
                .replace("{seuil}", seuil(prochaine.maxTimeMs())));
        }
        return ligne.toString();
    }

    /**
     * Médaille la plus facile (le temps maximal le plus long) que le joueur n'a pas et que cette arrivée n'atteint pas : celles
     * qu'elle atteint lui sont données tout de suite après. Null s'il n'en reste aucune.
     */
    @Nullable
    public static Medal prochaineMedaille(List<Medal> medals, long timeMs, IntPredicate obtenue) {
        Medal prochaine = null;
        for (int position = 0; position < medals.size(); position++) {
            Medal medal = medals.get(position);
            if (!medal.valid() || obtenue.test(position) || timeMs <= medal.maxTimeMs()) {
                continue;
            }
            if (prochaine == null || medal.maxTimeMs() > prochaine.maxTimeMs()) {
                prochaine = medal;
            }
        }
        return prochaine;
    }

    /** « d' » devant une voyelle (Or, Argent), « de » sinon (Bronze, Platine). */
    static String de(@Nullable String nomSansCouleur) {
        if (nomSansCouleur != null) {
            String nom = nomSansCouleur.strip();
            if (!nom.isEmpty() && VOYELLES.indexOf(Character.toLowerCase(nom.charAt(0))) >= 0) {
                return "d'";
            }
        }
        return "de ";
    }

    /** Temps maximal d'une médaille : « 90 » quand c'est un nombre rond de secondes, « 62.500 » sinon. */
    static String seuil(long maxTimeMs) {
        return maxTimeMs % 1000 == 0 ? String.valueOf(maxTimeMs / 1000) : TimeUtil.formatTime(maxTimeMs);
    }
}
