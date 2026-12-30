package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.socle.Couleurs;
import org.bukkit.Bukkit;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Récompenses du mode infini ({@code infini.recompenses} de config.yml) : un message, un son et des commandes à certains scores.
 * <ul>
 *   <li>{@code paliers} : tous les N sauts (N = la clé) ;</li>
 *   <li>{@code scores} : au score exact, une seule fois par joueur si {@code premiere-fois} (le score doit dépasser son record) ;</li>
 *   <li>{@code record-serveur} : la première fois, dans une partie, que le score dépasse celui du premier du classement ;</li>
 *   <li>{@code debut} et {@code fin} : au début et à la fin de chaque partie ;</li>
 *   <li>{@code entree} et {@code sortie} : quand le joueur entre dans le mode et quand il en sort, une fois, même s'il y fait plusieurs
 *   parties d'affilée ({@code apres-chute: relance}).</li>
 * </ul>
 * Une entrée peut limiter à des {@code zones} et exiger (ou, avec « ! », interdire) une {@code permission}. Variables : {player},
 * {score}, {record} (meilleur score du joueur avant la partie), {zone}. Une commande qui commence par « [p] » est jouée par le
 * joueur, sinon par la console.
 */
public final class RecompensesInfini {

    /** Une récompense : le message (et celui, à la place, quand le joueur bat son record), le son et les commandes. */
    public record Entree(String message, String messageRecord, ReglesInfini.Son son, List<String> commandes, boolean premiereFois,
                         Set<String> zones, String permission) {

        static Entree lire(ConfigurationSection s, Logger log) {
            Set<String> zones = new HashSet<>();
            for (String zone : s.getStringList("zones")) {
                zones.add(zone.toLowerCase(Locale.ROOT));
            }
            String message = s.getString("message", "");
            return new Entree(message, s.getString("message-record", message),
                ReglesInfini.lireSon(s.getString("son"), log, "config.yml, " + s.getCurrentPath() + ".son"), List.copyOf(s.getStringList("commandes")),
                s.getBoolean("premiere-fois", false), Set.copyOf(zones), s.getString("permission", ""));
        }

        boolean vide() {
            return message.isEmpty() && messageRecord.isEmpty() && son == null && commandes.isEmpty();
        }
    }

    private final boolean immediat;
    private final TreeMap<Integer, Entree> paliers = new TreeMap<>();
    private final Map<Integer, Entree> scores = new TreeMap<>();
    private final Entree recordServeur;
    private final Entree debut;
    private final Entree fin;
    private final Entree entree;
    private final Entree sortie;
    private final Logger log;

    public RecompensesInfini(ConfigurationSection s, Logger log) {
        this.log = log;
        ConfigurationSection r = s == null ? null : s.getConfigurationSection("recompenses");
        if (r == null) {
            immediat = true;
            recordServeur = debut = fin = entree = sortie = null;
            return;
        }
        immediat = !"fin".equalsIgnoreCase(r.getString("moment", "immediat"));
        remplir(r.getConfigurationSection("paliers"), paliers, "paliers");
        remplir(r.getConfigurationSection("scores"), scores, "scores");
        recordServeur = lire(r, "record-serveur");
        debut = lire(r, "debut");
        fin = lire(r, "fin");
        entree = lire(r, "entree");
        sortie = lire(r, "sortie");
    }

    private Entree lire(ConfigurationSection r, String cle) {
        ConfigurationSection s = r.getConfigurationSection(cle);
        return s == null ? null : Entree.lire(s, log);
    }

    private void remplir(ConfigurationSection section, Map<Integer, Entree> cible, String nom) {
        if (section == null) {
            return;
        }
        for (String cle : section.getKeys(false)) {
            ConfigurationSection e = section.getConfigurationSection(cle);
            int n;
            try {
                n = Integer.parseInt(cle.split("-")[0].strip());
            } catch (NumberFormatException ex) {
                n = 0;
            }
            if (e == null || n <= 0) {
                log.warning("config.yml, infini.recompenses." + nom + "." + cle + " : la clé doit être un nombre de sauts supérieur à 0, ignorée.");
                continue;
            }
            cible.put(n, Entree.lire(e, log));
        }
    }

    /** Le joueur entre dans le mode. */
    public void entree(Player joueur, Zone zone, int record) {
        appliquer(entree, joueur, zone, 0, record, false, null);
    }

    /** Le joueur sort du mode. */
    public void sortie(Player joueur, Zone zone, int score, int record) {
        appliquer(sortie, joueur, zone, score, record, false, null);
    }

    /** Début de partie. */
    public void debut(Player joueur, Zone zone, int record, List<String> aLaFin) {
        appliquer(debut, joueur, zone, 0, record, false, aLaFin);
    }

    /** Fin de partie. */
    public void fin(Player joueur, Zone zone, int score, int record) {
        appliquer(fin, joueur, zone, score, record, false, null);
    }

    /**
     * Le joueur vient de réussir un saut ({@code score} sauts). {@code premierRecordServeur} : le score dépasse le premier du
     * classement et la partie n'en a pas encore été prévenue. Rend vrai quand la récompense du record du serveur a été donnée.
     */
    public boolean saut(Player joueur, Zone zone, int score, int record, boolean premierRecordServeur, List<String> aLaFin) {
        boolean recordDonne = false;
        if (premierRecordServeur && recordServeur != null) {
            appliquer(recordServeur, joueur, zone, score, record, true, aLaFin);
            recordDonne = true;
        }
        Entree exact = scores.get(score);
        if (exact != null && !(exact.premiereFois() && score <= record)) {
            appliquer(exact, joueur, zone, score, record, false, aLaFin);
        }
        for (Map.Entry<Integer, Entree> palier : paliers.entrySet()) {
            if (score % palier.getKey() == 0) {
                appliquer(palier.getValue(), joueur, zone, score, record, false, aLaFin);
            }
        }
        return recordDonne;
    }

    private void appliquer(Entree e, Player joueur, Zone zone, int score, int record, boolean marquerRecord, List<String> aLaFin) {
        if (e == null || e.vide() || !concerne(e, joueur, zone)) {
            return;
        }
        String brut = score > record ? e.messageRecord() : e.message();
        String message = remplacer(brut, joueur, zone, score, record);
        if (!message.isEmpty()) {
            joueur.sendMessage(Couleurs.codes(message));
        }
        if (e.son() != null) {
            joueur.playSound(joueur.getLocation(), e.son().son(), SoundCategory.MASTER, e.son().volume(), e.son().hauteur());
        }
        for (String commande : e.commandes()) {
            String c = remplacer(commande, joueur, zone, score, record);
            if (immediat || aLaFin == null) {
                executer(c, joueur);
            } else {
                aLaFin.add(c);
            }
        }
    }

    private static boolean concerne(Entree e, Player joueur, Zone zone) {
        if (!e.zones().isEmpty() && !e.zones().contains(zone.nom())) {
            return false;
        }
        String permission = e.permission();
        if (permission == null || permission.isEmpty()) {
            return true;
        }
        if (permission.startsWith("!")) {
            return !joueur.hasPermission(permission.substring(1));
        }
        return joueur.hasPermission(permission);
    }

    private static String remplacer(String texte, Player joueur, Zone zone, int score, int record) {
        return texte.replace("{player}", joueur.getName()).replace("{score}", String.valueOf(score))
            .replace("{record}", String.valueOf(record)).replace("{zone}", zone.nom());
    }

    /** Joue une commande de récompense ; une commande qui échoue n'arrête ni la partie ni les suivantes. */
    public void executer(String commande, Player joueur) {
        String c = commande.strip();
        boolean parJoueur = c.startsWith("[p]");
        if (parJoueur) {
            c = c.substring(3).strip();
        }
        if (c.startsWith("/")) {
            c = c.substring(1);
        }
        if (c.isEmpty()) {
            return;
        }
        try {
            Bukkit.dispatchCommand(parJoueur ? joueur : Bukkit.getConsoleSender(), c);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Mode infini : la commande '" + c + "' de " + joueur.getName() + " a échoué, la suite continue", e);
        }
    }
}
