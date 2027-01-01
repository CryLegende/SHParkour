package org.Cry_Legende.sHParkour.managers;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.Cry_Legende.sHInventoryPages.api.ISHInventoryPagesAPI;
import org.Cry_Legende.socle.Couleurs;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.objects.ArriveeRecord;
import org.Cry_Legende.sHParkour.objects.Medal;
import org.Cry_Legende.sHParkour.objects.MedalEvaluator;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.objects.ParkourIndex;
import org.Cry_Legende.sHParkour.objects.ParkourSession;
import org.Cry_Legende.sHParkour.objects.PassageCheckpoint;
import org.Cry_Legende.sHParkour.objects.PlayerState;
import org.Cry_Legende.sHParkour.utils.ParkourItems;
import org.Cry_Legende.sHParkour.utils.LocationUtil;
import org.Cry_Legende.sHParkour.utils.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Level;

public class ParkourManager {

    private final SHParkour plugin;
    // Lues par les écouteurs de mouvement de tous les fils (régions comprises) : tables concurrentes
    private final Map<String, Parkour> parkours = new ConcurrentHashMap<>();
    /**
     * Parcours dont un monde n'est pas encore chargé (des mondes se chargent après onEnable) :
     * nom de fichier -> mondes attendus. Le fichier n'est pas touché, le parcours est créé au chargement du monde.
     */
    private final Map<String, Set<String>> pendingParkours = new TreeMap<>();
    private final Map<UUID, ParkourSession> playerSessions = new ConcurrentHashMap<>();
    /** Joueurs en cours de téléportation par le plugin (ProtectionListener ne doit pas les sortir du parcours). */
    private final Set<UUID> pluginTeleports = ConcurrentHashMap.newKeySet();
    /** Plaques et hologrammes de tous les parcours chargés, par monde (voir {@link ParkourIndex}). */
    private volatile ParkourIndex<Parkour> index = ParkourIndex.empty();
    private BukkitTask actionbarTask;
    private BukkitTask heldTask;
    /**
     * Métadonnée posée sur le joueur pendant toute la durée d'un parcours. Les autres plugins (vol temporaire, double saut, duels,
     * téléportations entre joueurs) la lisent pour se mettre en retrait, sans dépendre de celui-ci.
     */
    public static final String ACTIVE_METADATA_TAG = "shparkour.active";

    private final ISHInventoryPagesAPI shInventoryPagesAPI;
    private final String INVENTORY_BLOCK_ID = "shparkour_in_parkour";
    /** Joueurs vus en transparence par ceux qui l'ont choisi pendant leur parcours (objet toggle-players). */
    private final GhostView ghosts;

    public ParkourManager(SHParkour plugin, @Nullable ISHInventoryPagesAPI shInventoryPagesAPI) {
        this.plugin = plugin;
        this.shInventoryPagesAPI = shInventoryPagesAPI;
        this.ghosts = new GhostView("shpk_fantomes", plugin.getLogger());
        startActionbarTask();
        startHeldTask();
        ghosts.start();
    }

    public void loadParkours() {
        parkours.clear();
        pendingParkours.clear();
        for (String name : plugin.getConfigManager().parkourNames()) {
            if (name.indexOf('.') < 0 && name.equals(name.toLowerCase(Locale.ROOT))) {
                loadParkour(name);
            } else {
                plugin.getLogger().warning("parkours/" + name + ".yml n'est pas chargé : pas de majuscule ni de point dans son nom.");
            }
        }
        rebuildIndex();
        plugin.getLogger().info(parkours.size() + " parcours ont été chargés.");
        pendingParkours.forEach((name, worlds) -> plugin.getLogger().info(
            "Parcours '" + name + "' en attente du chargement du monde " + String.join(", ", worlds) + "."));
    }

    /**
     * Crée le parcours si tous ses mondes sont chargés, sinon le met en attente sans toucher à son fichier. Un fichier illisible est nommé en
     * console, son parcours n'existe pas tant qu'il n'est pas corrigé.
     */
    private void loadParkour(String parkourName) {
        Set<String> missingWorlds;
        try {
            missingWorlds = getMissingWorlds(plugin.getConfigManager().getParkourConfig(parkourName));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(e.getMessage() + ". Ce parcours n'est pas chargé.");
            return;
        }
        if (!missingWorlds.isEmpty()) {
            pendingParkours.put(parkourName.toLowerCase(), missingWorlds);
            return;
        }
        Parkour parkour = new Parkour(plugin, parkourName);
        parkours.put(parkourName.toLowerCase(), parkour);
        plugin.getBlockManager().placeParkourBlocks(parkour);
    }

    /** Mondes cités par le fichier d'un parcours et pas encore chargés. */
    private static Set<String> getMissingWorlds(@Nullable FileConfiguration config) {
        Set<String> missing = new LinkedHashSet<>();
        if (config == null) return missing;
        List<String> serialized = new ArrayList<>(config.getStringList("checkpoints"));
        for (String key : List.of("start", "end", "respawn", "end-spawn")) {
            serialized.add(config.getString(key));
        }
        for (String s : serialized) {
            String worldName = LocationUtil.worldName(s);
            if (worldName != null && Bukkit.getWorld(worldName) == null) {
                missing.add(worldName);
            }
        }
        return missing;
    }

    /** Met en place les parcours qui n'attendaient plus que ce monde. */
    public void handleWorldLoad(String worldName) {
        List<String> ready = new ArrayList<>();
        pendingParkours.forEach((name, worlds) -> {
            worlds.removeIf(w -> w.equalsIgnoreCase(worldName));
            if (worlds.isEmpty()) ready.add(name);
        });
        for (String name : ready) {
            pendingParkours.remove(name);
            loadParkour(name);
            if (parkours.containsKey(name)) {
                plugin.getLogger().info("Parcours '" + name + "' mis en place (monde " + worldName + " chargé).");
            }
        }
        rebuildIndex();
    }

    /** Remet en attente les parcours d'un monde déchargé : leurs positions ne seraient plus valides. */
    public void handleWorldUnload(World world) {
        for (Parkour parkour : new ArrayList<>(parkours.values())) {
            if (!parkour.usesWorld(world)) continue;
            new ArrayList<>(playerSessions.values()).forEach(session -> {
                Player p = Bukkit.getPlayer(session.getPlayerUUID());
                if (p != null && session.getParkour().equals(parkour)) endParkour(p, false, false);
            });
            plugin.getHologramManager().deleteHolograms(parkour);
            String name = parkour.getInternalName().toLowerCase();
            parkours.remove(name);
            // Le monde est encore chargé pendant l'événement : on l'ajoute à la main.
            Set<String> missing = getMissingWorlds(parkour.getConfig());
            missing.add(world.getName());
            pendingParkours.put(name, missing);
        }
        rebuildIndex();
    }

    /**
     * Reconstruit l'index des plaques et pose les hologrammes qui manquent : à appeler quand un parcours est chargé, retiré ou qu'un de ses points
     * change. Les écouteurs lisent l'instantané précédent jusqu'à ce que le nouveau soit en place.
     */
    public void rebuildIndex() {
        ParkourIndex.Builder<Parkour> builder = ParkourIndex.builder();
        for (Parkour parkour : parkours.values()) {
            List<ParkourIndex.Point> checkpoints = new ArrayList<>();
            for (Location checkpoint : parkour.getCheckpoints()) {
                checkpoints.add(point(checkpoint));
            }
            builder.add(parkour, point(parkour.getStart()), point(parkour.getEnd()), checkpoints);
        }
        index = builder.build();
        parkours.values().forEach(plugin.getHologramManager()::createMissing);
    }

    private static ParkourIndex.Point point(Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        return new ParkourIndex.Point(location.getWorld().getUID(), location.getX(), location.getY(), location.getZ());
    }

    public ParkourIndex<Parkour> getIndex() {
        return index;
    }

    /** Vrai si un fichier de parcours porte ce nom mais attend encore le chargement d'un monde. */
    public boolean isPending(String name) {
        return pendingParkours.containsKey(name.toLowerCase());
    }

    public Set<String> getPendingWorlds(String name) {
        return pendingParkours.getOrDefault(name.toLowerCase(), Set.of());
    }

    public void reloadParkours() {
        new ArrayList<>(playerSessions.values()).forEach(session -> {
            Player p = Bukkit.getPlayer(session.getPlayerUUID());
            if (p != null) endParkour(p, false);
        });
        playerSessions.clear();
        for (Parkour parkour : parkours.values()) {
            plugin.getHologramManager().deleteHolograms(parkour);
            plugin.getBlockManager().removeParkourBlocks(parkour);
        }
        loadParkours();
        plugin.getLogger().info("Tous les parcours ont été rechargés.");
    }

    public void startParkour(Player player, Parkour parkour) {
        // Une partie du mode infini en cours : un seul mode à la fois. Un spectateur traverse la plaque sans la toucher.
        if (plugin.getInfini().joue(player) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        // Un passager (monture, véhicule, tête d'un autre joueur) se déplace sans effort : pas de parcours.
        if (player.isInsideVehicle()) {
            if (isInParkour(player)) {
                ejectFromParkour(player, "protection.vehicle-denied");
            }
            return;
        }
        ParkourSession existingSession = getSession(player);
        if (existingSession != null && existingSession.getParkour().equals(parkour)) {
            existingSession.resetTime();
            existingSession.setLastSafeLocation(player.getLocation());
            player.sendMessage(plugin.getConfigManager().getMessage("parkour-join").replace("{parkour}", parkour.getDisplayName()));
            return;
        }
        if (isInParkour(player)) {
            // Pas de téléportation vers la fin de l'ancien parcours : le joueur est sur la plaque du nouveau.
            endParkour(player, false, false);
        }
        if (parkour.getStart() == null) {
            player.sendMessage(plugin.getConfigManager().getMessage("parkour-not-configured").replace("{parkour}", parkour.getDisplayName()));
            return;
        }
        // Un autre plugin a déjà mis l'inventaire du joueur de côté (duel à équipement prêté, mini-jeu) : le parcours attend.
        if (shInventoryPagesAPI != null && shInventoryPagesAPI.isPageSwitchingApiBlocked(player)) {
            return;
        }
        if (enter(player, () -> new ParkourSession(player.getUniqueId(), parkour, player.getLocation()))) {
            player.sendMessage(plugin.getConfigManager().getMessage("parkour-join").replace("{parkour}", parkour.getDisplayName()));
        }
    }

    /**
     * Met l'inventaire du joueur de côté et le met en course, là où il est. Une course coupée qu'il pouvait encore reprendre est oubliée.
     *
     * @param newSession la course, créée une fois le joueur prêt : la préparation ne compte pas dans son temps
     * @return faux, sans que rien n'ait changé, si son état n'a pas pu être sauvegardé : vider l'inventaire ferait perdre ses objets
     */
    boolean enter(Player player, Supplier<ParkourSession> newSession) {
        PlayerState state = plugin.getPlayerStateManager().saveState(player);
        if (state == null) {
            return false;
        }
        try {
            prepare(player, state);
        } catch (RuntimeException e) {
            // Son inventaire est déjà vidé et il n'est pas en course : rendu tout de suite, pas à sa prochaine connexion
            plugin.getLogger().log(Level.SEVERE, "Départ de " + player.getName() + " impossible, son inventaire lui est rendu", e);
            afterRestore(player, plugin.getPlayerStateManager().restoreState(player));
            return false;
        }
        playerSessions.put(player.getUniqueId(), newSession.get());
        // FixedMetadataValue est déprécié, mais cette métadonnée est lue par d'autres plugins (voir ACTIVE_METADATA_TAG)
        player.setMetadata(ACTIVE_METADATA_TAG, new FixedMetadataValue(plugin, true));
        if (shInventoryPagesAPI != null) {
            shInventoryPagesAPI.blockPageSwitching(player, INVENTORY_BLOCK_ID);
        }
        PlayerDataManager data = plugin.getPlayerDataManager();
        data.removeInterruptedRun(player.getUniqueId(), data.getInterruptedRun(player.getUniqueId()));
        return true;
    }

    /** Remplace l'inventaire et l'état du joueur, déjà sauvegardés, par ceux d'une course. */
    private void prepare(Player player, PlayerState state) {
        player.setGameMode(GameMode.ADVENTURE);
        player.getInventory().clear();
        ParkourItems.setSession(player, state.getToken());
        player.setHealth(Math.min(20.0, player.getAttribute(Attribute.MAX_HEALTH).getValue()));
        player.setFoodLevel(20);
        player.setSaturation(20f);
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        player.setAllowFlight(false);
        player.setFlying(false);
        giveParkourItems(player);
    }

    /**
     * Méthode principale pour terminer un parcours.
     *
     * @param player             Le joueur qui termine.
     * @param finished           Si le parcours a été terminé avec succès.
     * @param teleportToEndSpawn Si le joueur doit être téléporté au point de spawn de fin.
     * @return vrai si c'est cet appel qui a terminé la course
     */
    public boolean endParkour(Player player, boolean finished, boolean teleportToEndSpawn) {
        // La session retirée est le ticket d'entrée : si deux fins arrivent en même temps (plaque d'arrivée, temps écoulé,
        // déconnexion), une seule passe, l'arrivée n'est enregistrée et récompensée qu'une fois.
        ParkourSession session = playerSessions.remove(player.getUniqueId());
        if (session == null) return false;
        Parkour parkour = session.getParkour();

        if (shInventoryPagesAPI != null) {
            shInventoryPagesAPI.unblockPageSwitching(player, INVENTORY_BLOCK_ID);
        }
        if (!session.arePlayersVisible()) {
            restorePlayerVisibility(player);
        }

        player.removeMetadata(ACTIVE_METADATA_TAG, plugin);
        PlayerStateManager.Restored restored = plugin.getPlayerStateManager().restoreState(player);

        if (finished) {
            long time = session.getElapsedTime();
            String formattedTime = TimeUtil.formatTime(time);
            player.sendMessage(plugin.getConfigManager().getMessage("parkour-finish").replace("{parkour}", parkour.getDisplayName()).replace("{time}", formattedTime));
            PlayerDataManager.FinishResult result = plugin.getPlayerDataManager()
                .recordFinish(player.getUniqueId(), player.getName(), parkour.getInternalName(), time, session.getPassages());
            if (result.dethroned() != null) {
                announceDethroning(result.dethroned(), parkour);
            }
            // Écrit tout de suite (hors fil principal) : un arrêt brutal ne doit pas faire redonner la récompense de première arrivée
            plugin.getPlayerDataManager().savePlayerDataAsync();
            sendRecordLine(player, parkour, time, result.previousBest());
            // Trace console de chaque arrivée : sert à vérifier après coup un temps suspect.
            plugin.getLogger().info(player.getName() + " a terminé '" + parkour.getInternalName() + "' en " + formattedTime + "s"
                + (result.newBest() ? " (record, ancien : " + TimeUtil.formatTime(result.previousBest()) + ")" : ""));
            handleRewards(player, parkour, result.firstCompletion());
            handleMedals(player, parkour, time, formattedTime);
            plugin.getPlayerDataManager().savePlayerDataAsync();
        } else {
            player.sendMessage(plugin.getConfigManager().getMessage("parkour-leave").replace("{parkour}", parkour.getDisplayName()));
        }

        if (teleportToEndSpawn && parkour.getEndSpawn() != null) {
            safeTeleport(player, parkour.getEndSpawn());
        }
        afterRestore(player, restored);
        return true;
    }

    /**
     * Déconnexion ou arrêt du serveur en pleine course : elle se termine comme un abandon, mais le joueur pourra la reprendre à son
     * dernier checkpoint ({@link ResumeManager}).
     */
    public void interruptParkour(Player player) {
        ParkourSession session = getSession(player);
        if (session != null && endParkour(player, false, true)) {
            plugin.getResumeManager().remember(session);
        }
    }

    /**
     * Surcharge de endParkour pour les cas normaux où la téléportation est souhaitée.
     */
    public void endParkour(Player player, boolean finished) {
        endParkour(player, finished, true);
    }

    /** Objets reçus pendant le parcours : ce qui ne rentrait plus est posé sur le joueur là où il arrive, puis il est prévenu. */
    private void afterRestore(Player player, PlayerStateManager.Restored restored) {
        ParkourItems.drop(player, restored.leftovers());
        if (restored.received() > 0) {
            player.sendMessage(plugin.getConfigManager().getMessage("objets-recus.rendus"));
        }
    }

    public void restartFromItem(Player player) {
        ParkourSession session = getSession(player);
        if (session == null) return;
        Parkour parkour = session.getParkour();
        Location respawnPoint = parkour.getRespawn();
        if (respawnPoint != null) {
            safeTeleport(player, respawnPoint);
            session.resetTime();
            session.setLastSafeLocation(respawnPoint);
        } else {
            Location startLoc = parkour.getStart().clone().add(0.5, 1.0, 0.5);
            safeTeleport(player, startLoc);
            session.resetTime();
            session.setLastSafeLocation(startLoc);
        }
    }

    private void safeTeleport(Player player, Location location) {
        // PlayerTeleportEvent est appelé pendant teleport() : le marqueur ne survit pas à l'appel
        pluginTeleports.add(player.getUniqueId());
        try {
            player.teleport(location);
        } finally {
            pluginTeleports.remove(player.getUniqueId());
        }
    }

    public boolean isPluginTeleport(Player player) {
        return pluginTeleports.contains(player.getUniqueId());
    }

    /** Sort le joueur de son parcours sur place (sans téléportation), avec le message de protection donné. */
    public void ejectFromParkour(Player player, String messageKey) {
        if (!isInParkour(player)) return;
        player.sendMessage(plugin.getConfigManager().getMessage(messageKey));
        endParkour(player, false, false);
    }

    /** Un joueur qui se connecte est vu en transparence par les joueurs en parcours qui l'ont choisi. */
    public void hideFromParkourViewers(Player joined) {
        for (ParkourSession session : playerSessions.values()) {
            if (session.arePlayersVisible() || session.getPlayerUUID().equals(joined.getUniqueId())) continue;
            Player viewer = Bukkit.getPlayer(session.getPlayerUUID());
            if (viewer != null) ghosts.add(viewer, joined);
        }
    }

    /** Le joueur voit tous les autres en transparence (ils restent normaux pour les autres joueurs). */
    public void showPlayersAsGhosts(Player player) {
        ghosts.addAll(player, Bukkit.getOnlinePlayers());
    }

    /** Départ d'un joueur : il n'est plus vu en transparence par personne. */
    public void forgetGhost(Player player) {
        ghosts.quit(player);
    }

    /**
     * Une ligne sous l'arrivée : le record battu ou ce qu'il reste pour le battre, puis la médaille la plus facile encore à
     * prendre. Rien à dire à la première arrivée d'un parcours sans médaille.
     */
    private void sendRecordLine(Player player, Parkour parkour, long time, long previousBest) {
        ConfigManager config = plugin.getConfigManager();
        PlayerDataManager data = plugin.getPlayerDataManager();
        UUID uuid = player.getUniqueId();
        String parkourName = parkour.getInternalName();
        String line = ArriveeRecord.ligne(time, previousBest, parkour.getMedals(), p -> data.hasClaimedMedal(uuid, parkourName, p),
            new ArriveeRecord.Textes(config.getMessage("arrivee.record-battu"), config.getMessage("arrivee.record-non-battu"),
                config.getMessage("arrivee.prochaine-medaille")));
        if (!line.isEmpty()) {
            player.sendMessage(line);
        }
    }

    /**
     * Commande console d'une récompense. Une exception d'un plugin de commande ne doit pas interrompre la fin du parcours (les
     * autres commandes, les médailles, le retour au point de fin et les objets reçus pendant la course suivent) : elle est
     * écrite en console avec la commande qui l'a causée.
     */
    private void runConsoleCommand(String command, String what, String playerName) {
        try {
            plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), command);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, what + " de " + playerName + " : la commande '" + command + "' a échoué, la suite continue", e);
        }
    }

    private void handleRewards(Player player, Parkour parkour, boolean isFirstCompletion) {
        FileConfiguration parkourConfig = parkour.getConfig();
        ConfigurationSection rewardsConfig = parkourConfig == null ? null : parkourConfig.getConfigurationSection("rewards");
        if (rewardsConfig == null || !rewardsConfig.getBoolean("enabled", false)) return;
        boolean firstTimeOnly = rewardsConfig.getBoolean("first-time-only", true);
        if (firstTimeOnly && !isFirstCompletion) return;
        List<String> commands = rewardsConfig.getStringList("commands");
        for (String cmd : commands) {
            String processedCmd = cmd.replace("{player}", player.getName()).replace("{parkour_display_name}", parkour.getDisplayName());
            runConsoleCommand(processedCmd, "Récompense d'arrivée '" + parkour.getInternalName() + "'", player.getName());
        }
    }

    /**
     * Médailles de temps : toutes celles que ce temps atteint et que le joueur n'a pas encore, une fois chacune.
     * La médaille est notée comme donnée avant l'exécution de ses commandes : une commande qui échoue ne la redonne pas.
     */
    private void handleMedals(Player player, Parkour parkour, long time, String formattedTime) {
        List<Medal> medals = parkour.getMedals();
        if (medals.isEmpty()) return;
        PlayerDataManager data = plugin.getPlayerDataManager();
        UUID uuid = player.getUniqueId();
        String parkourName = parkour.getInternalName();
        for (int position : MedalEvaluator.reached(medals, time, p -> data.hasClaimedMedal(uuid, parkourName, p))) {
            Medal medal = medals.get(position);
            data.setMedalClaimed(uuid, parkourName, position);
            String plainName = medal.plainName();
            player.sendMessage(plugin.getConfigManager().getMessage("medal-earned")
                .replace("{medal}", Couleurs.codes(medal.name())).replace("{parkour}", parkour.getDisplayName()));
            plugin.getLogger().info(player.getName() + " a obtenu la médaille '" + plainName + "' sur '" + parkourName + "' en " + formattedTime + "s");
            for (String cmd : medal.commands()) {
                String processedCmd = cmd
                    .replace("{player}", player.getName())
                    .replace("{parkour_display_name}", parkour.getDisplayName())
                    .replace("{medal}", plainName)
                    .replace("{time}", formattedTime)
                    .replace("{time_ms}", String.valueOf(time));
                runConsoleCommand(processedCmd, "Médaille '" + plainName + "' sur '" + parkourName + "'", player.getName());
            }
        }
    }

    private void handleCheckpointRewards(Player player, Parkour parkour, int checkpointIndex) {
        FileConfiguration parkourConfig = parkour.getConfig();
        ConfigurationSection rewardsConfig = parkourConfig == null ? null : parkourConfig.getConfigurationSection("checkpoint-rewards");
        if (rewardsConfig == null || !rewardsConfig.getBoolean("enabled", false)) return;
        boolean firstTimeOnly = rewardsConfig.getBoolean("first-time-only", true);
        PlayerDataManager data = plugin.getPlayerDataManager();
        if (firstTimeOnly && data.hasClaimedCheckpointReward(player.getUniqueId(), parkour.getInternalName(), checkpointIndex)) {
            return;
        }
        // Notée comme donnée avant ses commandes (comme les médailles) : une commande qui échoue ne la fait pas redonner
        if (firstTimeOnly) {
            data.setCheckpointRewardClaimed(player.getUniqueId(), parkour.getInternalName(), checkpointIndex);
            data.savePlayerDataAsync();
        }

        List<String> commands = rewardsConfig.getStringList("commands");
        for (String cmd : commands) {
            String processedCmd = cmd
                .replace("{player}", player.getName())
                .replace("{parkour_display_name}", parkour.getDisplayName())
                .replace("{checkpoint_index}", String.valueOf(checkpointIndex + 1));
            runConsoleCommand(processedCmd, "Récompense du checkpoint " + (checkpointIndex + 1) + " de '" + parkour.getInternalName() + "'", player.getName());
        }
    }

    public void fall(Player player) {
        ParkourSession session = getSession(player);
        if (session == null) return;
        Location teleportLocation;
        int lastCheckpointIndex = session.getLastCheckpoint();
        if (lastCheckpointIndex != -1) {
            teleportLocation = session.getParkour().getCheckpoint(lastCheckpointIndex);
        } else {
            teleportLocation = session.getParkour().getRespawn();
        }
        if (teleportLocation == null && session.getParkour().getStart() != null) {
            teleportLocation = session.getParkour().getStart().clone().add(0.5, 1.0, 0.5);
        }
        if (teleportLocation != null) {
            safeTeleport(player, teleportLocation);
        }
    }

    public void reachCheckpoint(Player player, int checkpointIndex) {
        ParkourSession session = getSession(player);
        if (session == null) return;
        if (checkpointIndex == session.getLastCheckpoint() + 1) {
            long time = session.passCheckpoint(checkpointIndex);
            Parkour parkour = session.getParkour();
            ConfigManager config = plugin.getConfigManager();
            player.sendMessage(config.getMessage("checkpoint-reached").replace("{index}", String.valueOf(checkpointIndex + 1))
                + PassageCheckpoint.suite(time, plugin.getPlayerDataManager().getPassages(player.getUniqueId(), parkour.getInternalName()),
                    checkpointIndex, parkour.getCheckpointCount(), this::duration,
                    new PassageCheckpoint.Textes(config.getText("checkpoint-temps.seul"), config.getText("checkpoint-temps.avance"),
                        config.getText("checkpoint-temps.retard"))));
            handleCheckpointRewards(player, session.getParkour(), checkpointIndex);
        }
    }

    /** Un temps avec son unité, selon les formats de messages.yml (« 12,45 s »). */
    private String duration(long millis) {
        ConfigManager config = plugin.getConfigManager();
        return TimeUtil.duree(millis, config.getText("placeholders.duree-aucune"), config.getText("placeholders.duree-courte"),
            config.getText("placeholders.duree-longue"));
    }

    /** Une arrivée vient de prendre la première place : celui qui la perd le lit tout de suite, ou à sa prochaine connexion. */
    private void announceDethroning(UUID former, Parkour parkour) {
        if (!plugin.getConfigManager().getMainConfig().getBoolean("detrone.actif", true)) return;
        PlayerDataManager.Dethroning lost = new PlayerDataManager.Dethroning(parkour.getInternalName(), parkour.getDisplayName());
        Player online = Bukkit.getPlayer(former);
        if (online != null) {
            tellDethroning(online, lost);
        } else {
            plugin.getPlayerDataManager().setDethroning(former, lost);
        }
    }

    /** Connexion : la dernière première place perdue pendant l'absence du joueur. */
    public void tellDethroningLater(Player player) {
        if (!plugin.getPlayerDataManager().hasDethroning(player.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isConnected()) return; // reparti : dit à sa prochaine connexion
            PlayerDataManager.Dethroning lost = plugin.getPlayerDataManager().takeDethroning(player.getUniqueId());
            if (lost != null) tellDethroning(player, lost);
        }, Math.max(1L, plugin.getConfigManager().getMainConfig().getLong("detrone.delai-connexion-ticks", 100L)));
    }

    /**
     * Dit au joueur qui est premier maintenant et de combien. Rien s'il l'est redevenu, ou si un temps a été retiré par le staff depuis.
     * Le bouton n'apparaît que si le parcours a une commande de retour (« retour » de son fichier) que ce joueur a le droit d'utiliser.
     */
    private void tellDethroning(Player player, PlayerDataManager.Dethroning lost) {
        PlayerDataManager data = plugin.getPlayerDataManager();
        long own = data.getBestTime(player.getUniqueId(), lost.parkour());
        List<PlayerDataManager.Entry> ranking = data.getLeaderboard(lost.parkour()).entries();
        if (own < 0 || ranking.isEmpty() || ranking.getFirst().time() >= own) return;
        PlayerDataManager.Entry first = ranking.getFirst();
        ConfigManager config = plugin.getConfigManager();
        String name = data.getName(first.uuid());
        LegacyComponentSerializer legacy = LegacyComponentSerializer.legacySection();
        Component message = legacy.deserialize(config.getMessage("detrone.message")
            .replace("{player}", name != null ? name : config.getText("placeholders.inconnu"))
            .replace("{parkour}", lost.displayName()).replace("{ecart}", duration(own - first.time())));
        Parkour parkour = getParkour(lost.parkour());
        FileConfiguration file = parkour == null ? null : parkour.getConfig();
        String command = file == null ? "" : file.getString("retour.commande", "");
        String permission = file == null ? "" : file.getString("retour.permission", "");
        if (!command.isBlank() && (permission.isBlank() || player.hasPermission(permission))) {
            message = message.appendNewline().append(legacy.deserialize(config.getText("detrone.bouton"))
                .hoverEvent(legacy.deserialize(config.getText("detrone.bouton-aide").replace("{parkour}", lost.displayName())))
                .clickEvent(ClickEvent.runCommand(command.startsWith("/") ? command : "/" + command)));
        }
        player.sendMessage(message);
    }

    public Parkour getParkour(String name) {
        return parkours.get(name.toLowerCase());
    }

    public Collection<Parkour> getAllParkours() {
        return parkours.values();
    }

    public ParkourSession getSession(Player player) {
        return playerSessions.get(player.getUniqueId());
    }

    public boolean isInParkour(Player player) {
        return playerSessions.containsKey(player.getUniqueId());
    }

    /** Crée le fichier du parcours à partir du modèle, puis le parcours. Faux si le fichier n'a pas pu être écrit (dit en console). */
    public boolean createParkour(String name) {
        if (!plugin.getConfigManager().createParkourFile(name)) {
            return false;
        }
        Parkour parkour = new Parkour(plugin, name);
        parkours.put(name.toLowerCase(), parkour);
        plugin.getBlockManager().placeParkourBlocks(parkour);
        rebuildIndex();
        return true;
    }

    public void deleteParkour(String name) {
        if (pendingParkours.remove(name.toLowerCase()) != null) {
            plugin.getConfigManager().deleteParkourFile(name);
            return;
        }
        Parkour parkour = getParkour(name);
        if (parkour != null) {
            new ArrayList<>(playerSessions.values()).forEach(session -> {
                Player p = Bukkit.getPlayer(session.getPlayerUUID());
                if (p != null && session.getParkour().equals(parkour)) {
                    endParkour(p, false);
                }
            });
            plugin.getHologramManager().deleteHolograms(parkour);
            plugin.getBlockManager().removeParkourBlocks(parkour);
            parkours.remove(name.toLowerCase());
            rebuildIndex();
            plugin.getConfigManager().deleteParkourFile(name);
        }
    }

    public void shutdown() {
        new ArrayList<>(playerSessions.keySet()).forEach(uuid -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) interruptParkour(player);
        });
        if (actionbarTask != null) actionbarTask.cancel();
        if (heldTask != null) heldTask.cancel();
        ghosts.stop();
    }

    /**
     * Objet reçu pendant un parcours (clé de vote, lot d'un autre plugin, objet ramassé) : retiré de l'inventaire de
     * parcours dès qu'il est vu (toutes les 10 ticks), écrit dans le fichier d'état du joueur, rendu à la fin du
     * parcours après son inventaire. Le joueur est prévenu à chaque arrivée.
     */
    private void startHeldTask() {
        heldTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (playerSessions.isEmpty()) return;
            for (UUID uuid : new ArrayList<>(playerSessions.keySet())) {
                Player player = Bukkit.getPlayer(uuid);
                if (player == null || player.isDead()) continue;
                List<ItemStack> taken = ParkourItems.takeForeign(player);
                if (taken.isEmpty()) continue;
                if (!plugin.getPlayerStateManager().hold(player, taken)) {
                    // Pas d'écriture possible : l'objet reste dans l'inventaire de parcours, rendu à la fin quand même.
                    ParkourItems.drop(player, ParkourItems.give(player, taken));
                    continue;
                }
                try {
                    player.saveData();
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Sauvegarde du fichier de " + player.getName() + " impossible : " + e);
                }
                player.sendMessage(plugin.getConfigManager().getMessage("objets-recus.mis-de-cote"));
            }
        }, 10L, 10L);
    }

    private void startActionbarTask() {
        // Tâche synchrone : elle lit le monde du joueur et peut retirer une session (table concurrente).
        actionbarTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (playerSessions.isEmpty()) return;
                new ArrayList<>(playerSessions.values()).forEach(session -> {
                    Player player = Bukkit.getPlayer(session.getPlayerUUID());
                    if (player == null || !player.isOnline()) {
                        playerSessions.remove(session.getPlayerUUID());
                        return;
                    }

                    // Vérification du changement de monde
                    if (!player.getWorld().getName().equals(session.getWorldName())) {
                        ejectFromParkour(player, "protection.teleport-denied");
                        return;
                    }

                    // Filet de sécurité du ProtectionListener : un passager monté sans EntityMountEvent est aussi sorti.
                    if (player.isInsideVehicle()) {
                        ejectFromParkour(player, "protection.vehicle-denied");
                        return;
                    }
                    if (isFlying(player)) {
                        ejectFromParkour(player, "protection.fly-denied");
                        return;
                    }

                    Parkour parkour = session.getParkour();
                    if (parkour.getMaxTime() > 0 && session.getElapsedTime() > parkour.getMaxTime()) {
                        player.sendMessage(plugin.getConfigManager().getMessage("time-expired").replace("{parkour}", parkour.getDisplayName()));
                        endParkour(player, false, true); // Téléporter au spawn de fin
                        return;
                    }
                    String format = plugin.getConfigManager().getActionbarFormat();
                    String time = TimeUtil.formatTime(session.getElapsedTime());
                    String message = format.replace("{parkour_display_name}", parkour.getDisplayName()).replace("{time}", time);
                    player.sendActionBar(Couleurs.composant(message));
                });
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    /** Vol ou élytres, même sans l'évènement du décollage (mode spectateur, vol donné par un autre plugin). */
    public static boolean isFlying(Player player) {
        return player.isFlying() || player.isGliding();
    }

    private void giveParkourItems(Player player) {
        player.getInventory().clear();
        for (String item : ConfigManager.OBJETS) {
            if (plugin.getConfigManager().getMainConfig().getBoolean("parkour-items." + item + ".enabled")) {
                createParkourItem(player, item);
            }
        }
    }

    private void createParkourItem(Player player, String itemName) {
        String basePath = "parkour-items." + itemName;
        FileConfiguration config = plugin.getConfigManager().getMainConfig();
        int slot = plugin.getConfigManager().itemSlot(itemName);
        if (slot < 0) return;
        Material material = NomsJeu.materiau(config.getString(basePath + ".material", "STONE"), plugin.getLogger(),
            "config.yml, " + basePath + ".material");
        String name = config.getString(basePath + ".name", itemName);
        List<String> lore = config.getStringList(basePath + ".lore");
        ItemStack item = new ItemStack(material != null ? material : Material.STONE);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Couleurs.composant(name));
            List<Component> loreComponents = new ArrayList<>();
            for (String line : lore) {
                loreComponents.add(Couleurs.composant(line).colorIfAbsent(NamedTextColor.GRAY));
            }
            meta.lore(loreComponents);
            ParkourItems.mark(meta);
            item.setItemMeta(meta);
        }
        player.getInventory().setItem(slot, item);
    }

    /** Le joueur revoit tous les autres normalement. */
    public void restorePlayerVisibility(Player player) {
        ghosts.release(player, player.getUniqueId());
    }
}
