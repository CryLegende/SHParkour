package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.sHParkour.NomsJeu;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * Réglages du mode infini lus dans la section {@code infini} de config.yml : écart entre les blocs, blocs affichés, sons, particules,
 * inactivité, contrôles. Instantané figé, relu par {@code /parkour reload}.
 */
public final class ReglesInfini {

    /** Écart minimal et maximal entre deux blocs (2 = un bloc de vide). */
    public record Ecart(int min, int max) {
    }

    private final boolean actif;
    private final Ecart[] ecarts;
    private final int[] departs;
    private final List<BlockData> blocs;
    private final boolean blocParSaut;
    private final int blocsDevant;
    private final Sound sonSaut;
    private final Sound sonDebut;
    private final Sound sonFin;
    private final Particle particule;
    private final int nombreParticules;
    private final int inactiviteSecondes;
    private final List<String> commandesAutorisees;
    private final List<String> mondesInterdits;
    private final int topAffiches;
    private final double distanceValidation;
    private final double hauteurValidation;
    private final long delaiMinSautNanos;
    private final int blocsSousLeBloc;
    private final int blocsAuDessus;
    private final long volNanos;
    private final double distanceTeleportation;
    private final long renvoiNanos;
    private final long installationNanos;
    private final int distanceAutres;
    private final int platDeplacements;

    public ReglesInfini(ConfigurationSection s, Logger log) {
        actif = s.getBoolean("actif", true);
        ecarts = new Ecart[Difficulte.values().length];
        ecarts[Difficulte.FACILE.ordinal()] = ecart(s, "sauts.facile", 2, 2);
        ecarts[Difficulte.MOYEN.ordinal()] = ecart(s, "sauts.moyen", 2, 3);
        ecarts[Difficulte.DIFFICILE.ordinal()] = ecart(s, "sauts.difficile", 3, 4);
        ecarts[Difficulte.EXPERT.ordinal()] = ecart(s, "sauts.expert", 4, 5);
        ecarts[Difficulte.PROGRESSIVE.ordinal()] = ecarts[Difficulte.FACILE.ordinal()];
        departs = new int[]{s.getInt("progression.moyen", 10), s.getInt("progression.difficile", 30), s.getInt("progression.expert", 70)};

        List<BlockData> lus = new ArrayList<>();
        for (String nom : s.getStringList("blocs")) {
            Material m = NomsJeu.materiau(nom, log, "config.yml, infini.blocs");
            if (m != null && m.isBlock() && m.isSolid()) {
                lus.add(m.createBlockData());
            } else if (m != null) {
                log.warning("config.yml, infini.blocs : « " + nom + " » n'est pas un bloc plein, ignoré.");
            }
        }
        if (lus.isEmpty()) {
            lus.add(Material.PRISMARINE.createBlockData());
        }
        blocs = List.copyOf(lus);
        blocParSaut = !"depart".equalsIgnoreCase(s.getString("choix-du-bloc", "chaque"));
        blocsDevant = Math.max(0, Math.min(6, s.getInt("blocs-devant", 1)));
        sonSaut = son(s, "sons.saut", "ENTITY_CHICKEN_EGG", log);
        sonDebut = son(s, "sons.debut", "NONE", log);
        sonFin = son(s, "sons.fin", "NONE", log);
        String p = s.getString("particules.type", "CLOUD");
        particule = p == null || p.equalsIgnoreCase("none") ? null : NomsJeu.particule(p, log, "config.yml, infini.particules.type");
        nombreParticules = Math.max(0, s.getInt("particules.nombre", 10));
        inactiviteSecondes = s.getInt("inactivite-secondes", 60);
        commandesAutorisees = minuscules(s.getStringList("commandes-autorisees"));
        mondesInterdits = s.getStringList("mondes-interdits");
        topAffiches = Math.max(1, s.getInt("top-affiches", 10));
        distanceValidation = Math.max(0.3, s.getDouble("controle.distance-validation", 0.8));
        hauteurValidation = Math.max(0.5, s.getDouble("controle.hauteur-validation", 1.5));
        delaiMinSautNanos = Math.max(0, s.getInt("controle.delai-min-saut-ticks", 4)) * 50_000_000L;
        blocsSousLeBloc = Math.max(1, s.getInt("controle.chute-sous-le-bloc", 1));
        blocsAuDessus = Math.max(1, s.getInt("controle.hauteur-au-dessus", 3));
        volNanos = (long) (Math.max(0.5, s.getDouble("controle.vol-secondes", 2.0)) * 1_000_000_000L);
        distanceTeleportation = Math.max(1.0, s.getDouble("controle.distance-teleportation", 10.0));
        renvoiNanos = (long) (Math.max(0.5, s.getDouble("controle.renvoi-des-blocs-secondes", 2.0)) * 1_000_000_000L);
        installationNanos = (long) (Math.max(1.0, s.getDouble("controle.installation-secondes", 3.0)) * 1_000_000_000L);
        distanceAutres = Math.max(0, s.getInt("distance-autres-joueurs", 7));
        platDeplacements = Math.max(0, s.getInt("controle.vol-a-plat-deplacements", 4));
    }

    private static Ecart ecart(ConfigurationSection s, String chemin, int min, int max) {
        int a = Math.max(1, s.getInt(chemin + ".min", min));
        int b = Math.max(a, s.getInt(chemin + ".max", max));
        return new Ecart(a, b);
    }

    private static Sound son(ConfigurationSection s, String chemin, String defaut, Logger log) {
        String nom = s.getString(chemin, defaut);
        if (nom == null || nom.isBlank() || nom.equalsIgnoreCase("none")) {
            return null;
        }
        return NomsJeu.son(nom, log, "config.yml, infini." + chemin);
    }

    private static List<String> minuscules(List<String> liste) {
        List<String> r = new ArrayList<>();
        for (String c : liste) {
            String t = c.strip().toLowerCase(Locale.ROOT);
            r.add(t.startsWith("/") ? t.substring(1) : t);
        }
        return List.copyOf(r);
    }

    public boolean actif() {
        return actif;
    }

    public Ecart[] ecarts() {
        return ecarts;
    }

    public int[] departs() {
        return departs;
    }

    public List<BlockData> blocs() {
        return blocs;
    }

    public boolean blocParSaut() {
        return blocParSaut;
    }

    public int blocsDevant() {
        return blocsDevant;
    }

    public Sound sonSaut() {
        return sonSaut;
    }

    public Sound sonDebut() {
        return sonDebut;
    }

    public Sound sonFin() {
        return sonFin;
    }

    public Particle particule() {
        return particule;
    }

    public int nombreParticules() {
        return nombreParticules;
    }

    /** Secondes sans bouger avant la fin de la partie ; 0 ou moins : jamais. */
    public int inactiviteSecondes() {
        return inactiviteSecondes;
    }

    /** Commandes permises pendant une partie (sans « / », minuscules) ; vide : toutes. */
    public List<String> commandesAutorisees() {
        return commandesAutorisees;
    }

    public List<String> mondesInterdits() {
        return mondesInterdits;
    }

    public int topAffiches() {
        return topAffiches;
    }

    /** Écart horizontal, en blocs, entre le joueur et le centre du bloc visé pour que le saut compte. */
    public double distanceValidation() {
        return distanceValidation;
    }

    /** Hauteur, au-dessus du dessus du bloc visé, jusqu'où le saut compte (un joueur qui vole bien plus haut ne compte pas). */
    public double hauteurValidation() {
        return hauteurValidation;
    }

    public long delaiMinSautNanos() {
        return delaiMinSautNanos;
    }

    /** Hauteur sous le niveau du bloc actuel au-delà de laquelle le joueur est tombé. */
    public int blocsSousLeBloc() {
        return blocsSousLeBloc;
    }

    /** Hauteur au-dessus du plus haut bloc au-delà de laquelle la partie s'arrête. */
    public int blocsAuDessus() {
        return blocsAuDessus;
    }

    public long volNanos() {
        return volNanos;
    }

    public double distanceTeleportation() {
        return distanceTeleportation;
    }

    public long renvoiNanos() {
        return renvoiNanos;
    }

    /** Temps laissé au client pour recevoir le morceau de monde du premier bloc avant d'abandonner le départ. */
    public long installationNanos() {
        return installationNanos;
    }

    /** Distance (blocs) en dessous de laquelle un nouveau bloc s'éloigne des blocs d'un autre joueur de la zone. */
    public int distanceAutres() {
        return distanceAutres;
    }

    /** Nombre de déplacements d'affilée, hors de tout bloc, sans variation de hauteur, qui font arrêter la partie (0 : pas de contrôle). */
    public int platDeplacements() {
        return platDeplacements;
    }
}
