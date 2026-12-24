package org.Cry_Legende.sHParkour.objects;

import org.bukkit.Location;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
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
    /** Temps écoulé à chaque checkpoint de cette course, dans l'ordre, en millisecondes. */
    private final List<Long> passages = new CopyOnWriteArrayList<>();

    public ParkourSession(UUID playerUUID, Parkour parkour, Location startLocation) {
        this.playerUUID = playerUUID;
        this.parkour = parkour;
        this.startNanos = System.nanoTime();
        this.lastCheckpoint = -1;
        this.playersVisible = true;
        this.lastSafeLocation = startLocation;
        this.worldName = startLocation.getWorld().getName(); // On enregistre le monde au début
    }

    /** Course reprise après une coupure : son temps déjà écoulé et ses checkpoints franchis. */
    public ParkourSession(UUID playerUUID, Parkour parkour, Location checkpoint, long elapsedMillis, List<Long> passages) {
        this(playerUUID, parkour, checkpoint);
        this.startNanos = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(elapsedMillis);
        this.passages.addAll(passages);
        this.lastCheckpoint = passages.size() - 1;
    }

    public void resetTime() {
        this.startNanos = System.nanoTime();
        this.lastCheckpoint = -1;
        this.passages.clear();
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

    /** Checkpoint franchi : rend le temps écoulé à ce point. */
    public long passCheckpoint(int checkpoint) {
        long time = getElapsedTime();
        this.lastCheckpoint = checkpoint;
        this.passages.add(time);
        return time;
    }

    /** Temps de passage de la course, un par checkpoint franchi. */
    public List<Long> getPassages() {
        return List.copyOf(passages);
    }

    public void setPlayersVisible(boolean playersVisible) {
        this.playersVisible = playersVisible;
    }

    public void setLastSafeLocation(Location lastSafeLocation) {
        this.lastSafeLocation = lastSafeLocation;
    }
}
