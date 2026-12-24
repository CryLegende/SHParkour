package org.Cry_Legende.sHParkour.utils;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Liste « refus » de config.yml : une action est refusée à un joueur quand un placeholder vaut pour lui l'une des valeurs, ou quand un
 * autre plugin a posé une métadonnée sur lui (duel en cours).
 */
public final class Refus {

    private Refus() {
    }

    /** Clé de messages.yml de la première règle qui refuse ce joueur, ou null. */
    public static String cle(List<Map<?, ?>> regles, UnaryOperator<String> valeur, Predicate<String> metadonnee) {
        for (Map<?, ?> regle : regles) {
            if (regle.get("metadonnee") instanceof String nom) {
                if (metadonnee.test(nom)) {
                    return String.valueOf(regle.get("message"));
                }
                continue;
            }
            if (!(regle.get("placeholder") instanceof String placeholder) || !(regle.get("valeurs") instanceof List<?> refusees)) {
                continue;
            }
            String lue = valeur.apply(placeholder).trim();
            // Placeholder non résolu (rendu tel quel) : pas de refus
            if (!lue.equals(placeholder) && refusees.stream().anyMatch(v -> String.valueOf(v).equalsIgnoreCase(lue))) {
                return String.valueOf(regle.get("message"));
            }
        }
        return null;
    }

    /** Valeur du placeholder pour ce joueur. */
    public static String valeur(Player joueur, String placeholder) {
        return PlaceholderAPI.setPlaceholders(joueur, placeholder);
    }
}
