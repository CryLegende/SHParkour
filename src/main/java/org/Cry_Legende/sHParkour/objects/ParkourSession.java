package org.Cry_Legende.sHParkour.objects;

import org.bukkit.Location;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Course en cours d'un joueur. Les champs changent sur le fil du joueur (déplacement, objets) et sont lus par la tâche de la
 * barre d'action : ils sont {@code volatile}. Le chrono suit l'horloge monotone, pas l'heure de la machine.
 */
public class ParkourSession {

    private final UUID playerUUID;
    private final Parkour parkour;
    private volatile long startNanos;
    private volatile int lastCheckpoint;
    private volatile boolean playersVisible;
    private volatile Location lastSafeLocation;
    private final String worldName; // monde où le parcours a commencé

    public ParkourSession(UUID playerUUID, Parkour parkour, Location startLocation) {
        this.playerUUID = playerUUID;
        this.parkour = parkour;
        this.startNanos = System.nanoTime();
        this.lastCheckpoint = -1;
        this.playersVisible = true;
        this.lastSafeLocation = startLocation;
        this.worldName = startLocation.getWorld().getName(); // On enregistre le monde au début
    }

    public void resetTime() {
        this.startNanos = System.nanoTime();
        this.lastCheckpoint = -1;
    }

    public UUID getPlayerUUID() {
        return playerUUID;
    }

    public Parkour getParkour() {
        return parkour;
    }

    /** Temps écoulé depuis le départ (ou le dernier retour au départ), en millisecondes. */
    public long getElapsedTime() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    public int getLastCheckpoint() {
        return lastCheckpoint;
    }

    public boolean arePlayersVisible() {
        return playersVisible;
    }

    public Location getLastSafeLocation() {
        return lastSafeLocation;
    }

    public String getWorldName() {
        return worldName;
    }

    public void setLastCheckpoint(int lastCheckpoint) {
        this.lastCheckpoint = lastCheckpoint;
    }

    public void setPlayersVisible(boolean playersVisible) {
        this.playersVisible = playersVisible;
    }

    public void setLastSafeLocation(Location lastSafeLocation) {
        this.lastSafeLocation = lastSafeLocation;
    }
}
