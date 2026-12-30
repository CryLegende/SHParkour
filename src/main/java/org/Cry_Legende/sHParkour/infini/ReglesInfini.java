package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.socle.NomsJeu;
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
 * Réglages du mode infini lus dans la section {@code infini} de config.yml : écart entre les blocs, blocs affichés, départ, ce qui suit
 * une chute, sons, particules, inactivité, contrôles. Instantané figé, relu par {@code /parkour reload}.
 */
public final class ReglesInfini {

    /** Écart minimal et maximal entre deux blocs (2 = un bloc de vide). */
    public record Ecart(int min, int max) {
    }

    /** Un son de config.yml avec son volume et sa hauteur. */
    public record Son(Sound son, float volume, float hauteur) {

        /** Le même son, à une autre hauteur. */
        Son a(float autre) {
            return new Son(son, volume, autre);
        }
    }

    /** Hauteurs des dix sauts d'une montée, en demi-tons depuis la note la plus basse : gamme de cinq notes, sans fausse note. */
    private static final int[] GAMME = {0, 2, 4, 7, 9, 12, 14, 16, 19, 24};

    private final boolean actif;
    private final Ecart[] ecarts;
    private final int monteeMax;
    private final int[] departs;
    private final List<List<BlockData>> blocsParDifficulte;
    private final boolean blocParSaut;
    private final int blocsDevant;
    private final int plateforme;
    private final boolean relance;
    private final int relanceTicks;
    private final Son sonSaut;
    private final boolean sonMonte;
    private final Son sonDebut;
    private final Son sonFin;
    private final Son sonRecord;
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
        monteeMax = Math.max(0, Math.min(4, s.getInt("sauts.montee-max", 4)));
        departs = new int[]{s.getInt("progression.moyen", 10), s.getInt("progression.difficile", 30), s.getInt("progression.expert", 70)};

        List<BlockData> lus = blocs(s, "blocs", log);
        List<BlockData> communs = lus.isEmpty() ? List.of(Material.PRISMARINE.createBlockData()) : lus;
        List<List<BlockData>> parDifficulte = new ArrayList<>();
        for (Difficulte d : Difficulte.values()) {
            List<BlockData> siens = d == Difficulte.PROGRESSIVE ? List.of() : blocs(s, "blocs-par-difficulte." + d.nom(), log);
            parDifficulte.add(siens.isEmpty() ? communs : siens);
        }
        blocsParDifficulte = List.copyOf(parDifficulte);
        blocParSaut = !"depart".equalsIgnoreCase(s.getString("choix-du-bloc", "chaque"));
        blocsDevant = Math.max(0, Math.min(6, s.getInt("blocs-devant", 1)));
        plateforme = Math.max(0, Math.min(2, s.getInt("plateforme", 0)));
        relance = "relance".equalsIgnoreCase(s.getString("apres-chute", "retour").strip());
        relanceTicks = Math.max(1, Math.min(100, s.getInt("relance-ticks", 15)));
        sonSaut = son(s, "sons.saut", "ENTITY_CHICKEN_EGG", log);
        sonMonte = s.getBoolean("sons.saut-monte", false);
        sonDebut = son(s, "sons.debut", "NONE", log);
        sonFin = son(s, "sons.fin", "NONE", log);
        sonRecord = son(s, "sons.record", "NONE", log);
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

    private static List<BlockData> blocs(ConfigurationSection s, String chemin, Logger log) {
        List<BlockData> lus = new ArrayList<>();
        for (String nom : s.getStringList(chemin)) {
            Material m = NomsJeu.materiau(nom, log, "config.yml, infini." + chemin);
            if (m != null && m.isBlock() && m.isSolid()) {
                lus.add(m.createBlockData());
            } else if (m != null) {
                log.warning("config.yml, infini." + chemin + " : « " + nom + " » n'est pas un bloc plein, ignoré.");
            }
        }
        return List.copyOf(lus);
    }

    private static Son son(ConfigurationSection s, String chemin, String defaut, Logger log) {
        return lireSon(s.getString(chemin, defaut), log, "config.yml, infini." + chemin);
    }

    /** « NOM », « NOM volume » ou « NOM volume hauteur » ; vide ou NONE : {@code null}. */
    static Son lireSon(String texte, Logger log, String ou) {
        if (texte == null || texte.isBlank()) {
            return null;
        }
        String[] mots = texte.strip().split("\\s+");
        if (mots[0].equalsIgnoreCase("none")) {
            return null;
        }
        Sound son = NomsJeu.son(mots[0], log, ou);
        return son == null ? null : new Son(son, nombre(mots, 1, 0f, 4f, log, ou), nombre(mots, 2, 0.5f, 2f, log, ou));
    }

    private static float nombre(String[] mots, int i, float min, float max, Logger log, String ou) {
        if (mots.length <= i) {
            return 1f;
        }
        try {
            return Math.max(min, Math.min(max, Float.parseFloat(mots[i].replace(',', '.'))));
        } catch (NumberFormatException e) {
            log.warning(ou + " : « " + mots[i] + " » n'est pas un nombre, 1 utilisé.");
            return 1f;
        }
    }

    /** Hauteur du son du saut numéro {@code score} : elle monte pendant dix sauts, du plus grave au plus aigu, puis repart. */
    static float hauteurDuSaut(int score) {
        return (float) Math.pow(2, (GAMME[Math.floorMod(score - 1, GAMME.length)] - 12) / 12.0);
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

    /** Le plus grand écart où le bloc suivant peut être un cran plus haut (0 : jamais plus haut). */
    public int monteeMax() {
        return monteeMax;
    }

    public int[] departs() {
        return departs;
    }

    /** Les blocs d'une difficulté : les siens, ou ceux de {@code blocs} si elle n'en a pas. */
    public List<BlockData> blocs(Difficulte d) {
        return blocsParDifficulte.get(d.ordinal());
    }

    public boolean blocParSaut() {
        return blocParSaut;
    }

    public int blocsDevant() {
        return blocsDevant;
    }

    /** Rayon de la plateforme de départ ; 0 : un seul bloc. */
    public int plateforme() {
        return plateforme;
    }

    /** Vrai : une chute relance aussitôt une partie, le joueur reste dans le mode jusqu'à ce qu'il le quitte. */
    public boolean relance() {
        return relance;
    }

    /** Ticks entre la chute et le nouveau départ. */
    public int relanceTicks() {
        return relanceTicks;
    }

    /** Le son du saut numéro {@code score}, ou {@code null}. */
    public Son sonSaut(int score) {
        return sonSaut == null || !sonMonte ? sonSaut : sonSaut.a(hauteurDuSaut(score));
    }

    public Son sonDebut() {
        return sonDebut;
    }

    public Son sonFin() {
        return sonFin;
    }

    public Son sonRecord() {
        return sonRecord;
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
