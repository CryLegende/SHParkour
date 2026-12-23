package org.Cry_Legende.sHParkour.objects;

import java.util.List;
import java.util.function.LongFunction;

/**
 * La suite de la ligne d'un checkpoint : le temps de la course à ce point, et l'écart avec le record du joueur au même point.
 * Rien de Bukkit : la logique se teste seule.
 */
public final class PassageCheckpoint {

    /** Textes de messages.yml, codes couleur déjà traduits. Variables : {temps}, {ecart} (sans signe, avec son unité). */
    public record Textes(String seul, String avance, String retard) {
    }

    private PassageCheckpoint() {
    }

    /**
     * @param time        temps de la course à ce checkpoint, en millisecondes
     * @param record      temps de passage de la course du record, vide sans record ou pour un record d'avant leur mesure
     * @param index       checkpoint franchi, à partir de 0
     * @param checkpoints nombre de checkpoints du parcours : un record fait quand il en avait un autre nombre ne se compare pas
     */
    public static String suite(long time, List<Long> record, int index, int checkpoints, LongFunction<String> duree, Textes textes) {
        if (record.size() != checkpoints || index >= record.size()) {
            return textes.seul().replace("{temps}", duree.apply(time));
        }
        long ecart = time - record.get(index);
        return (ecart <= 0 ? textes.avance() : textes.retard())
            .replace("{temps}", duree.apply(time))
            .replace("{ecart}", duree.apply(Math.abs(ecart)));
    }
}
