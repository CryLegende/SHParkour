package org.Cry_Legende.sHParkour.managers;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.Cry_Legende.sHInventoryPages.api.ISHInventoryPagesAPI;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.objects.InterruptedRun;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.objects.ParkourSession;
import org.Cry_Legende.sHParkour.utils.Refus;
import org.Cry_Legende.sHParkour.utils.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reprise d'une course coupée par une déconnexion ou un arrêt du serveur (config.yml, section « reprise »). La course est retenue si le
 * joueur a franchi un checkpoint ; à son retour, un bouton (/parkour reprendre) le ramène à ce checkpoint. Le chrono n'a pas cessé de
 * tourner, et la position du départ ne compte pas : partir en pleine chute ne fait rien gagner.
 */
public class ResumeManager {

    /** Commande du bouton. */
    public static final String COMMAND = "/parkour reprendre";

    private final SHParkour plugin;
    private final ISHInventoryPagesAPI pages;
    /** Joueurs dont le checkpoint est en cours de chargement : un second clic ne lance rien de plus. */
    private final Set<UUID> loading = ConcurrentHashMap.newKeySet();

    public ResumeManager(SHParkour plugin, @Nullable ISHInventoryPagesAPI pages) {
        this.plugin = plugin;
        this.pages = pages;
    }

    private FileConfiguration config() {
        return plugin.getConfigManager().getMainConfig();
    }

    /** La course de ce joueur vient d'être coupée. Rien à retenir sans checkpoint franchi, ni quand son temps est épuisé. */
    void remember(ParkourSession session) {
        List<Long> passages = session.getPassages();
        long delay = (long) (config().getDouble("reprise.delai-minutes", 10) * 60_000L);
        if (passages.isEmpty() || !config().getBoolean("reprise.actif", true)) {
            return;
        }
        Parkour parkour = session.getParkour();
        long now = System.currentTimeMillis();
        long startedAt = now - session.getElapsedTime();
        InterruptedRun run = new InterruptedRun(parkour.getInternalName(), parkour.getDisplayName(), parkour.getLayout(), passages,
            startedAt, InterruptedRun.expiry(startedAt, now, delay, parkour.getMaxTime()));
        if (run.remaining(now) > 0) {
            plugin.getPlayerDataManager().setInterruptedRun(session.getPlayerUUID(), run);
        }
    }

    /** Connexion : la course à reprendre est proposée quelques secondes plus tard, une fois le chat affiché. */
    public void offerLater(Player player) {
        if (plugin.getPlayerDataManager().getInterruptedRun(player.getUniqueId()) == null) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isConnected()) {
                offer(player);
            }
        }, Math.max(1L, config().getLong("reprise.delai-connexion-ticks", 60L)));
    }

    private void offer(Player player) {
        InterruptedRun run = plugin.getPlayerDataManager().getInterruptedRun(player.getUniqueId());
        if (run == null) {
            return;
        }
        if (over(player, run) != null) {
            plugin.getPlayerDataManager().removeInterruptedRun(player.getUniqueId(), run);
            return;
        }
        LegacyComponentSerializer legacy = LegacyComponentSerializer.legacySection();
        ConfigManager texts = plugin.getConfigManager();
        Component button = legacy.deserialize(texts.getText("reprise.bouton"))
            .hoverEvent(legacy.deserialize(fill(texts.getText("reprise.bouton-aide"), run)))
            .clickEvent(ClickEvent.runCommand(COMMAND));
        player.sendMessage(legacy.deserialize(fill(texts.getMessage("reprise.message"), run)).appendSpace().append(button));
    }

    /** /parkour reprendre : remet le joueur à son dernier checkpoint, ou lui dit ce qui l'en empêche. */
    public void resume(Player player) {
        InterruptedRun run = check(player);
        if (run == null) {
            return;
        }
        Location checkpoint = plugin.getParkourManager().getParkour(run.parkour()).getCheckpoint(run.checkpoint());
        if (checkpoint.isChunkLoaded()) {
            enter(player, run);
            return;
        }
        // Le morceau de monde du checkpoint se charge hors du fil principal ; tout est revérifié à son arrivée
        UUID uuid = player.getUniqueId();
        if (!loading.add(uuid)) {
            return;
        }
        checkpoint.getWorld().getChunkAtAsync(checkpoint).whenComplete((chunk, error) -> {
            var task = player.getScheduler().run(plugin, t -> {
                loading.remove(uuid);
                InterruptedRun still = check(player);
                if (still != null) {
                    enter(player, still);
                }
            }, () -> loading.remove(uuid));
            if (task == null) {
                loading.remove(uuid);
            }
        });
    }

    /** La course que ce joueur peut reprendre maintenant ; sinon null, et il sait pourquoi. */
    @Nullable
    private InterruptedRun check(Player player) {
        // Déjà en course : le second clic d'un double clic, rien à dire
        if (plugin.getParkourManager().isInParkour(player)) {
            return null;
        }
        PlayerDataManager data = plugin.getPlayerDataManager();
        InterruptedRun run = data.getInterruptedRun(player.getUniqueId());
        if (run == null) {
            player.sendMessage(plugin.getConfigManager().getMessage("reprise.aucune"));
            return null;
        }
        String reason = over(player, run);
        if (reason != null) {
            data.removeInterruptedRun(player.getUniqueId(), run);
        } else {
            reason = busy(player, run);
        }
        if (reason == null) {
            return run;
        }
        player.sendMessage(fill(plugin.getConfigManager().getMessage(reason), run));
        return null;
    }

    /** Raison pour laquelle cette course ne se reprendra plus (clé de messages.yml), ou null. */
    @Nullable
    private String over(Player player, InterruptedRun run) {
        if (run.remaining(System.currentTimeMillis()) <= 0) {
            return "reprise.trop-tard";
        }
        ParkourManager parkours = plugin.getParkourManager();
        if (parkours.isPending(run.parkour())) {
            return null;
        }
        Parkour parkour = parkours.getParkour(run.parkour());
        if (parkour == null || !isOpen(player, parkour)) {
            return "reprise.ferme";
        }
        return parkour.getLayout().equals(run.layout()) ? null : "reprise.change";
    }

    /** Parcours d'une fête finie : la permission de son warp (« retour » de son fichier) n'est plus donnée, on n'y revient pas. */
    private static boolean isOpen(Player player, Parkour parkour) {
        FileConfiguration file = parkour.getConfig();
        String permission = file == null ? "" : file.getString("retour.permission", "");
        return permission.isBlank() || player.hasPermission(permission);
    }

    /** Ce qui empêche ce joueur de reprendre pour l'instant (clé de messages.yml), ou null. */
    @Nullable
    private String busy(Player player, InterruptedRun run) {
        if (plugin.getInfini().joue(player)) {
            return "infini.deja";
        }
        if (config().getStringList("reprise.mondes-interdits").contains(player.getWorld().getName())) {
            return "reprise.refus-monde";
        }
        String refused = Refus.cle(config().getMapList("reprise.refus"), p -> Refus.valeur(player, p), player::hasMetadata);
        if (refused != null) {
            return refused;
        }
        if (player.isDead() || plugin.getParkourManager().isPending(run.parkour())) {
            return "reprise.impossible";
        }
        // Pages pas encore chargées, ou inventaire déjà mis de côté par un autre plugin
        if (pages != null && (!pages.isLoaded(player) || pages.isPageSwitchingApiBlocked(player))) {
            return "reprise.refus-inventaire";
        }
        return null;
    }

    private void enter(Player player, InterruptedRun run) {
        PlayerDataManager data = plugin.getPlayerDataManager();
        UUID uuid = player.getUniqueId();
        if (!data.removeInterruptedRun(uuid, run)) {
            return;
        }
        Parkour parkour = plugin.getParkourManager().getParkour(run.parkour());
        Location checkpoint = parkour.getCheckpoint(run.checkpoint());
        Location before = player.getLocation();
        // Ni monture, ni joueur sur la tête : la téléportation serait refusée
        player.leaveVehicle();
        player.eject();
        player.setFallDistance(0f);
        // Le joueur arrive d'abord et son inventaire est mis de côté ensuite : une téléportation refusée ne touche à rien
        boolean arrived = player.teleport(checkpoint);
        if (!arrived || !plugin.getParkourManager().enter(player,
            () -> new ParkourSession(uuid, parkour, checkpoint, run.elapsed(System.currentTimeMillis()), run.passages()))) {
            if (arrived) {
                player.teleport(before);
            }
            data.setInterruptedRun(uuid, run);
            player.sendMessage(fill(plugin.getConfigManager().getMessage("reprise.impossible"), run));
            return;
        }
        data.savePlayerDataAsync();
        player.sendMessage(fill(plugin.getConfigManager().getMessage("reprise.repris"), run));
        // Trace console, comme à l'arrivée : sert à vérifier après coup un temps suspect
        plugin.getLogger().info(player.getName() + " a repris '" + run.parkour() + "' au checkpoint " + (run.checkpoint() + 1)
            + ", chrono a " + TimeUtil.formatTime(run.elapsed(System.currentTimeMillis())) + "s");
    }

    private String fill(String text, InterruptedRun run) {
        ConfigManager texts = plugin.getConfigManager();
        return text.replace("{parkour}", run.displayName()).replace("{index}", String.valueOf(run.checkpoint() + 1))
            .replace("{temps}", TimeUtil.decompte(run.remaining(System.currentTimeMillis()), texts.getText("placeholders.duree-courte"),
                texts.getText("placeholders.duree-longue")));
    }
}
