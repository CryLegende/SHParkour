package org.Cry_Legende.sHParkour.listeners;

import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.managers.ConfigManager;
import org.Cry_Legende.sHParkour.managers.ParkourManager;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.objects.ParkourIndex;
import org.Cry_Legende.sHParkour.objects.ParkourSession;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

public class PlayerMoveListener implements Listener {

    private final SHParkour plugin;
    private final ParkourManager parkourManager;

    public PlayerMoveListener(SHParkour plugin) {
        this.plugin = plugin;
        this.parkourManager = plugin.getParkourManager();
    }

    // Un déplacement annulé par un autre plugin n'a pas eu lieu : il ne fait pas toucher une plaque.
    @EventHandler(ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        int x = to.getBlockX();
        int y = to.getBlockY();
        int z = to.getBlockZ();
        if (from.getBlockX() == x && from.getBlockY() == y && from.getBlockZ() == z) {
            return;
        }
        Player player = event.getPlayer();

        ParkourSession session = parkourManager.getSession(player);
        if (session != null) {
            if (ParkourManager.isFlying(player)) {
                parkourManager.ejectFromParkour(player, "protection.fly-denied");
                return;
            }
            ConfigManager config = plugin.getConfigManager();
            // isOnGround() est déprécié (état envoyé par le client) mais reste le seul signal sans collision à recalculer par pas
            if (player.isOnGround()) {
                session.setLastSafeLocation(player.getLocation());
            } else if (config.isFallProtectionEnabled()) {
                double maxFallDistance = config.getMaxFallDistance();
                Location lastSafe = session.getLastSafeLocation();
                if (maxFallDistance > 0 && lastSafe != null && lastSafe.getY() - to.getY() > maxFallDistance) {
                    parkourManager.fall(player);
                    session.setLastSafeLocation(player.getLocation());
                    return;
                }
            }
        }

        // Une recherche dans l'index des plaques ; le bloc n'est lu que si une plaque de parcours est bien là
        ParkourIndex.Plate<Parkour> plate = parkourManager.getIndex().plateAt(to.getWorld().getUID(), x, y, z);
        if (plate == null || !Tag.PRESSURE_PLATES.isTagged(to.getBlock().getType())) {
            return;
        }
        Parkour parkour = plate.parkour();
        switch (plate.kind()) {
            case START -> parkourManager.startParkour(player, parkour);
            case END -> {
                ParkourSession current = parkourManager.getSession(player);
                if (current != null && current.getParkour().equals(parkour)) {
                    if (current.getLastCheckpoint() == parkour.getCheckpointCount() - 1) {
                        parkourManager.endParkour(player, true);
                    } else {
                        player.sendMessage(plugin.getConfigManager().getMessage("checkpoints-missing"));
                    }
                }
            }
            case CHECKPOINT -> {
                ParkourSession current = parkourManager.getSession(player);
                if (current != null && current.getParkour().equals(parkour)) {
                    parkourManager.reachCheckpoint(player, plate.index());
                }
            }
        }
    }
}
