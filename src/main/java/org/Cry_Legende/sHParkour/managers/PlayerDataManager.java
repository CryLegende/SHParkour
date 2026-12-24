package org.Cry_Legende.sHParkour.managers;

import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.objects.InterruptedRun;
import org.Cry_Legende.sHParkour.objects.MedalEvaluator;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Données persistantes des joueurs (playerdata.yml) :
 * <pre>
 * players:
 *   &lt;uuid&gt;:
 *     name: Pseudo                 # dernier pseudo connu (classements, /parkour resettime hors ligne)
 *     best-times: {usine: 19850}   # meilleur temps en ms
 *     record-dates: {usine: ...}   # date (epoch ms) du meilleur temps
 *     passages: {usine: [6420]}    # temps à chaque checkpoint de la course du meilleur temps, en ms
 *     detrone: {parcours: usine, nom: Usine}   # première place perdue pendant son absence, à lui dire (la dernière seulement)
 *     reprise: {parcours: usine, nom: Usine, points: 5f3a, passages: [6420], depart: ..., limite: ...}   # course coupée à reprendre
 *     completed: [usine]           # parcours déjà terminés : la récompense de première fois est acquise
 *     checkpoint-rewards: {...}    # récompenses de checkpoint déjà données ; les médailles de temps y sont aussi (index 1000 + position)
 *     infini: {secret: {score: 63, secondes: 119, date: ...}}   # meilleur score du mode infini, par zone
 *     parties: 26                  # parties du mode infini commencées
 * </pre>
 * Les tables sont concurrentes : les arrivées s'écrivent depuis le fil du joueur (région ou principal), les placeholders et
 * la sauvegarde lisent depuis d'autres fils.
 */
public class PlayerDataManager {

    /** Une ligne de classement. date vaut 0 pour les temps enregistrés avant que la date soit conservée. */
    public record Entry(UUID uuid, long time, long date) {
    }

    /** Classement trié d'un parcours, avec la position de chaque joueur (1 = premier). */
    public record Leaderboard(List<Entry> entries, Map<UUID, Integer> ranks) {
        static final Leaderboard EMPTY = new Leaderboard(List.of(), Map.of());
    }

    /**
     * Résultat d'une arrivée : ancien record (-1 s'il n'y en avait pas), première arrivée ou non, et le joueur à qui elle prend la
     * première place du classement (null si elle ne la prend à personne).
     */
    public record FinishResult(long previousBest, boolean newBest, boolean firstCompletion, @Nullable UUID dethroned) {
    }

    /** Première place perdue pendant l'absence d'un joueur : nom interne et nom affiché du parcours. */
    public record Dethroning(String parkour, String displayName) {
    }

    /**
     * Meilleur score d'un joueur dans une zone du mode infini : sauts, durée de la partie (secondes), date (ms). Un score repris sans
     * date connue porte un petit numéro d'ordre à la place : à score égal, le plus petit nombre est classé le premier.
     */
    public record ScoreInfini(int score, int secondes, long date) {
    }

    /** Une ligne du classement du mode infini. */
    public record EntreeInfinie(UUID uuid, int score, int secondes, long date) {
    }

    /** Classement du mode infini, trié, avec la place de chaque joueur (1 = premier). */
    public record ClassementInfini(List<EntreeInfinie> entries, Map<UUID, Integer> ranks) {
        static final ClassementInfini VIDE = new ClassementInfini(List.of(), Map.of());

        /**
         * Le joueur juste devant celui-ci pendant une partie où il a fait {@code score} sauts : devant lui par leurs records, et pas
         * encore dépassé par cette partie. Null quand personne n'est devant.
         */
        @Nullable
        public EntreeInfinie devant(UUID uuid, int score) {
            Integer rang = ranks.get(uuid);
            int i = rang == null ? entries.size() - 1 : rang - 2;
            while (i >= 0 && entries.get(i).score() < score) {
                i--;
            }
            return i < 0 ? null : entries.get(i);
        }
    }

    /** Résultat d'une partie du mode infini : ancien record (0 sans score) et record battu ou non. */
    public record ResultatInfini(int ancien, boolean record) {
    }

    private static final Comparator<EntreeInfinie> RANG_INFINI = Comparator
        .comparingInt(EntreeInfinie::score).reversed()
        .thenComparingLong(EntreeInfinie::date)
        .thenComparingInt(EntreeInfinie::secondes)
        .thenComparing(entry -> entry.uuid().toString());

    private static final Comparator<Entry> RANKING = Comparator
        .comparingLong(Entry::time)
        .thenComparingLong(Entry::date)
        .thenComparing(entry -> entry.uuid().toString());

    private final SHParkour plugin;
    private final File playerDataFile;
    private final Map<UUID, Map<String, Long>> bestTimes = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> recordDates = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, List<Long>>> passages = new ConcurrentHashMap<>();
    private final Map<UUID, Dethroning> dethronings = new ConcurrentHashMap<>();
    private final Map<UUID, InterruptedRun> interruptedRuns = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> completed = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Set<Integer>>> claimedCheckpointRewards = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    /** Mode infini : meilleur score par joueur et par zone (clé de zone en minuscules). */
    private final Map<UUID, Map<String, ScoreInfini>> scoresInfini = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> partiesInfini = new ConcurrentHashMap<>();
    /** Classements du mode infini, par zone (« » pour tous les joueurs toutes zones confondues), invalidés à chaque changement. */
    private final Map<String, ClassementInfini> classementsInfini = new ConcurrentHashMap<>();
    /** Classements triés, invalidés à chaque changement de temps sur le parcours. */
    private final Map<String, Leaderboard> leaderboards = new ConcurrentHashMap<>();

    // Sauvegardes : le texte du fichier est construit et écrit sous writeLock, d'après l'état de la mémoire à ce moment-là,
    // donc la dernière écriture est toujours la plus récente. saveQueued regroupe les demandes rapprochées en une seule.
    private final Object writeLock = new Object();
    private volatile boolean dirty;
    private final AtomicBoolean saveQueued = new AtomicBoolean();

    public PlayerDataManager(SHParkour plugin) {
        this.plugin = plugin;
        this.playerDataFile = new File(plugin.getDataFolder(), "playerdata.yml");
    }

    public void loadPlayerData() {
        ConfigurationSection playersSection = readFile(playerDataFile, plugin.getLogger()).getConfigurationSection("players");
        if (playersSection == null) {
            return;
        }

        for (String uuidString : playersSection.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidString);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("playerdata.yml : UUID invalide ignoré : " + uuidString);
                continue;
            }
            ConfigurationSection section = playersSection.getConfigurationSection(uuidString);
            if (section == null) {
                continue;
            }

            String name = section.getString("name");
            if (name != null && !name.isBlank()) {
                names.put(uuid, name);
            }

            Map<String, Long> times = readLongs(section.getConfigurationSection("best-times"));
            if (!times.isEmpty()) {
                bestTimes.put(uuid, times);
            }
            Map<String, Long> dates = readLongs(section.getConfigurationSection("record-dates"));
            dates.keySet().retainAll(times.keySet());
            if (!dates.isEmpty()) {
                recordDates.put(uuid, dates);
            }

            ConfigurationSection passagesSection = section.getConfigurationSection("passages");
            if (passagesSection != null) {
                Map<String, List<Long>> read = new ConcurrentHashMap<>();
                for (String parkour : passagesSection.getKeys(false)) {
                    read.put(parkour.toLowerCase(Locale.ROOT), List.copyOf(passagesSection.getLongList(parkour)));
                }
                read.keySet().retainAll(times.keySet());
                if (!read.isEmpty()) {
                    passages.put(uuid, read);
                }
            }
            String lost = section.getString("detrone.parcours");
            if (lost != null) {
                dethronings.put(uuid, new Dethroning(lost, section.getString("detrone.nom", lost)));
            }
            String interrupted = section.getString("reprise.parcours");
            List<Long> reached = section.getLongList("reprise.passages");
            if (interrupted != null && !reached.isEmpty()) {
                interruptedRuns.put(uuid, new InterruptedRun(interrupted, section.getString("reprise.nom", interrupted),
                    section.getString("reprise.points", ""), List.copyOf(reached), section.getLong("reprise.depart"),
                    section.getLong("reprise.limite")));
            }

            // Fichiers d'avant "completed" : un joueur qui a un temps a déjà touché la récompense de première fois.
            Set<String> done = ConcurrentHashMap.newKeySet();
            section.getStringList("completed").forEach(parkour -> done.add(parkour.toLowerCase(Locale.ROOT)));
            done.addAll(times.keySet());
            if (!done.isEmpty()) {
                completed.put(uuid, done);
            }

            ConfigurationSection checkpointRewardsSection = section.getConfigurationSection("checkpoint-rewards");
            Map<String, Set<Integer>> playerClaims = new ConcurrentHashMap<>();
            if (checkpointRewardsSection != null) {
                for (String parkourName : checkpointRewardsSection.getKeys(false)) {
                    List<Integer> checkpointIndices = checkpointRewardsSection.getIntegerList(parkourName);
                    if (!checkpointIndices.isEmpty()) {
                        Set<Integer> claims = ConcurrentHashMap.newKeySet();
                        claims.addAll(checkpointIndices);
                        playerClaims.put(parkourName.toLowerCase(Locale.ROOT), claims);
                    }
                }
            }
            if (!playerClaims.isEmpty()) {
                claimedCheckpointRewards.put(uuid, playerClaims);
            }

            ConfigurationSection infiniSection = section.getConfigurationSection("infini");
            if (infiniSection != null) {
                Map<String, ScoreInfini> zones = new ConcurrentHashMap<>();
                for (String zone : infiniSection.getKeys(false)) {
                    ConfigurationSection z = infiniSection.getConfigurationSection(zone);
                    if (z != null && z.getInt("score") > 0) {
                        zones.put(zone.toLowerCase(Locale.ROOT), new ScoreInfini(z.getInt("score"), z.getInt("secondes"), z.getLong("date")));
                    }
                }
                if (!zones.isEmpty()) {
                    scoresInfini.put(uuid, zones);
                }
            }
            int parties = section.getInt("parties");
            if (parties > 0) {
                partiesInfini.put(uuid, parties);
            }
        }

        plugin.getLogger().info("Données de " + bestTimes.size() + " joueurs chargées, " + scoresInfini.size() + " avec un score du mode infini.");
        resolveMissingNames();
    }

    /**
     * Contenu du fichier, vide s'il n'existe pas. Un fichier illisible est gardé de côté : la sauvegarde suivante effacerait tous les
     * temps, et chaque récompense de première arrivée serait redonnée.
     */
    static YamlConfiguration readFile(File file, Logger log) {
        YamlConfiguration config = new YamlConfiguration();
        if (!file.exists()) {
            return config;
        }
        try {
            config.load(file);
            return config;
        } catch (IOException | InvalidConfigurationException e) {
            File kept = new File(file.getParentFile(), file.getName() + ".illisible");
            log.log(Level.SEVERE, file.getName() + " illisible, gardé sous le nom " + kept.getName()
                + " : les temps repartent de zéro tant qu'il n'est pas remis en place, serveur éteint", e);
            file.renameTo(kept);
            return new YamlConfiguration();
        }
    }

    private static Map<String, Long> readLongs(@Nullable ConfigurationSection section) {
        Map<String, Long> values = new ConcurrentHashMap<>();
        if (section != null) {
            for (String key : section.getKeys(false)) {
                values.put(key.toLowerCase(Locale.ROOT), section.getLong(key));
            }
        }
        return values;
    }

    /**
     * Les fichiers d'avant le champ "name" n'ont que des UUID : le pseudo est relu une fois depuis les
     * données du serveur, puis conservé. Évite qu'un placeholder de classement lise le disque à chaque appel.
     */
    private void resolveMissingNames() {
        Set<UUID> known = new HashSet<>(bestTimes.keySet());
        known.addAll(completed.keySet());
        known.addAll(claimedCheckpointRewards.keySet());
        known.addAll(scoresInfini.keySet());
        int resolved = 0;
        for (UUID uuid : known) {
            if (names.containsKey(uuid)) {
                continue;
            }
            String name = Bukkit.getOfflinePlayer(uuid).getName();
            if (name != null && !name.isBlank()) {
                names.put(uuid, name);
                resolved++;
            }
        }
        if (resolved > 0) {
            dirty = true;
            plugin.getLogger().info(resolved + " pseudos de joueurs retrouvés pour les classements.");
        }
    }

    /** Sauvegarde synchrone (arrêt du plugin, commande admin). */
    public void savePlayerData() {
        if (writeNow()) {
            plugin.getLogger().info("Toutes les données des joueurs ont été sauvegardées.");
        }
    }

    /**
     * Sauvegarde si des données ont changé (arrivée, récompense, déconnexion, sauvegarde périodique) : le texte du fichier
     * est construit et écrit hors du thread principal. Plusieurs demandes rapprochées donnent une seule écriture.
     */
    public void savePlayerDataAsync() {
        if (!dirty || !saveQueued.compareAndSet(false, true)) {
            return;
        }
        try {
            plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
                saveQueued.set(false);
                writeNow();
            });
        } catch (RuntimeException e) {
            saveQueued.set(false); // plugin en cours d'arrêt : l'écriture de onDisable s'en charge
        }
    }

    private boolean writeNow() {
        synchronized (writeLock) {
            try {
                // Fichier temporaire puis renommage : un arrêt brutal pendant l'écriture ne laisse pas un fichier tronqué.
                String data = snapshot();
                File tmp = new File(playerDataFile.getParentFile(), playerDataFile.getName() + ".tmp");
                Files.writeString(tmp.toPath(), data, StandardCharsets.UTF_8);
                Files.move(tmp.toPath(), playerDataFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return true;
            } catch (IOException e) {
                dirty = true; // à reprendre à la prochaine sauvegarde
                plugin.getLogger().log(Level.SEVERE, "Impossible de sauvegarder playerdata.yml", e);
                return false;
            }
        }
    }

    /** Recopie les données en mémoire dans un YAML et renvoie le texte à écrire (sous writeLock). */
    private String snapshot() {
        dirty = false;
        long now = System.currentTimeMillis();
        interruptedRuns.values().removeIf(run -> run.remaining(now) <= 0);
        YamlConfiguration config = new YamlConfiguration();

        Set<UUID> allPlayers = new HashSet<>();
        allPlayers.addAll(bestTimes.keySet());
        allPlayers.addAll(completed.keySet());
        allPlayers.addAll(claimedCheckpointRewards.keySet());
        allPlayers.addAll(scoresInfini.keySet());
        allPlayers.addAll(partiesInfini.keySet());
        allPlayers.addAll(interruptedRuns.keySet());

        for (UUID uuid : allPlayers) {
            String base = "players." + uuid;
            String name = names.get(uuid);
            if (name != null) {
                config.set(base + ".name", name);
            }
            Map<String, Long> playerTimes = bestTimes.get(uuid);
            if (playerTimes != null) {
                playerTimes.forEach((parkour, time) -> config.set(base + ".best-times." + parkour, time));
            }
            Map<String, Long> dates = recordDates.get(uuid);
            if (dates != null) {
                dates.forEach((parkour, date) -> config.set(base + ".record-dates." + parkour, date));
            }
            Map<String, List<Long>> playerPassages = passages.get(uuid);
            if (playerPassages != null) {
                playerPassages.forEach((parkour, list) -> config.set(base + ".passages." + parkour, list));
            }
            Dethroning lost = dethronings.get(uuid);
            if (lost != null) {
                config.set(base + ".detrone.parcours", lost.parkour());
                config.set(base + ".detrone.nom", lost.displayName());
            }
            InterruptedRun run = interruptedRuns.get(uuid);
            if (run != null) {
                config.set(base + ".reprise.parcours", run.parkour());
                config.set(base + ".reprise.nom", run.displayName());
                config.set(base + ".reprise.points", run.layout());
                config.set(base + ".reprise.passages", run.passages());
                config.set(base + ".reprise.depart", run.startedAt());
                config.set(base + ".reprise.limite", run.expiresAt());
            }
            Set<String> done = completed.get(uuid);
            if (done != null && !done.isEmpty()) {
                config.set(base + ".completed", done.stream().sorted().toList());
            }
            Map<String, Set<Integer>> playerClaims = claimedCheckpointRewards.get(uuid);
            if (playerClaims != null) {
                playerClaims.forEach((parkour, claims) ->
                    config.set(base + ".checkpoint-rewards." + parkour, claims.stream().sorted().toList()));
            }
            Map<String, ScoreInfini> zones = scoresInfini.get(uuid);
            if (zones != null) {
                zones.forEach((zone, score) -> {
                    config.set(base + ".infini." + zone + ".score", score.score());
                    config.set(base + ".infini." + zone + ".secondes", score.secondes());
                    config.set(base + ".infini." + zone + ".date", score.date());
                });
            }
            Integer parties = partiesInfini.get(uuid);
            if (parties != null && parties > 0) {
                config.set(base + ".parties", parties);
            }
        }

        return config.saveToString();
    }

    // --- Pseudos ---------------------------------------------------------------------------------

    /** Mémorise le pseudo actuel du joueur (connexion, arrivée). */
    public void rememberName(UUID uuid, String name) {
        if (!name.equals(names.put(uuid, name)) && hasData(uuid)) {
            dirty = true;
        }
    }

    private boolean hasData(UUID uuid) {
        return bestTimes.containsKey(uuid) || completed.containsKey(uuid) || claimedCheckpointRewards.containsKey(uuid)
            || scoresInfini.containsKey(uuid) || partiesInfini.containsKey(uuid);
    }

    /** Dernier pseudo connu, ou null. */
    @Nullable
    public String getName(UUID uuid) {
        return names.get(uuid);
    }

    /**
     * Retrouve un joueur par son pseudo parmi ceux qui ont des données, sans requête Mojang
     * (le proxy est en online-mode : Bukkit.getOfflinePlayer(nom) rendrait l'UUID premium, pas celui du réseau).
     * À pseudo égal, préfère le compte qui a un temps sur ce parcours.
     */
    @Nullable
    public UUID findPlayer(String name, String parkourName) {
        String parkour = parkourName.toLowerCase(Locale.ROOT);
        UUID match = null;
        for (Map.Entry<UUID, String> entry : names.entrySet()) {
            if (!entry.getValue().equalsIgnoreCase(name)) {
                continue;
            }
            if (getBestTime(entry.getKey(), parkour) != -1) {
                return entry.getKey();
            }
            if (match == null) {
                match = entry.getKey();
            }
        }
        return match;
    }

    // --- Temps -----------------------------------------------------------------------------------

    public long getBestTime(UUID uuid, String parkourName) {
        Map<String, Long> playerTimes = bestTimes.get(uuid);
        return playerTimes == null ? -1L : playerTimes.getOrDefault(parkourName.toLowerCase(Locale.ROOT), -1L);
    }

    /** Date (epoch ms) du meilleur temps, 0 si inconnue. */
    public long getRecordDate(UUID uuid, String parkourName) {
        Map<String, Long> dates = recordDates.get(uuid);
        return dates == null ? 0L : dates.getOrDefault(parkourName.toLowerCase(Locale.ROOT), 0L);
    }

    /** Temps à chaque checkpoint de la course du record, vide sans record ou pour un record d'avant leur mesure. */
    public List<Long> getPassages(UUID uuid, String parkourName) {
        Map<String, List<Long>> own = passages.get(uuid);
        return own == null ? List.of() : own.getOrDefault(parkourName.toLowerCase(Locale.ROOT), List.of());
    }

    /** Note la première place perdue par un joueur absent ; remplace celle qu'on ne lui a pas encore dite. */
    public void setDethroning(UUID uuid, Dethroning lost) {
        dethronings.put(uuid, lost);
        dirty = true;
    }

    public boolean hasDethroning(UUID uuid) {
        return dethronings.containsKey(uuid);
    }

    /** Prend (et oublie) la première place perdue pendant l'absence de ce joueur, ou null. */
    @Nullable
    public Dethroning takeDethroning(UUID uuid) {
        Dethroning lost = dethronings.remove(uuid);
        if (lost != null) {
            dirty = true;
        }
        return lost;
    }

    /** Retient la course coupée d'un joueur ; remplace la précédente. */
    public void setInterruptedRun(UUID uuid, InterruptedRun run) {
        interruptedRuns.put(uuid, run);
        dirty = true;
    }

    /** Course coupée de ce joueur, ou null. Son délai peut être passé. */
    @Nullable
    public InterruptedRun getInterruptedRun(UUID uuid) {
        return interruptedRuns.get(uuid);
    }

    /** Oublie cette course-là. Faux si elle ne l'attendait plus : de deux demandes en même temps, une seule l'obtient. */
    public boolean removeInterruptedRun(UUID uuid, @Nullable InterruptedRun run) {
        boolean removed = run != null && interruptedRuns.remove(uuid, run);
        if (removed) {
            dirty = true;
        }
        return removed;
    }

    @Nullable
    private UUID leader(String parkour) {
        List<Entry> entries = getLeaderboard(parkour).entries();
        return entries.isEmpty() ? null : entries.getFirst().uuid();
    }

    /**
     * Enregistre une arrivée : met à jour le record si le temps est meilleur et marque le parcours comme terminé.
     *
     * @param runPassages temps à chaque checkpoint de cette course
     */
    public FinishResult recordFinish(UUID uuid, String name, String parkourName, long time, List<Long> runPassages) {
        String parkour = parkourName.toLowerCase(Locale.ROOT);
        rememberName(uuid, name);
        long previous = getBestTime(uuid, parkour);
        boolean newBest = previous == -1 || time < previous;
        long now = System.currentTimeMillis();
        UUID dethroned = null;
        if (newBest) {
            UUID before = leader(parkour);
            bestTimes.computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>()).put(parkour, time);
            recordDates.computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>()).put(parkour, now);
            passages.computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>()).put(parkour, List.copyOf(runPassages));
            leaderboards.remove(parkour);
            if (before != null && !before.equals(uuid) && uuid.equals(leader(parkour))) {
                dethroned = before;
            }
        }
        boolean first = completed.computeIfAbsent(uuid, ignored -> ConcurrentHashMap.newKeySet()).add(parkour);
        dirty = true;
        return new FinishResult(previous, newBest, first, dethroned);
    }

    /** Classement trié du parcours (mis en cache jusqu'au prochain changement de temps). */
    public Leaderboard getLeaderboard(String parkourName) {
        String parkour = parkourName.toLowerCase(Locale.ROOT);
        return leaderboards.computeIfAbsent(parkour, this::buildLeaderboard);
    }

    private Leaderboard buildLeaderboard(String parkour) {
        List<Entry> entries = new ArrayList<>();
        bestTimes.forEach((uuid, times) -> {
            Long time = times.get(parkour);
            if (time != null) {
                entries.add(new Entry(uuid, time, getRecordDate(uuid, parkour)));
            }
        });
        return rank(entries);
    }

    /** Trie les entrées (temps, puis date du record, puis UUID) et calcule la position de chaque joueur. */
    private static Leaderboard rank(List<Entry> entries) {
        if (entries.isEmpty()) {
            return Leaderboard.EMPTY;
        }
        entries.sort(RANKING);
        Map<UUID, Integer> ranks = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            ranks.put(entries.get(i).uuid(), i + 1);
        }
        return new Leaderboard(List.copyOf(entries), Map.copyOf(ranks));
    }

    /**
     * Retire le meilleur temps d'un joueur sur un parcours (classements compris).
     * Le parcours reste marqué comme terminé et les récompenses déjà données restent acquises :
     * un tricheur remis à zéro ne retouche pas la récompense de première fois en refaisant le parcours.
     */
    public boolean resetPlayerTime(UUID uuid, String parkourName) {
        String parkour = parkourName.toLowerCase(Locale.ROOT);
        Map<String, Long> playerTimes = bestTimes.get(uuid);
        if (playerTimes == null || playerTimes.remove(parkour) == null) {
            return false;
        }
        if (playerTimes.isEmpty()) {
            bestTimes.remove(uuid);
        }
        Map<String, Long> dates = recordDates.get(uuid);
        if (dates != null) {
            dates.remove(parkour);
            if (dates.isEmpty()) {
                recordDates.remove(uuid);
            }
        }
        Map<String, List<Long>> own = passages.get(uuid);
        if (own != null) {
            own.remove(parkour);
        }
        leaderboards.remove(parkour);
        dirty = true;
        return true;
    }

    // --- Mode infini -----------------------------------------------------------------------------

    /** Meilleur score du joueur dans une zone ({@code null} : toutes zones confondues), 0 sans score. */
    public int getInfiniBest(UUID uuid, @Nullable String zone) {
        Map<String, ScoreInfini> zones = scoresInfini.get(uuid);
        if (zones == null) {
            return 0;
        }
        if (zone != null) {
            ScoreInfini score = zones.get(zone.toLowerCase(Locale.ROOT));
            return score == null ? 0 : score.score();
        }
        int best = 0;
        for (ScoreInfini score : zones.values()) {
            best = Math.max(best, score.score());
        }
        return best;
    }

    /** Une partie du mode infini commence. */
    public void addInfiniGame(UUID uuid) {
        partiesInfini.merge(uuid, 1, Integer::sum);
        dirty = true;
    }

    public int getInfiniGames(UUID uuid) {
        return partiesInfini.getOrDefault(uuid, 0);
    }

    /**
     * Fin d'une partie : le score est gardé s'il bat le meilleur du joueur dans cette zone. {@code secondes} est la durée de la
     * partie.
     */
    public ResultatInfini recordInfini(UUID uuid, String name, String zone, int score, int secondes) {
        String key = zone.toLowerCase(Locale.ROOT);
        rememberName(uuid, name);
        int ancien = getInfiniBest(uuid, key);
        if (score <= ancien) {
            return new ResultatInfini(ancien, false);
        }
        scoresInfini.computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>())
            .put(key, new ScoreInfini(score, secondes, System.currentTimeMillis()));
        classementsInfini.clear();
        dirty = true;
        return new ResultatInfini(ancien, true);
    }

    /** Retire le score d'un joueur dans une zone ({@code null} : dans toutes). Vrai s'il y en avait un. */
    public boolean resetInfini(UUID uuid, @Nullable String zone) {
        Map<String, ScoreInfini> zones = scoresInfini.get(uuid);
        if (zones == null) {
            return false;
        }
        boolean removed;
        if (zone == null) {
            removed = !zones.isEmpty();
            zones.clear();
        } else {
            removed = zones.remove(zone.toLowerCase(Locale.ROOT)) != null;
        }
        if (zones.isEmpty()) {
            scoresInfini.remove(uuid);
        }
        if (removed) {
            classementsInfini.clear();
            dirty = true;
        }
        return removed;
    }

    /** Classement du mode infini dans une zone ({@code null} : meilleur score de chaque joueur, toutes zones confondues). */
    public ClassementInfini getClassementInfini(@Nullable String zone) {
        String key = zone == null ? "" : zone.toLowerCase(Locale.ROOT);
        return classementsInfini.computeIfAbsent(key, this::construireClassementInfini);
    }

    private ClassementInfini construireClassementInfini(String key) {
        List<EntreeInfinie> entries = new ArrayList<>();
        scoresInfini.forEach((uuid, zones) -> {
            ScoreInfini best = null;
            if (key.isEmpty()) {
                for (ScoreInfini score : zones.values()) {
                    if (best == null || score.score() > best.score()
                        || (score.score() == best.score() && score.date() < best.date())) {
                        best = score;
                    }
                }
            } else {
                best = zones.get(key);
            }
            if (best != null) {
                entries.add(new EntreeInfinie(uuid, best.score(), best.secondes(), best.date()));
            }
        });
        if (entries.isEmpty()) {
            return ClassementInfini.VIDE;
        }
        entries.sort(RANG_INFINI);
        Map<UUID, Integer> ranks = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            ranks.put(entries.get(i).uuid(), i + 1);
        }
        return new ClassementInfini(List.copyOf(entries), Map.copyOf(ranks));
    }

    /** Retrouve un joueur du mode infini par son pseudo (même méthode que {@link #findPlayer}), sans requête Mojang. */
    @Nullable
    public UUID findPlayerInfini(String name) {
        UUID match = null;
        for (Map.Entry<UUID, String> entry : names.entrySet()) {
            if (!entry.getValue().equalsIgnoreCase(name)) {
                continue;
            }
            if (scoresInfini.containsKey(entry.getKey())) {
                return entry.getKey();
            }
            if (match == null) {
                match = entry.getKey();
            }
        }
        return match;
    }

    // --- Récompenses de checkpoint ---------------------------------------------------------------

    public boolean hasClaimedCheckpointReward(UUID uuid, String parkourName, int checkpointIndex) {
        Map<String, Set<Integer>> playerClaims = claimedCheckpointRewards.get(uuid);
        if (playerClaims == null) {
            return false;
        }
        Set<Integer> claimedIndexes = playerClaims.get(parkourName.toLowerCase(Locale.ROOT));
        return claimedIndexes != null && claimedIndexes.contains(checkpointIndex);
    }

    public void setCheckpointRewardClaimed(UUID uuid, String parkourName, int checkpointIndex) {
        claimedCheckpointRewards
            .computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>())
            .computeIfAbsent(parkourName.toLowerCase(Locale.ROOT), ignored -> ConcurrentHashMap.newKeySet())
            .add(checkpointIndex);
        dirty = true;
    }

    // --- Médailles de temps ----------------------------------------------------------------------

    /**
     * Les médailles sont mémorisées avec les récompenses de checkpoint, sous l'index {@link MedalEvaluator#CLAIM_BASE} +
     * position de la médaille dans la liste du parcours : même stockage local et même table en mode réseau.
     */
    public boolean hasClaimedMedal(UUID uuid, String parkourName, int position) {
        return hasClaimedCheckpointReward(uuid, parkourName, MedalEvaluator.claimIndex(position));
    }

    public void setMedalClaimed(UUID uuid, String parkourName, int position) {
        setCheckpointRewardClaimed(uuid, parkourName, MedalEvaluator.claimIndex(position));
    }
}
