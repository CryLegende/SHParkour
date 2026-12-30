package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.socle.FichierConfig;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.managers.ConfigManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Mode infini : les zones et les portails (infini.yml), les réglages (section {@code infini} de config.yml), les parties en cours
 * et le départ d'une partie. Les parties vivent sur le fil de leur joueur ; ce gestionnaire ne garde que des tables concurrentes
 * et des instantanés qu'il remplace en entier au rechargement.
 */
public final class ManagerInfini {

    /** Une case du monde qui lance une partie quand un joueur y entre. {@code zone} vide : la zone la moins occupée. */
    public record Portail(String nom, String monde, Bloc position, String zone) {
    }

    private static final String ENTETE = String.join("\n",
        "# Zones et portails du mode infini. Les réglages (blocs, écarts, sons, récompenses...) sont dans config.yml, section infini.",
        "#",
        "# zones.<nom> : monde, pos1 et pos2 (coins du volume où les blocs apparaissent, avec x, y et z), chute (où le joueur revient à la",
        "#   fin : monde;x;y;z;yaw;pitch), difficulte (facile, moyen, difficile, expert, progressive), max-joueurs (0 : sans limite).",
        "# portails.<nom> : monde, position (x, y et z de la case où il faut entrer), zone (vide : la zone la moins occupée).",
        "#",
        "# Fichier écrit par /parkour endless ; /parkour reload le relit.",
        "");

    private final SHParkour plugin;
    private final File fichier;
    private volatile Map<String, Zone> zones = Map.of();
    private volatile Map<String, Portail> portails = Map.of();
    private volatile Map<String, Map<Long, Portail>> portailsParMonde = Map.of();
    private volatile ReglesInfini regles;
    private volatile RecompensesInfini recompenses;
    private final Map<UUID, PartieInfinie> parties = new ConcurrentHashMap<>();
    private final Set<UUID> demarrages = ConcurrentHashMap.newKeySet();
    private final Object ecriture = new Object();
    /** infini.yml n'a pas pu être lu : ses zones ne sont pas toutes en mémoire, l'écrire tel quel les effacerait. */
    private volatile boolean illisible;

    public ManagerInfini(SHParkour plugin) {
        this.plugin = plugin;
        this.fichier = new File(plugin.getDataFolder(), "infini.yml");
    }

    // ------------------------------------------------------------------ chargement

    /**
     * Relit infini.yml et la section infini de config.yml (la configuration doit déjà être lue). Un fichier invalide n'est pas
     * appliqué : les zones d'avant restent. Rend le nom du fichier fautif, ou {@code null}.
     */
    public String charger() {
        ConfigurationSection section = plugin.getConfigManager().getMainConfig().getConfigurationSection("infini");
        if (section == null) {
            section = new YamlConfiguration();
        }
        regles = new ReglesInfini(section, plugin.getLogger());
        recompenses = new RecompensesInfini(section, plugin.getLogger());
        YamlConfiguration lu;
        try {
            lu = FichierConfig.charger(plugin, "infini.yml", "zones", "portails");
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(e.getMessage() + ". Les zones et les portails d'avant restent.");
            illisible = true;
            return "infini.yml";
        }
        illisible = false;
        Map<String, Zone> nouvelles = new LinkedHashMap<>();
        ConfigurationSection z = lu.getConfigurationSection("zones");
        if (z != null) {
            for (String nom : z.getKeys(false)) {
                Zone zone = lireZone(nom, z.getConfigurationSection(nom));
                if (zone != null) {
                    nouvelles.put(zone.nom(), zone);
                }
            }
        }
        Map<String, Portail> nouveaux = new LinkedHashMap<>();
        ConfigurationSection p = lu.getConfigurationSection("portails");
        if (p != null) {
            for (String nom : p.getKeys(false)) {
                Portail portail = lirePortail(nom, p.getConfigurationSection(nom), nouvelles);
                if (portail != null) {
                    nouveaux.put(nom.toLowerCase(Locale.ROOT), portail);
                }
            }
        }
        appliquer(nouvelles, nouveaux);
        plugin.getLogger().info("Mode infini : " + nouvelles.size() + " zone(s), " + nouveaux.size() + " portail(s)"
            + (regles.actif() ? "." : " (désactivé dans config.yml)."));
        return null;
    }

    private Zone lireZone(String nom, ConfigurationSection s) {
        if (s == null) {
            return null;
        }
        String monde = s.getString("monde");
        Bloc coin1 = lireBloc(s.getConfigurationSection("pos1"));
        Bloc coin2 = lireBloc(s.getConfigurationSection("pos2"));
        if (monde == null || monde.isBlank() || coin1 == null || coin2 == null) {
            plugin.getLogger().warning("infini.yml, zone '" + nom + "' : monde, pos1 et pos2 sont obligatoires, zone ignorée.");
            return null;
        }
        Difficulte difficulte = Difficulte.lire(s.getString("difficulte", "progressive"));
        if (difficulte == null) {
            plugin.getLogger().warning("infini.yml, zone '" + nom + "' : difficulté inconnue « " + s.getString("difficulte")
                + " », progressive utilisée.");
            difficulte = Difficulte.PROGRESSIVE;
        }
        String chute = s.getString("chute");
        return new Zone(nom, monde, coin1, coin2, chute == null || chute.isBlank() ? null : chute, difficulte, s.getInt("max-joueurs", 0));
    }

    private Portail lirePortail(String nom, ConfigurationSection s, Map<String, Zone> zones) {
        if (s == null) {
            return null;
        }
        String monde = s.getString("monde");
        Bloc position = lireBloc(s.getConfigurationSection("position"));
        if (monde == null || monde.isBlank() || position == null) {
            plugin.getLogger().warning("infini.yml, portail '" + nom + "' : monde et position sont obligatoires, portail ignoré.");
            return null;
        }
        String zone = s.getString("zone", "").toLowerCase(Locale.ROOT);
        if (!zone.isEmpty() && !zones.containsKey(zone)) {
            plugin.getLogger().warning("infini.yml, portail '" + nom + "' : la zone '" + zone + "' n'existe pas, portail ignoré.");
            return null;
        }
        return new Portail(nom, monde, position, zone);
    }

    private static Bloc lireBloc(ConfigurationSection s) {
        return s != null && s.isInt("x") && s.isInt("y") && s.isInt("z") ? new Bloc(s.getInt("x"), s.getInt("y"), s.getInt("z")) : null;
    }

    private void appliquer(Map<String, Zone> nouvelles, Map<String, Portail> nouveaux) {
        Map<String, Map<Long, Portail>> parMonde = new HashMap<>();
        for (Portail p : nouveaux.values()) {
            parMonde.computeIfAbsent(p.monde(), k -> new HashMap<>()).put(p.position().cle(), p);
        }
        zones = Map.copyOf(nouvelles);
        // Map.copyOf n'a pas d'ordre : l'ordre d'écriture est gardé à part pour le choix de la zone
        ordreZones = List.copyOf(nouvelles.keySet());
        portails = Map.copyOf(nouveaux);
        portailsParMonde = Map.copyOf(parMonde);
    }

    private volatile List<String> ordreZones = List.of();

    /** Écrit infini.yml (zones puis portails) : fichier temporaire puis renommage. */
    private void enregistrer(Map<String, Zone> zs, Map<String, Portail> ps) {
        YamlConfiguration zones = new YamlConfiguration();
        for (Zone z : zs.values()) {
            String base = "zones." + z.nom();
            zones.set(base + ".monde", z.monde());
            ecrireBloc(zones, base + ".pos1", z.coin1());
            ecrireBloc(zones, base + ".pos2", z.coin2());
            if (z.chute() != null) {
                zones.set(base + ".chute", z.chute());
            }
            zones.set(base + ".difficulte", z.difficulte().nom());
            zones.set(base + ".max-joueurs", z.maxJoueurs());
        }
        YamlConfiguration portails = new YamlConfiguration();
        for (Portail p : ps.values()) {
            String base = "portails." + p.nom();
            portails.set(base + ".monde", p.monde());
            ecrireBloc(portails, base + ".position", p.position());
            portails.set(base + ".zone", p.zone());
        }
        String texte = ENTETE + (zs.isEmpty() ? "zones:\n" : zones.saveToString()) + (ps.isEmpty() ? "portails:\n" : portails.saveToString());
        synchronized (ecriture) {
            try {
                if (illisible) {
                    File garde = new File(fichier.getParentFile(), fichier.getName() + ".illisible");
                    Files.move(fichier.toPath(), garde.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    plugin.getLogger().severe("infini.yml n'était pas lisible : gardé sous le nom " + garde.getName() + ", un nouveau est écrit.");
                    illisible = false;
                }
                File tmp = new File(fichier.getParentFile(), fichier.getName() + ".tmp");
                Files.writeString(tmp.toPath(), texte, StandardCharsets.UTF_8);
                Files.move(tmp.toPath(), fichier.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Impossible d'écrire infini.yml", e);
            }
        }
    }

    private static void ecrireBloc(YamlConfiguration yaml, String chemin, Bloc b) {
        yaml.set(chemin + ".x", b.x());
        yaml.set(chemin + ".y", b.y());
        yaml.set(chemin + ".z", b.z());
    }

    // ------------------------------------------------------------------ zones et portails

    public Collection<Zone> zones() {
        List<Zone> liste = new ArrayList<>();
        Map<String, Zone> z = zones;
        for (String nom : ordreZones) {
            Zone zone = z.get(nom);
            if (zone != null) {
                liste.add(zone);
            }
        }
        return liste;
    }

    public Zone zone(String nom) {
        return nom == null ? null : zones.get(nom.toLowerCase(Locale.ROOT));
    }

    public Collection<Portail> portails() {
        return portails.values();
    }

    public Portail portailEn(String monde, int x, int y, int z) {
        Map<Long, Portail> m = portailsParMonde.get(monde);
        return m == null ? null : m.get(Bloc.cle(x, y, z));
    }

    /** Vrai s'il y a au moins un portail : les déplacements ne sont lus qu'alors. */
    public boolean aDesPortails() {
        return !portailsParMonde.isEmpty();
    }

    public void definirZone(Zone zone) {
        synchronized (ecriture) {
            Map<String, Zone> nouvelles = new LinkedHashMap<>();
            for (String nom : ordreZones) {
                Zone z = zones.get(nom);
                if (z != null && !nom.equals(zone.nom())) {
                    nouvelles.put(nom, z);
                } else if (z != null) {
                    nouvelles.put(nom, zone);
                }
            }
            nouvelles.putIfAbsent(zone.nom(), zone);
            appliquer(nouvelles, new LinkedHashMap<>(portails));
            enregistrer(nouvelles, portails);
        }
    }

    /** Retire une zone et les portails qui y mènent ; les parties en cours dans cette zone continuent jusqu'à leur fin. */
    public boolean supprimerZone(String nom) {
        synchronized (ecriture) {
            String cle = nom.toLowerCase(Locale.ROOT);
            if (!zones.containsKey(cle)) {
                return false;
            }
            Map<String, Zone> nouvelles = new LinkedHashMap<>();
            for (String n : ordreZones) {
                if (!n.equals(cle) && zones.containsKey(n)) {
                    nouvelles.put(n, zones.get(n));
                }
            }
            Map<String, Portail> nouveaux = new LinkedHashMap<>();
            portails.forEach((n, p) -> {
                if (!p.zone().equals(cle)) {
                    nouveaux.put(n, p);
                }
            });
            appliquer(nouvelles, nouveaux);
            enregistrer(nouvelles, nouveaux);
            return true;
        }
    }

    public void definirPortail(Portail portail) {
        synchronized (ecriture) {
            Map<String, Portail> nouveaux = new LinkedHashMap<>(portails);
            nouveaux.put(portail.nom().toLowerCase(Locale.ROOT), portail);
            Map<String, Zone> z = new LinkedHashMap<>();
            for (String n : ordreZones) {
                if (zones.containsKey(n)) {
                    z.put(n, zones.get(n));
                }
            }
            appliquer(z, nouveaux);
            enregistrer(z, nouveaux);
        }
    }

    public boolean supprimerPortail(String nom) {
        synchronized (ecriture) {
            Map<String, Portail> nouveaux = new LinkedHashMap<>(portails);
            if (nouveaux.remove(nom.toLowerCase(Locale.ROOT)) == null) {
                return false;
            }
            Map<String, Zone> z = new LinkedHashMap<>();
            for (String n : ordreZones) {
                if (zones.containsKey(n)) {
                    z.put(n, zones.get(n));
                }
            }
            appliquer(z, nouveaux);
            enregistrer(z, nouveaux);
            return true;
        }
    }

    public ReglesInfini regles() {
        return regles;
    }

    RecompensesInfini recompenses() {
        return recompenses;
    }

    // ------------------------------------------------------------------ parties

    public PartieInfinie partie(Player joueur) {
        return parties.get(joueur.getUniqueId());
    }

    public PartieInfinie partie(UUID uuid) {
        return parties.get(uuid);
    }

    public boolean joue(Player joueur) {
        return !parties.isEmpty() && parties.containsKey(joueur.getUniqueId());
    }

    public boolean aucunePartie() {
        return parties.isEmpty();
    }

    public Collection<PartieInfinie> parties() {
        return parties.values();
    }

    void retirer(PartieInfinie partie) {
        parties.remove(partie.uuid(), partie);
    }

    public int joueursDans(Zone zone) {
        int n = 0;
        for (PartieInfinie p : parties.values()) {
            if (p.zone().nom().equals(zone.nom())) {
                n++;
            }
        }
        return n;
    }

    /** Tous les blocs envoyés aux autres joueurs de la zone : un nouveau bloc s'en tient à distance. */
    List<Bloc> blocsDesAutres(Zone zone, UUID sauf) {
        if (parties.size() < 2) {
            return List.of();
        }
        List<Bloc> blocs = new ArrayList<>();
        for (PartieInfinie p : parties.values()) {
            if (!p.uuid().equals(sauf) && p.zone().nom().equals(zone.nom())) {
                blocs.addAll(p.visibles());
            }
        }
        return blocs;
    }

    /** La zone la moins occupée (la première écrite en cas d'égalité). */
    private Zone zoneLaMoinsOccupee() {
        Zone choisie = null;
        int mini = Integer.MAX_VALUE;
        for (Zone z : zones()) {
            int n = joueursDans(z);
            if (n < mini) {
                mini = n;
                choisie = z;
            }
        }
        return choisie;
    }

    /**
     * Lance une partie pour ce joueur, dans la zone nommée ou la moins occupée, après avoir vérifié qu'il peut jouer ; le joueur
     * est prévenu de ce qui l'en empêche. Il l'a demandé : s'il vole ou s'il est assis, il est posé sur le premier bloc. À appeler sur
     * le fil du joueur.
     */
    public void demarrer(Player joueur, String nomZone) {
        demarrer(joueur, nomZone, true);
    }

    /** {@code demande} faux : le joueur passe un portail, peut-être sans le vouloir ; en vol, en élytres ou porté, rien ne se lance. */
    void demarrer(Player joueur, String nomZone, boolean demande) {
        ConfigManager messages = plugin.getConfigManager();
        ReglesInfini r = regles;
        if (!r.actif()) {
            joueur.sendMessage(messages.getMessage("infini.desactive"));
            return;
        }
        UUID uuid = joueur.getUniqueId();
        if (parties.containsKey(uuid) || demarrages.contains(uuid)) {
            joueur.sendMessage(messages.getMessage("infini.deja"));
            return;
        }
        if (plugin.getParkourManager().isInParkour(joueur)) {
            joueur.sendMessage(messages.getMessage("infini.deja-parcours"));
            return;
        }
        if (zones.isEmpty()) {
            joueur.sendMessage(messages.getMessage("infini.pas-installe"));
            return;
        }
        if (r.mondesInterdits().contains(joueur.getWorld().getName())) {
            joueur.sendMessage(messages.getMessage("infini.monde-interdit"));
            return;
        }
        Zone zone = nomZone == null ? zoneLaMoinsOccupee() : zone(nomZone);
        if (zone == null) {
            joueur.sendMessage(messages.getMessage("infini.zone-inconnue").replace("{zone}", String.valueOf(nomZone)));
            return;
        }
        World monde = Bukkit.getWorld(zone.monde());
        if (monde == null) {
            joueur.sendMessage(messages.getMessage("infini.pas-installe"));
            return;
        }
        if (!zone.illimitee() && joueursDans(zone) >= zone.maxJoueurs()) {
            joueur.sendMessage(messages.getMessage("infini.complet"));
            return;
        }
        if (demande ? joueur.getGameMode() == GameMode.SPECTATOR : joueur.isInsideVehicle() || joueur.isFlying() || joueur.isGliding()) {
            joueur.sendMessage(messages.getMessage("infini.pas-maintenant"));
            return;
        }
        demarrages.add(uuid);
        List<CompletableFuture<?>> attente = new ArrayList<>();
        for (int[] c : zone.chunks()) {
            if (!monde.isChunkLoaded(c[0], c[1])) {
                attente.add(monde.getChunkAtAsync(c[0], c[1]));
            }
        }
        if (attente.isEmpty()) {
            lancer(joueur, zone, monde);
            return;
        }
        CompletableFuture.allOf(attente.toArray(CompletableFuture[]::new)).whenComplete((v, e) -> {
            if (e != null) {
                demarrages.remove(uuid);
                plugin.getLogger().log(Level.WARNING, "Mode infini : morceaux de la zone '" + zone.nom() + "' non chargés", e);
                return;
            }
            joueur.getScheduler().run(plugin, t -> lancer(joueur, zone, monde), () -> demarrages.remove(uuid));
        });
    }

    private void lancer(Player joueur, Zone zone, World monde) {
        UUID uuid = joueur.getUniqueId();
        try {
            if (!joueur.isOnline() || parties.containsKey(uuid) || plugin.getParkourManager().isInParkour(joueur)) {
                return;
            }
            int record = plugin.getPlayerDataManager().getInfiniBest(uuid, null);
            PartieInfinie partie = new PartieInfinie(plugin, this, joueur, zone, monde, regles, recompenses, record);
            parties.put(uuid, partie);
            try {
                partie.demarrer();
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "Mode infini : départ de " + joueur.getName() + " impossible", e);
                partie.terminer(PartieInfinie.Fin.ERREUR);
            }
        } finally {
            demarrages.remove(uuid);
        }
    }

    /** Arrêt du plugin : chaque partie se termine, les joueurs retrouvent le monde tel qu'il est. Fil principal. */
    public void arreterTout() {
        for (PartieInfinie p : new ArrayList<>(parties.values())) {
            try {
                p.terminer(PartieInfinie.Fin.PLUGIN);
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Mode infini : fin de la partie de " + p.joueur().getName() + " impossible", e);
            }
        }
    }

    /**
     * Un joueur qui arrive dans une zone sans partie (arrêt brutal pendant une partie) en est sorti : il revient au point de
     * chute de la zone au lieu de tomber dans le vide.
     */
    public void securiser(Player joueur) {
        if (zones.isEmpty() || parties.containsKey(joueur.getUniqueId())) {
            return;
        }
        Location l = joueur.getLocation();
        String monde = l.getWorld().getName();
        for (Zone z : zones.values()) {
            if (z.monde().equals(monde) && z.contient(l.getBlockX(), l.getBlockY(), l.getBlockZ())) {
                Location retour = z.emplacementChute();
                if (retour != null) {
                    joueur.teleport(retour);
                    joueur.setFallDistance(0f);
                }
                return;
            }
        }
    }
}
