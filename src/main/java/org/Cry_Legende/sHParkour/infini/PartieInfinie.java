package org.Cry_Legende.sHParkour.infini;

import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.managers.ConfigManager;
import org.Cry_Legende.sHParkour.managers.ParkourManager;
import org.Cry_Legende.sHParkour.managers.PlayerDataManager;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * La partie d'un joueur en mode infini. Les blocs ne sont jamais posés dans le monde : ils sont envoyés à ce seul joueur par
 * paquets de changement de bloc ({@code sendBlockChange}), le serveur garde de l'air à leur place. Conséquences, et ce que la
 * partie en fait :
 * <ul>
 *   <li>les autres joueurs ne voient ni ne touchent ces blocs, et les blocs des autres ne gênent personne ;</li>
 *   <li>tout paquet de correction du serveur qui vise un de ces blocs (clic, pose, casse, mise à jour d'un autre plugin) est
 *   réécrit à l'envoi avec le bloc du joueur ({@link PaquetsInfini}), et les blocs sont renvoyés toutes les deux secondes ;</li>
 *   <li>le serveur ne vérifie pas qu'un joueur « marche sur de l'air » : la partie contrôle elle-même la chute, le vol (en l'air
 *   trop longtemps, ou plusieurs déplacements d'affilée hors de tout bloc sans la moindre variation de hauteur), la téléportation,
 *   le passager, et ne compte un saut que si le joueur est sur le bloc visé, pas avant {@code controle.delai-min-saut-ticks} après
 *   le précédent. Un client truqué qui varie sa hauteur à chaque pas échappe à ces contrôles : la console garde chaque partie.</li>
 * </ul>
 * Avec {@code apres-chute: relance}, une chute ne fait pas sortir le joueur : le score est compté, il finit de tomber le temps de le lire,
 * et une nouvelle partie commence dans la même zone. Le même objet le suit alors de son entrée dans le mode à sa sortie.
 * <p>
 * Les champs modifiés par les événements du joueur (déplacement) et par sa tâche sont sur son fil ; ce que les autres lisent
 * (blocs visibles, score) est {@code volatile} ou concurrent.
 */
public final class PartieInfinie {

    /** Raison de la fin d'une partie. */
    public enum Fin {
        /** Chute, ou sortie par le haut. */
        TOMBE(null, true),
        INACTIF("inactif", true),
        TELEPORTE("teleport", false),
        MONDE("teleport", false),
        VOL("vol", true),
        PORTE("porte", true),
        /** Le joueur ou un admin a arrêté la partie. */
        ARRET(null, true),
        QUITTE(null, true),
        /** Le plugin s'arrête ou se recharge. */
        PLUGIN(null, true),
        /** Les blocs n'ont pas pu être mis en place. */
        ERREUR("erreur", true);

        final String raison;
        final boolean retour;

        Fin(String raison, boolean retour) {
            this.raison = raison;
            this.retour = retour;
        }
    }

    /** PAUSE : entre une chute et la partie suivante. */
    private enum Etat { INSTALLATION, ACTIVE, PAUSE, FINIE }

    /** Passe d'un état à un autre ; faux si la partie s'est arrêtée entre-temps (l'arrêt du plugin vient d'un autre fil). */
    private synchronized boolean passer(Etat de, Etat vers) {
        if (etat != de) {
            return false;
        }
        etat = vers;
        return true;
    }

    private record Fantome(Bloc bloc, BlockData donnees, int etat) {
    }

    /** La barre d'action est renvoyée à ce rythme (ticks) : le jeu commence à l'effacer au bout de deux secondes. */
    private static final int BARRE_TICKS = 30;

    private final SHParkour plugin;
    private final ManagerInfini manager;
    private final Player joueur;
    private final UUID uuid;
    private final World monde;
    private final Random hasard = new Random();
    // Relus à chaque partie quand le joueur en enchaîne plusieurs
    private volatile Zone zone;
    private volatile ReglesInfini regles;
    private volatile RecompensesInfini recompenses;
    private volatile long debutNanos = System.nanoTime();
    private volatile int recordAvant;
    private BlockData blocDuDepart;

    private final ArrayDeque<Bloc> blocs = new ArrayDeque<>();
    /** Les blocs autour du premier quand le départ est une plateforme ; retirés avec lui au premier saut. */
    private List<Bloc> autourDuDepart = List.of();
    private Bloc dernier;
    private Bloc avantDernier;
    private final ConcurrentHashMap<Long, Fantome> fantomes = new ConcurrentHashMap<>();
    /** Blocs déjà envoyés au joueur : un bloc n'est envoyé que quand le client a reçu son morceau de monde. */
    private final Set<Long> envoyes = ConcurrentHashMap.newKeySet();
    private volatile List<Bloc> visibles = List.of();
    private volatile Etat etat = Etat.INSTALLATION;
    private volatile int score;
    private volatile long dernierMouvement = System.nanoTime();
    private volatile long dernierSaut = System.nanoTime();
    private volatile int teleportsDuPlugin;
    private volatile boolean recordServeurDonne;
    /** Le joueur est entré dans le mode : ce qui l'accompagne ({@code recompenses.entree}) est à défaire à sa sortie. */
    private volatile boolean entre;
    private volatile Component barre;
    private final AtomicBoolean renvoiDemande = new AtomicBoolean();
    private volatile ScheduledTask tache;
    private final List<String> commandesDeFin = Collections.synchronizedList(new ArrayList<>());

    // Réservés au fil du joueur
    private long enAirDepuis;
    private double derniereHauteur = Double.NaN;
    private int platCompte;
    private long dernierRenvoi = System.nanoTime();
    private int tics;
    private int relanceAuTic;

    PartieInfinie(SHParkour plugin, ManagerInfini manager, Player joueur, Zone zone, World monde, ReglesInfini regles,
                  RecompensesInfini recompenses, int recordAvant) {
        this.plugin = plugin;
        this.manager = manager;
        this.joueur = joueur;
        this.uuid = joueur.getUniqueId();
        this.zone = zone;
        this.monde = monde;
        this.regles = regles;
        this.recompenses = recompenses;
        this.recordAvant = recordAvant;
    }

    // ------------------------------------------------------------------ lecture par les autres

    public Player joueur() {
        return joueur;
    }

    public UUID uuid() {
        return uuid;
    }

    public Zone zone() {
        return zone;
    }

    public int score() {
        return score;
    }

    /** Les blocs envoyés à ce joueur en ce moment (le bloc sous lui, le suivant, ceux d'après). */
    public List<Bloc> visibles() {
        return visibles;
    }

    /** Identifiant de bloc (jeu du serveur) que le joueur voit à cette position, ou {@code null} : lu par l'écoute des paquets. */
    Integer etatVu(long cle) {
        Fantome f = fantomes.get(cle);
        return f == null ? null : f.etat();
    }

    boolean enCours() {
        return etat != Etat.FINIE;
    }

    // ------------------------------------------------------------------ début

    /**
     * Fait entrer le joueur dans le mode : il est posé sur le premier bloc, et la tâche qui envoie les blocs dès que le client a reçu le
     * morceau de monde le suit jusqu'à sa sortie. À appeler sur le fil du joueur.
     */
    void demarrer() {
        joueur.leaveVehicle();
        joueur.eject();
        joueur.setGliding(false);
        if (!installer()) {
            terminer(Fin.ERREUR);
            return;
        }
        joueur.setMetadata(ParkourManager.ACTIVE_METADATA_TAG, new FixedMetadataValue(plugin, true));
        couperLeVol();
        if (joueur.getFoodLevel() <= 6) {
            joueur.setFoodLevel(7);
        }
        retirerEffets();
        tache = joueur.getScheduler().runAtFixedRate(plugin, t -> tic(), this::tacheRetiree, 1L, 1L);
        installerSiPret();
    }

    /**
     * Le vol et le double saut d'un autre plugin passent par le même droit du joueur : sans lui, deux appuis rapides sur saut ne font plus
     * rien. Il n'est pas rendu à la fin, la marque retirée suffit : le plugin qui l'avait donné le redonne, et un temps de vol fini entre
     * temps ne revient pas.
     */
    private void couperLeVol() {
        GameMode mode = joueur.getGameMode();
        joueur.setFlying(false);
        if (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE) {
            joueur.setAllowFlight(false);
        }
    }

    /** Choisit les premiers blocs d'une partie et y pose le joueur. Faux si un autre plugin refuse de le déplacer. */
    private boolean installer() {
        // Libre : de l'air dans le monde, et aucun des blocs déjà choisis pour ce joueur dans la colonne
        Set<Long> propres = new HashSet<>();
        Predicate<Bloc> libre = b -> monde.getBlockData(b.x(), b.y(), b.z()).getMaterial().isAir() && !touche(propres, b);
        float yaw = joueur.getLocation().getYaw();
        float pitch = joueur.getLocation().getPitch();
        List<BlockData> choix = regles.blocs(GenerateurSauts.difficulte(zone.difficulte(), 0, regles.departs()));
        blocDuDepart = choix.get(hasard.nextInt(choix.size()));
        List<Bloc> initiaux = new ArrayList<>();
        List<Bloc> autour = List.of();
        Bloc avant = null;
        Bloc depuis = zone.auHasard(hasard);
        if (regles.plateforme() > 0) {
            GenerateurSauts.Plateforme p = GenerateurSauts.plateforme(zone, regles.plateforme(), yaw,
                GenerateurSauts.ecart(zone.difficulte(), 0, regles.ecarts(), regles.departs()).min(), manager.blocsDesAutres(zone, uuid),
                regles.distanceAutres(), libre, hasard);
            if (p != null) {
                initiaux.add(p.centre());
                initiaux.add(p.premier());
                autour = p.autour();
                initiaux.forEach(b -> propres.add(b.cle()));
                autour.forEach(b -> propres.add(b.cle()));
                depuis = p.premier();
                // Le regard droit vers le premier bloc, un peu baissé
                yaw = p.yaw();
                pitch = 20f;
            }
        }
        for (int i = initiaux.size(); i < 2 + regles.blocsDevant(); i++) {
            Bloc suivant = choisir(depuis, avant, yaw, 0, libre);
            initiaux.add(suivant);
            propres.add(suivant.cle());
            // La tendance (deux montées de suite) se lit sur les deux derniers blocs posés, pas sur le point de départ
            avant = i == 0 ? null : depuis;
            depuis = suivant;
        }
        synchronized (this) {
            blocs.clear();
            fantomes.clear();
            envoyes.clear();
            for (Bloc b : autour) {
                ajouter(b, blocDuDepart);
            }
            for (Bloc b : initiaux) {
                ajouter(b, blocs.isEmpty() ? blocDuDepart : bloc(0));
                blocs.addLast(b);
            }
            autourDuDepart = autour;
            dernier = depuis;
            avantDernier = avant;
            visibles = List.copyOf(blocs);
            score = 0;
        }
        recordServeurDonne = false;
        enAirDepuis = 0;
        derniereHauteur = Double.NaN;
        platCompte = 0;
        debutNanos = System.nanoTime();
        Bloc premier = initiaux.get(0);
        Location arrivee = new Location(monde, premier.x() + 0.5, premier.y() + 1.5, premier.z() + 0.5, yaw, pitch);
        joueur.setFallDistance(0f);
        return teleporter(arrivee);
    }

    /** Un déplacement du plugin lui-même : l'écoute des téléportations ne l'arrête pas. */
    private boolean teleporter(Location ou) {
        teleportsDuPlugin++;
        try {
            return joueur.teleport(ou);
        } finally {
            teleportsDuPlugin--;
        }
    }

    /** Un des blocs du joueur est dans la colonne du candidat (deux blocs dessous, trois dessus) : le candidat gênerait. */
    private static boolean touche(Set<Long> propres, Bloc b) {
        for (int dy = -2; dy <= 3; dy++) {
            if (propres.contains(Bloc.cle(b.x(), b.y() + dy, b.z()))) {
                return true;
            }
        }
        return false;
    }

    private Bloc choisir(Bloc depuis, Bloc avant, float yaw, int scoreAtteint, Predicate<Bloc> libre) {
        List<Bloc> autres = manager.blocsDesAutres(zone, uuid);
        GenerateurSauts.Contexte c = new GenerateurSauts.Contexte(zone, depuis, avant, yaw, scoreAtteint, zone.difficulte(),
            regles.ecarts(), regles.monteeMax(), regles.departs(), autres, regles.distanceAutres(), libre, hasard);
        return GenerateurSauts.suivant(c).bloc();
    }

    /** Le bloc affiché pour un saut choisi à ce score : ceux de la difficulté atteinte, ou celui du départ pendant toute la partie. */
    private BlockData bloc(int scoreAtteint) {
        if (!regles.blocParSaut()) {
            return blocDuDepart;
        }
        List<BlockData> choix = regles.blocs(GenerateurSauts.difficulte(zone.difficulte(), scoreAtteint, regles.departs()));
        return choix.get(hasard.nextInt(choix.size()));
    }

    private void ajouter(Bloc b, BlockData donnees) {
        fantomes.put(b.cle(), new Fantome(b, donnees, SpigotConversionUtil.fromBukkitBlockData(donnees).getGlobalId()));
    }

    /**
     * Le premier bloc est envoyé dès que le client a reçu son morceau de monde (celui où le joueur arrive) : la partie commence,
     * les autres blocs suivent un à un quand leur morceau est arrivé. Avant, le client ne fait pas tomber le joueur : il ne
     * simule pas un monde qu'il n'a pas reçu.
     */
    private void installerSiPret() {
        if (etat != Etat.INSTALLATION) {
            return;
        }
        Bloc premier;
        synchronized (this) {
            premier = blocs.peekFirst();
        }
        if (premier == null || !joueur.isChunkSent(Chunk.getChunkKey(premier.x() >> 4, premier.z() >> 4))) {
            return;
        }
        dernierRenvoi = System.nanoTime();
        dernierMouvement = System.nanoTime();
        dernierSaut = System.nanoTime();
        if (!passer(Etat.INSTALLATION, Etat.ACTIVE)) {
            return;
        }
        envoyerTout();
        ConfigManager messages = plugin.getConfigManager();
        plugin.getPlayerDataManager().addInfiniGame(uuid);
        if (!entre) {
            entre = true;
            joueur.sendMessage(messages.getMessage(recordAvant > 0 ? "infini.debut" : "infini.debut-premier")
                .replace("{score}", String.valueOf(recordAvant)));
            recompenses.entree(joueur, zone, recordAvant);
        }
        afficher(messages.getMessage(recordAvant > 0 ? "infini.attente" : "infini.attente-premier")
            .replace("{record}", String.valueOf(recordAvant)));
        son(regles.sonDebut());
        recompenses.debut(joueur, zone, recordAvant, commandesDeFin);
    }

    /** Une partie de plus après une chute, avec les réglages du moment ; le mode fermé ou la zone déplacée entre-temps, le joueur sort. */
    private void relancer() {
        ReglesInfini neuves = manager.regles();
        Zone ici = manager.zone(zone.nom());
        if (!neuves.actif() || !neuves.relance() || ici == null || !ici.memeLieu(zone)) {
            terminer(Fin.ARRET);
            return;
        }
        if (!passer(Etat.PAUSE, Etat.INSTALLATION)) {
            return;
        }
        zone = ici;
        regles = neuves;
        recompenses = manager.recompenses();
        recordAvant = plugin.getPlayerDataManager().getInfiniBest(uuid, null);
        if (!installer()) {
            terminer(Fin.ERREUR);
            return;
        }
        installerSiPret();
    }

    // ------------------------------------------------------------------ envoi des blocs

    /** Envoie (ou renvoie) chaque bloc dont le morceau de monde est chez le client. */
    private void envoyerTout() {
        for (Fantome f : fantomes.values()) {
            envoyer(f);
        }
    }

    /** Les blocs dont le morceau de monde vient d'arriver chez le client et qui ne lui ont pas encore été envoyés. */
    private void envoyerLesAttendus() {
        if (envoyes.size() >= fantomes.size()) {
            return;
        }
        for (Fantome f : fantomes.values()) {
            if (!envoyes.contains(f.bloc().cle())) {
                envoyer(f);
            }
        }
    }

    private void envoyer(Fantome f) {
        Bloc b = f.bloc();
        if (joueur.isChunkSent(Chunk.getChunkKey(b.x() >> 4, b.z() >> 4))) {
            joueur.sendBlockChange(new Location(monde, b.x(), b.y(), b.z()), f.donnees());
            envoyes.add(b.cle());
        }
    }

    /** Remet chez le joueur l'état réel du monde à cette position. */
    private void restaurer(Bloc b) {
        BlockData reel;
        try {
            reel = monde.getBlockData(b.x(), b.y(), b.z());
        } catch (RuntimeException e) {
            reel = org.bukkit.Material.AIR.createBlockData();
        }
        joueur.sendBlockChange(new Location(monde, b.x(), b.y(), b.z()), reel);
    }

    /**
     * Les blocs sont renvoyés au joueur au tick suivant, une fois : un morceau de monde vient de lui être envoyé, ou il a cliqué
     * sur un bloc et le serveur lui a répondu.
     */
    void renvoyerBientot() {
        if (etat != Etat.ACTIVE || !renvoiDemande.compareAndSet(false, true)) {
            return;
        }
        joueur.getScheduler().runDelayed(plugin, t -> {
            renvoiDemande.set(false);
            if (etat == Etat.ACTIVE) {
                envoyerTout();
            }
        }, () -> renvoiDemande.set(false), 1L);
    }

    // ------------------------------------------------------------------ pendant la partie

    /** Appelé à chaque déplacement ou changement de regard du joueur (fil du joueur). */
    void bouge(Location de, Location vers) {
        if (etat != Etat.ACTIVE) {
            return;
        }
        long maintenant = System.nanoTime();
        dernierMouvement = maintenant;
        if (de.getX() != vers.getX() || de.getY() != vers.getY() || de.getZ() != vers.getZ()) {
            if (surUnBloc(vers)) {
                enAirDepuis = 0;
                platCompte = 0;
            } else if (regles.platDeplacements() > 0 && Math.abs(vers.getY() - derniereHauteur) < 0.0015) {
                // Hors de tout bloc, la hauteur d'un joueur change à chaque pas (gravité) : plusieurs pas à la même hauteur, c'est
                // de l'air solide pour un client truqué
                if (++platCompte >= regles.platDeplacements() && !surUnVraiBloc(vers)) {
                    plugin.getLogger().info(joueur.getName() + " : " + platCompte + " déplacements d'affilée hors des blocs à la même hauteur (y="
                        + vers.getY() + ", blocs " + visibles + "), partie arrêtée");
                    terminer(Fin.VOL);
                    return;
                }
            } else {
                platCompte = 0;
            }
            derniereHauteur = vers.getY();
        }
        if (joueur.isInsideVehicle()) {
            terminer(Fin.PORTE);
            return;
        }
        if (joueur.isFlying() || joueur.isGliding()) {
            plugin.getLogger().info(joueur.getName() + " : vol ou élytres pendant la partie, partie arrêtée");
            terminer(Fin.VOL);
            return;
        }
        if (!sautReussi(vers, maintenant)) {
            verifierChute(vers);
        }
    }

    private boolean sautReussi(Location vers, long maintenant) {
        Bloc cible;
        synchronized (this) {
            if (blocs.size() < 2) {
                return false;
            }
            var it = blocs.iterator();
            it.next();
            cible = it.next();
        }
        double d = regles.distanceValidation();
        double haut = cible.y() + 1;
        if (Math.abs(vers.getX() - (cible.x() + 0.5)) < d && Math.abs(vers.getZ() - (cible.z() + 0.5)) < d
            && vers.getY() <= haut + regles.hauteurValidation() && vers.getY() >= haut - 1.0
            && maintenant - dernierSaut >= regles.delaiMinSautNanos()) {
            saut(maintenant);
            return true;
        }
        return false;
    }

    private void saut(long maintenant) {
        Bloc nouveau;
        Bloc cible;
        synchronized (this) {
            int nouveauScore = score + 1;
            float yaw = joueur.getLocation().getYaw();
            Bloc ancien = blocs.pollFirst();
            if (ancien != null) {
                retirer(ancien);
            }
            autourDuDepart.forEach(this::retirer);
            autourDuDepart = List.of();
            Set<Long> propres = fantomes.keySet();
            Predicate<Bloc> libre = b -> monde.getBlockData(b.x(), b.y(), b.z()).getMaterial().isAir() && !touche(propres, b);
            nouveau = choisir(dernier, avantDernier, yaw, nouveauScore, libre);
            avantDernier = dernier;
            dernier = nouveau;
            blocs.addLast(nouveau);
            ajouter(nouveau, bloc(nouveauScore));
            envoyer(fantomes.get(nouveau.cle()));
            visibles = List.copyOf(blocs);
            cible = nouveau;
            score = nouveauScore;
        }
        dernierSaut = maintenant;
        int s = score;
        ConfigManager messages = plugin.getConfigManager();
        afficher(barre(messages, s));
        if (recordAvant > 0 && s == recordAvant + 1) {
            // Quand les parties s'enchaînent, le titre de la chute l'annonce : pas une ligne de chat par essai
            if (!regles.relance()) {
                joueur.sendMessage(messages.getMessage("infini.record-depasse"));
            }
            son(regles.sonRecord());
        }
        if (regles.particule() != null && regles.nombreParticules() > 0) {
            joueur.spawnParticle(regles.particule(), cible.x() + 0.5, cible.y() + 0.5, cible.z() + 0.5,
                regles.nombreParticules(), 0.005, 0.001, 0.005);
        }
        son(regles.sonSaut(s), cible);
        boolean premierRecordServeur = !recordServeurDonne && s > meilleurDuServeur();
        if (recompenses.saut(joueur, zone, s, recordAvant, premierRecordServeur, commandesDeFin)) {
            recordServeurDonne = true;
        }
    }

    /** Un bloc que le joueur vient de quitter : l'état réel du monde revient à sa place. */
    private void retirer(Bloc b) {
        fantomes.remove(b.cle());
        envoyes.remove(b.cle());
        restaurer(b);
    }

    /** Montre ce texte dans la barre d'action et l'y garde jusqu'au suivant. */
    private void afficher(String texte) {
        Component c = texte.isBlank() ? null : LegacyComponentSerializer.legacySection().deserialize(texte);
        barre = c;
        if (c != null) {
            joueur.sendActionBar(c);
        }
    }

    /** Barre d'action d'un saut : le score, et le joueur juste devant au classement (gardé trié, relu seulement après un record). */
    private String barre(ConfigManager messages, int s) {
        PlayerDataManager donnees = plugin.getPlayerDataManager();
        PlayerDataManager.ClassementInfini classement = donnees.getClassementInfini(null);
        PlayerDataManager.EntreeInfinie devant = classement.devant(uuid, s);
        String texte = messages.getMessage(classement.entries().isEmpty() ? "infini.score" : devant == null ? "infini.score-premier" : "infini.score-devant")
            .replace("{score}", String.valueOf(s)).replace("{record}", String.valueOf(recordAvant));
        if (devant == null) {
            return texte;
        }
        String nom = donnees.getName(devant.uuid());
        return texte.replace("{joueur}", nom != null ? nom : messages.getText("placeholders.inconnu"))
            .replace("{meilleur}", String.valueOf(devant.score()));
    }

    private int meilleurDuServeur() {
        var entrees = plugin.getPlayerDataManager().getClassementInfini(null).entries();
        return entrees.isEmpty() ? Integer.MAX_VALUE : entrees.get(0).score();
    }

    private void verifierChute(Location vers) {
        Bloc courant;
        int plusHaut = Integer.MIN_VALUE;
        synchronized (this) {
            courant = blocs.peekFirst();
            for (Bloc b : blocs) {
                plusHaut = Math.max(plusHaut, b.y());
            }
        }
        if (courant == null) {
            return;
        }
        int pieds = vers.getBlockY();
        if (pieds < courant.y() - regles.blocsSousLeBloc() || pieds > plusHaut + regles.blocsAuDessus()) {
            terminer(Fin.TOMBE);
        }
    }

    /** Un déplacement du plugin lui-même (départ, retour) ou d'un autre : vu par l'événement de téléportation. */
    void teleporte(Location de, Location vers) {
        if ((etat != Etat.ACTIVE && etat != Etat.PAUSE) || teleportsDuPlugin > 0) {
            return;
        }
        if (de.getWorld() != vers.getWorld() || de.distance(vers) > regles.distanceTeleportation()) {
            terminer(vers.getWorld() != monde ? Fin.MONDE : Fin.TELEPORTE);
        }
    }

    // ------------------------------------------------------------------ tâche du joueur

    private void tic() {
        tics++;
        Etat e = etat;
        if (e == Etat.FINIE) {
            return;
        }
        if (!joueur.isOnline()) {
            terminer(Fin.QUITTE);
            return;
        }
        if (e == Etat.PAUSE) {
            if (joueur.getWorld() != monde) {
                terminer(Fin.MONDE);
            } else if (joueur.isDead()) {
                terminer(Fin.ARRET);
            } else if (tics >= relanceAuTic) {
                relancer();
            }
            return;
        }
        if (e == Etat.INSTALLATION) {
            installerSiPret();
            if (etat == Etat.INSTALLATION && System.nanoTime() - debutNanos > regles.installationNanos()) {
                terminer(Fin.ERREUR);
            }
            return;
        }
        long maintenant = System.nanoTime();
        envoyerLesAttendus();
        // À chaque tick : un joueur qui saute sans cesse ne touche son bloc qu'un tick sur douze
        if (controlerAir(maintenant)) {
            return;
        }
        Component texte = barre;
        if (texte != null && tics % BARRE_TICKS == 0) {
            joueur.sendActionBar(texte);
        }
        if (tics % 5 != 0) {
            return;
        }
        if (joueur.getWorld() != monde) {
            terminer(Fin.MONDE);
            return;
        }
        if (joueur.isDead()) {
            terminer(Fin.ARRET);
            return;
        }
        if (joueur.isInsideVehicle()) {
            terminer(Fin.PORTE);
            return;
        }
        if (joueur.isFlying() || joueur.isGliding()) {
            plugin.getLogger().info(joueur.getName() + " : vol ou élytres pendant la partie, partie arrêtée");
            terminer(Fin.VOL);
            return;
        }
        if (regles.inactiviteSecondes() > 0 && maintenant - dernierMouvement > regles.inactiviteSecondes() * 1_000_000_000L) {
            terminer(Fin.INACTIF);
            return;
        }
        if (tics % 20 == 0) {
            retirerEffets();
        }
        if (maintenant - dernierRenvoi > regles.renvoiNanos()) {
            dernierRenvoi = maintenant;
            envoyerTout();
        }
    }

    /**
     * Le serveur laisse un joueur marcher sur de l'air, et son indicateur « au sol » ne vaut rien ici (il retombe à faux à chaque tick
     * pour un joueur immobile sur un bloc que le serveur ne connaît pas). La partie regarde donc la position : un joueur est appuyé
     * s'il est à hauteur du dessus d'un de ses blocs (ou d'un vrai bloc) et au-dessus de lui ; sinon il est en l'air. Plus longtemps
     * que {@code controle.vol-secondes} (un saut en dure moins d'une), il vole.
     */
    private boolean controlerAir(long maintenant) {
        Location l = joueur.getLocation();
        if (surUnBloc(l)) {
            enAirDepuis = 0;
            return false;
        }
        if (enAirDepuis == 0) {
            enAirDepuis = maintenant;
            return false;
        }
        if (maintenant - enAirDepuis > regles.volNanos()) {
            // Un vrai bloc sous le joueur (une saillie dans la zone) est un appui valable
            if (surUnVraiBloc(l)) {
                enAirDepuis = 0;
                return false;
            }
            plugin.getLogger().info(joueur.getName() + " : en l'air depuis plus de " + regles.volNanos() / 1_000_000L + " ms (x=" + l.getX()
                + " y=" + l.getY() + " z=" + l.getZ() + ", blocs " + visibles + "), partie arrêtée");
            terminer(Fin.VOL);
            return true;
        }
        return false;
    }

    /** À hauteur du dessus d'un des blocs du joueur, et au-dessus de lui (la moitié du bloc et celle du joueur). */
    private boolean surUnBloc(Location l) {
        for (Fantome f : fantomes.values()) {
            Bloc b = f.bloc();
            if (Math.abs(l.getX() - (b.x() + 0.5)) < 0.85 && Math.abs(l.getZ() - (b.z() + 0.5)) < 0.85
                && Math.abs(l.getY() - (b.y() + 1)) < 0.02) {
                return true;
            }
        }
        return false;
    }

    private boolean surUnVraiBloc(Location l) {
        double y = l.getY() - 0.1;
        double[] decalages = {0.0, 0.3, -0.3};
        for (double dx : decalages) {
            for (double dz : decalages) {
                if (!monde.getBlockData(floor(l.getX() + dx), floor(y), floor(l.getZ() + dz)).getMaterial().isAir()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private void retirerEffets() {
        List<PotionEffectType> interdits = plugin.getConfigManager().getForbiddenEffects();
        for (PotionEffectType type : interdits) {
            if (joueur.hasPotionEffect(type)) {
                joueur.removePotionEffect(type);
            }
        }
    }

    /** La tâche du joueur est retirée par le serveur (joueur parti, monde déchargé) : la partie se termine. */
    private void tacheRetiree() {
        try {
            terminer(Fin.QUITTE);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Mode infini : fin de la partie de " + joueur.getName() + " impossible : " + e);
        }
    }

    // ------------------------------------------------------------------ fin

    /** Termine la partie, sur le fil du joueur ; une chute la relance quand {@code apres-chute} le demande, tout le reste fait sortir du mode. */
    public void terminer(Fin fin) {
        if (fin == Fin.TOMBE && regles.relance()) {
            tomber();
            return;
        }
        boolean comptee;
        synchronized (this) {
            if (etat == Etat.FINIE) {
                return;
            }
            // Entre deux parties, la dernière est déjà comptée
            comptee = etat == Etat.PAUSE;
            etat = Etat.FINIE;
        }
        ScheduledTask t = tache;
        if (t != null) {
            t.cancel();
        }
        manager.retirer(this);
        retirerLesBlocs();
        joueur.removeMetadata(ParkourManager.ACTIVE_METADATA_TAG, plugin);
        joueur.setFallDistance(0f);

        ConfigManager messages = plugin.getConfigManager();
        int s = score;
        PlayerDataManager.ResultatInfini resultat = comptee ? null : compter(fin);
        if (fin == Fin.ERREUR) {
            joueur.sendMessage(messages.getMessage("infini.erreur"));
        } else {
            if (fin.raison != null) {
                joueur.sendMessage(messages.getMessage("infini.fin") + messages.getText("infini.raisons." + fin.raison));
            }
            if (regles.relance()) {
                int record = plugin.getPlayerDataManager().getInfiniBest(uuid, null);
                joueur.sendMessage(accorder(messages.getMessage(record > 0 ? "infini.sortie" : "infini.sortie-sans-record"), record)
                    .replace("{record}", String.valueOf(record)));
            } else {
                // Une partie arrêtée par le joueur, par le staff ou par le plugin n'est pas une chute
                joueur.sendMessage(messages.getMessage(fin == Fin.ARRET || fin == Fin.PLUGIN ? "infini.arret" : "infini.chute")
                    .replace("{score}", String.valueOf(s)));
                if (resultat != null && resultat.record() && resultat.ancien() > 0) {
                    joueur.sendMessage(messages.getMessage("infini.record").replace("{ancien}", String.valueOf(resultat.ancien())));
                }
            }
        }
        if (fin.retour && !joueur.isDead()) {
            Location retour = zone.emplacementChute();
            if (retour != null) {
                teleporter(retour);
            }
        }
        joueur.setFallDistance(0f);
        if (!comptee) {
            clore(s);
        }
        // À l'arrêt du serveur, le plugin de la commande est peut-être déjà arrêté
        if (entre && !Bukkit.isStopping()) {
            recompenses.sortie(joueur, zone, s, recordAvant);
        }
    }

    /** Une chute quand les parties s'enchaînent : le score est compté et écrit devant les yeux du joueur, qui finit de tomber en le lisant. */
    private void tomber() {
        if (!passer(Etat.ACTIVE, Etat.PAUSE)) {
            return;
        }
        relanceAuTic = tics + regles.relanceTicks();
        retirerLesBlocs();
        barre = null;
        int s = score;
        PlayerDataManager.ResultatInfini resultat = compter(Fin.TOMBE);
        if (s > 0) {
            ConfigManager messages = plugin.getConfigManager();
            String sousTitre = !resultat.record() ? "infini.relance.sous-titre"
                : resultat.ancien() > 0 ? "infini.relance.sous-titre-record" : "infini.relance.sous-titre-premier";
            LegacyComponentSerializer lecteur = LegacyComponentSerializer.legacySection();
            joueur.showTitle(Title.title(
                lecteur.deserialize(accorder(messages.getText("infini.relance.titre"), s).replace("{score}", String.valueOf(s))),
                lecteur.deserialize(accorder(messages.getText(sousTitre), resultat.ancien()).replace("{record}", String.valueOf(resultat.ancien()))),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1300), Duration.ofMillis(300))));
        }
        clore(s);
    }

    /** « {s} » d'un texte : la marque du pluriel à partir de deux sauts. */
    private static String accorder(String texte, int nombre) {
        return texte.replace("{s}", nombre > 1 ? "s" : "");
    }

    /** Les paquets de correction du serveur ne sont plus réécrits, puis chaque position retrouve son état réel. */
    private void retirerLesBlocs() {
        List<Bloc> aRendre = new ArrayList<>();
        for (Fantome f : fantomes.values()) {
            aRendre.add(f.bloc());
        }
        fantomes.clear();
        envoyes.clear();
        visibles = List.of();
        for (Bloc b : aRendre) {
            restaurer(b);
        }
    }

    /** Enregistre le score de la partie, et l'écrit en console : de quoi vérifier après coup un score suspect. */
    private PlayerDataManager.ResultatInfini compter(Fin fin) {
        PlayerDataManager donnees = plugin.getPlayerDataManager();
        int s = score;
        if (s <= 0) {
            return new PlayerDataManager.ResultatInfini(donnees.getInfiniBest(uuid, zone.nom()), false);
        }
        long secondes = (System.nanoTime() - debutNanos) / 1_000_000_000L;
        PlayerDataManager.ResultatInfini resultat = donnees.recordInfini(uuid, joueur.getName(), zone.nom(), s, (int) secondes);
        if (resultat.record()) {
            donnees.savePlayerDataAsync();
        }
        plugin.getLogger().info(joueur.getName() + " a fait " + s + " sauts au mode infini, zone '" + zone.nom() + "', "
            + secondes + " s, fin : " + fin.name().toLowerCase(java.util.Locale.ROOT)
            + (resultat.record() ? " (record, ancien : " + resultat.ancien() + ")" : ""));
        return resultat;
    }

    /** Le son et les récompenses de fin d'une partie. */
    private void clore(int s) {
        son(regles.sonFin());
        List<String> aLaFin;
        synchronized (commandesDeFin) {
            aLaFin = new ArrayList<>(commandesDeFin);
            commandesDeFin.clear();
        }
        for (String commande : aLaFin) {
            recompenses.executer(commande, joueur);
        }
        recompenses.fin(joueur, zone, s, recordAvant);
    }

    // ------------------------------------------------------------------ sons

    private void son(ReglesInfini.Son son) {
        son(son, null);
    }

    private void son(ReglesInfini.Son son, Bloc ou) {
        if (son == null) {
            return;
        }
        Location l = ou == null ? joueur.getLocation() : new Location(monde, ou.x() + 0.5, ou.y() + 0.5, ou.z() + 0.5);
        joueur.playSound(l, son.son(), SoundCategory.MASTER, son.volume(), son.hauteur());
    }
}
