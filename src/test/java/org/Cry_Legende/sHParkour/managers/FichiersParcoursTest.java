package org.Cry_Legende.sHParkour.managers;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Noms de parcours, modèle livré, et fichier de temps abîmé. */
class FichiersParcoursTest {

    @TempDir
    Path dossier;

    private static Logger muet() {
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        return log;
    }

    @Test
    void unNomDeParcoursNeCasseNiLeFichierNiLaCleDesTemps() {
        for (String nom : new String[] {"usine", "paques-2027", "Jump_2"}) {
            assertTrue(ConfigManager.isValidName(nom), nom);
        }
        for (String nom : new String[] {"tour.noel", "../usine", "a/b", "noël", "", "le jump"}) {
            assertFalse(ConfigManager.isValidName(nom), nom);
        }
        // Ce qu'un point ferait dans playerdata.yml : le temps partirait dans une autre section
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("best-times.tour.noel", 12_000L);
        assertEquals(0L, yaml.getConfigurationSection("best-times").getLong("tour"));
    }

    @Test
    void lesTempsIllisiblesSontGardesDeCote() throws IOException {
        Path fichier = dossier.resolve("playerdata.yml");
        Files.writeString(fichier, "players:\n  abc: [1, 2\n  def: 3\n");
        YamlConfiguration lu = PlayerDataManager.readFile(fichier.toFile(), muet());
        assertTrue(lu.getKeys(false).isEmpty());
        assertFalse(Files.exists(fichier), "la sauvegarde suivante écrit un nouveau fichier");
        assertEquals("players:\n  abc: [1, 2\n  def: 3\n", Files.readString(dossier.resolve("playerdata.yml.illisible")));
    }

    @Test
    void lesTempsLisiblesSontLusSurPlace() throws IOException {
        Path fichier = dossier.resolve("playerdata.yml");
        Files.writeString(fichier, "players:\n  abc:\n    name: Tom\n");
        assertEquals("Tom", PlayerDataManager.readFile(fichier.toFile(), muet()).getString("players.abc.name"));
        assertTrue(Files.exists(fichier));
        assertTrue(PlayerDataManager.readFile(new File(dossier.toFile(), "absent.yml"), muet()).getKeys(false).isEmpty());
    }

    @Test
    void leModeleDeParcoursGardeSesCommentairesUneFoisEcrit() throws Exception {
        try (InputStream modele = getClass().getResourceAsStream("/parkour_template.yml")) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(modele.readAllBytes(), StandardCharsets.UTF_8).replace("<nom>", "usine"));
            yaml.set("start", "spawn;0.0;64.0;0.0;0.0;0.0");
            String ecrit = yaml.saveToString();
            assertTrue(ecrit.contains("%shparkour_usine_top_1_name%"));
            assertTrue(ecrit.contains("# --- Médailles de temps (facultatif) ---"));
            assertTrue(ecrit.contains("# --- Points du parcours ---"));
        }
    }
}
