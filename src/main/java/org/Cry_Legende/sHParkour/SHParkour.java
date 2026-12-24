package org.Cry_Legende.sHParkour;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import de.oliver.fancyholograms.api.FancyHologramsPlugin;
import org.Cry_Legende.sHParkour.commands.ParkourCommand;
import org.Cry_Legende.sHParkour.infini.CommandesInfini;
import org.Cry_Legende.sHParkour.infini.EcouteursInfini;
import org.Cry_Legende.sHParkour.infini.ManagerInfini;
import org.Cry_Legende.sHParkour.infini.PaquetsInfini;
import org.Cry_Legende.sHParkour.listeners.*;
import org.Cry_Legende.sHParkour.managers.*;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.placeholders.ParkourExpansion;
import org.Cry_Legende.sHParkour.utils.ParkourItems;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import org.Cry_Legende.sHInventoryPages.SHInventoryPages;
import org.Cry_Legende.sHInventoryPages.api.ISHInventoryPagesAPI;

import java.util.Objects;

public final class SHParkour extends JavaPlugin {

    private static SHParkour instance;
    private ConfigManager configManager;
    private ParkourManager parkourManager;
    private ResumeManager resumeManager;
    private HologramManager hologramManager;
    private PlayerDataManager playerDataManager;
    private PlayerStateManager playerStateManager;
    private BlockManager blockManager;
    private ManagerInfini infini;
    private CommandesInfini commandesInfini;
    private PacketListenerCommon paquetsInfini;
    private ParkourExpansion expansion;

    private ISHInventoryPagesAPI shInventoryPagesAPI = null;

    @Override
    public void onEnable() {
        instance = this;
        declarerPermissions();

        // Vérification des dépendances
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null || !FancyHologramsPlugin.isEnabled()) {
            getLogger().severe("Une dépendance requise (PlaceholderAPI ou FancyHolograms) est manquante. Désactivation...");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // AJOUT: Hook avec SHInventoryPages
        Plugin shInventoryPlugin = Bukkit.getPluginManager().getPlugin("SHInventoryPages");
        if (shInventoryPlugin instanceof SHInventoryPages && shInventoryPlugin.isEnabled()) {
            this.shInventoryPagesAPI = ((SHInventoryPages) shInventoryPlugin).getApi();
            if (this.shInventoryPagesAPI != null) {
            } else {
                getLogger().warning("Could not retrieve SHInventoryPages API, page switch blocking will not work.");
            }
        } else {
            getLogger().warning("SHInventoryPages plugin not found or not enabled. Page switch blocking will not work.");
            // Tu peux décider si c'est une dépendance dure et désactiver ton plugin ici si nécessaire.
            // Pour l'instant, on le laisse comme une dépendance optionnelle.
        }
        // FIN AJOUT

        // Initialisation des managers
        ParkourItems.init(this);
        this.configManager = new ConfigManager(this);
        this.blockManager = new BlockManager(this);
        this.playerStateManager = new PlayerStateManager(this);
        this.playerDataManager = new PlayerDataManager(this);
        this.hologramManager = new HologramManager(this);
        // MODIFICATION: Passer l'API au ParkourManager
        this.parkourManager = new ParkourManager(this, shInventoryPagesAPI); // Passage de l'API
        this.resumeManager = new ResumeManager(this, shInventoryPagesAPI);

        // Chargement des données
        configManager.loadConfigs();
        playerDataManager.loadPlayerData();
        parkourManager.loadParkours();
        infini = new ManagerInfini(this);
        infini.charger();

        // Enregistrement des commandes et listeners
        ParkourCommand parkourCommand = new ParkourCommand(this);
        Objects.requireNonNull(getCommand("parkour")).setExecutor(parkourCommand);
        Objects.requireNonNull(getCommand("parkour")).setTabCompleter(parkourCommand);
        getServer().getPluginManager().registerEvents(new PlayerMoveListener(this), this);
        getServer().getPluginManager().registerEvents(new PlayerInteractListener(this), this);
        getServer().getPluginManager().registerEvents(new ProtectionListener(this), this);
        getServer().getPluginManager().registerEvents(new PlayerConnectionListener(this), this);
        getServer().getPluginManager().registerEvents(new HologramVisibilityListener(this), this);
        getServer().getPluginManager().registerEvents(new WorldListener(this), this);

        // Mode infini : événements, paquets de blocs, commande des joueurs
        getServer().getPluginManager().registerEvents(new EcouteursInfini(this, infini), this);
        try {
            paquetsInfini = PacketEvents.getAPI().getEventManager().registerListener(new PaquetsInfini(infini, getLogger()));
        } catch (Throwable e) {
            getLogger().warning("Mode infini : écoute des paquets de blocs impossible (" + e + "), les blocs sont seulement renvoyés toutes les deux secondes.");
        }
        commandesInfini = new CommandesInfini(this, infini);
        Objects.requireNonNull(getCommand("jumpsecret")).setExecutor(commandesInfini);
        Objects.requireNonNull(getCommand("jumpsecret")).setTabCompleter(commandesInfini);

        expansion = new ParkourExpansion(this);
        expansion.register();
        blockManager.startIntegrityCheck();
        // Sauvegarde périodique : sans elle, un arrêt brutal perdait les records faits depuis la dernière déconnexion.
        long saveTicks = configManager.getMainConfig().getLong("sauvegarde-minutes", 5) * 60L * 20L;
        if (saveTicks > 0) {
            getServer().getScheduler().runTaskTimer(this, playerDataManager::savePlayerDataAsync, saveTicks, saveTicks);
        }
        // Plugin rechargé serveur allumé : les joueurs coupés dans leur course sont déjà là
        getServer().getOnlinePlayers().forEach(resumeManager::offerLater);
    }

    @Override
    public void onDisable() {
        // Une expansion « persistante » reste chez PlaceholderAPI après l'arrêt du plugin : sans ce retrait, un rechargement
        // à chaud garderait l'ancienne, liée aux anciennes données.
        if (expansion != null) {
            expansion.unregister();
            expansion = null;
        }
        // Les parties du mode infini se terminent d'abord : leurs scores sont sauvegardés avec le reste
        if (infini != null) {
            infini.arreterTout();
        }
        if (paquetsInfini != null) {
            try {
                PacketEvents.getAPI().getEventManager().unregisterListener(paquetsInfini);
            } catch (Throwable ignored) {
                // PacketEvents s'arrête avant nous
            }
            paquetsInfini = null;
        }
        if (parkourManager != null) {
            for (Parkour parkour : parkourManager.getAllParkours()) {
                hologramManager.deleteHolograms(parkour);
                blockManager.removeParkourBlocks(parkour);
            }
            parkourManager.shutdown(); // parkourManager s'occupera de débloquer les joueurs
        }
        if (playerDataManager != null) {
            playerDataManager.savePlayerData();
        }
    }

    public static SHParkour getInstance() {
        return instance;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public ParkourManager getParkourManager() {
        return parkourManager;
    }

    public ResumeManager getResumeManager() {
        return resumeManager;
    }

    public HologramManager getHologramManager() {
        return hologramManager;
    }

    public PlayerDataManager getPlayerDataManager() {
        return playerDataManager;
    }

    public PlayerStateManager getPlayerStateManager() {
        return playerStateManager;
    }

    public ManagerInfini getInfini() {
        return infini;
    }

    public CommandesInfini getCommandesInfini() {
        return commandesInfini;
    }

    public BlockManager getBlockManager() {
        return blockManager;
    }

    // AJOUT: Getter pour l'API (si d'autres classes en ont besoin, bien que ParkourManager soit le point central ici)
    public ISHInventoryPagesAPI getShInventoryPagesAPI() {
        return shInventoryPagesAPI;
    }
    // FIN AJOUT

    /**
     * Les permissions de plugin.yml que le serveur ne connaît pas encore. Un chargement à chaud (PlugMan) ne les déclare
     * pas, et une permission inconnue est refusée à tout joueur qui n'est pas op.
     */
    private void declarerPermissions() {
        var pm = getServer().getPluginManager();
        int n = 0;
        for (org.bukkit.permissions.Permission p : getPluginMeta().getPermissions()) {
            if (pm.getPermission(p.getName()) == null) {
                pm.addPermission(p);
                n++;
            }
        }
        if (n > 0) {
            getLogger().info(n + " permission(s) déclarée(s) au serveur, absentes après un chargement à chaud.");
        }
    }
}
