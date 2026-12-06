package org.Cry_Legende.sHParkour.listeners;

import de.oliver.fancyholograms.api.HologramManager;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.objects.ParkourIndex;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

public class HologramVisibilityListener implements Listener {

    /**
     * Délai avant de retenter la création d'un hologramme qui n'existe toujours pas (création au tick suivant, ou impossible).
     * Horloge monotone : un recul de l'heure de la machine ne bloque pas les essais suivants.
     */
    private static final long RETRY_NANOS = 2_000_000_000L;

    private final SHParkour plugin;
    private final HologramManager hologramManagerAPI;

    public HologramVisibilityListener(SHParkour plugin) {
        this.plugin = plugin;
        this.hologramManagerAPI = de.oliver.fancyholograms.api.FancyHologramsPlugin.get().getHologramManager();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        // Ne s'exécute que si le joueur change de bloc.
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) {
            return;
        }

        // Les points d'hologramme du monde du joueur, calculés une fois par l'index : aucun parcours dans ce monde, rien à faire.
        ParkourIndex.HoloPoint<Parkour>[] points = plugin.getParkourManager().getIndex().holoPoints(to.getWorld().getUID());
        if (points.length == 0) {
            return;
        }

        // Le joueur doit être à moins de hologrammes.distance-apparition blocs pour déclencher la création.
        double range = plugin.getConfigManager().getHologramDistanceSquared();
        double x = to.getX();
        double y = to.getY();
        double z = to.getZ();
        for (ParkourIndex.HoloPoint<Parkour> point : points) {
            double dx = point.x - x;
            double dy = point.y - y;
            double dz = point.z - z;
            if (dx * dx + dy * dy + dz * dz > range) {
                continue;
            }
            // Si l'hologramme n'existe PAS, on le crée (sa création se fait au tick suivant, sur le fil principal).
            if (hologramManagerAPI.getHologram(point.name).isEmpty()) {
                long now = System.nanoTime();
                if (now - point.nextAttempt >= 0) {
                    point.nextAttempt = now + RETRY_NANOS;
                    plugin.getHologramManager().createSpecificHologram(point.parkour, point.type);
                }
            }
        }
    }
}
