package org.Cry_Legende.sHParkour.utils;

import org.bukkit.ChatColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Même résultat que org.bukkit.ChatColor, sur les textes que les fichiers de config contiennent. */
@SuppressWarnings("deprecation")
class CouleursTest {

    private static final String[] TEXTES = {
        "", "&", "&&", "a&", "&a", "&aVert &lGras&r normal", "&AMAJ &L&N", "&zinvalide", "&x&f&f&0&0&0&0", "100 & plus",
        "&7&l« &c&lSH &8&l» &7Vous avez commencé le parcours &e{parkour}&7.", "&6Bronze", "&&a&b", "fin&",
        "\u00A7aDéjà converti \u00A7l", "é&aé&", "&k&o&m&n&r"
    };

    @Test
    void colorerEgalChatColor() {
        for (String texte : TEXTES) {
            assertEquals(ChatColor.translateAlternateColorCodes('&', texte), Couleurs.colorer(texte), "colorer « " + texte + " »");
        }
    }

    @Test
    void retirerEgalChatColor() {
        for (String texte : TEXTES) {
            String colore = ChatColor.translateAlternateColorCodes('&', texte);
            assertEquals(ChatColor.stripColor(colore), Couleurs.retirer(colore), "retirer « " + colore + " »");
            assertEquals(ChatColor.stripColor(texte), Couleurs.retirer(texte), "retirer brut « " + texte + " »");
        }
    }

    @Test
    void nullResteNull() {
        assertNull(Couleurs.colorer(null));
        assertNull(Couleurs.retirer(null));
    }
}
