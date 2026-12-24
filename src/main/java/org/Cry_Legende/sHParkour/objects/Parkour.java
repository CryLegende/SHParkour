package org.Cry_Legende.sHParkour.objects;

import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.utils.LocationUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

public class Parkour {

    private final SHParkour plugin;
    private final String internalName;
    // Lus par les écouteurs de mouvement (plusieurs fils), changés par les commandes d'administration : volatile.
    private volatile String displayName;
    private volatile Location start;
    private volatile Location end;
    private volatile Location respawn;
    private volatile Location endSpawn;
    private final List<Location> checkpoints = new CopyOnWriteArrayList<>();
    private volatile Material startPlate;
    private volatile Material checkpointPlate;
    private volatile Material endPlate;
    private volatile long maxTime; // en millisecondes
    private volatile List<Medal> medals = List.of();
    // Fichier du parcours tel qu'il a été lu, relu seulement quand le fichier change (récompenses, hologrammes)
    private volatile FileConfiguration config;
    private volatile long configStamp;

    public Parkour(SHParkour plugin, String internalName) {
        this.plugin = plugin;
        this.internalName = internalName;
        load();
    }

    public void load() {
        FileConfiguration config = getConfig();
        if (config == null) return;

        this.displayName = config.getString("display-name", internalName);
        this.start = LocationUtil.deserialize(config.getString("start"));
        this.end = LocationUtil.deserialize(config.getString("end"));
        this.respawn = LocationUtil.deserialize(config.getString("respawn"));
        this.endSpawn = LocationUtil.deserialize(config.getString("end-spawn"));

        this.startPlate = getMaterialFromString(config.getString("plates.start", "HEAVY_WEIGHTED_PRESSURE_PLATE"), "HEAVY_WEIGHTED_PRESSURE_PLATE");
        this.checkpointPlate = getMaterialFromString(config.getString("plates.checkpoint", "STONE_PRESSURE_PLATE"), "STONE_PRESSURE_PLATE");
        this.endPlate = getMaterialFromString(config.getString("plates.end", "LIGHT_WEIGHTED_PRESSURE_PLATE"), "LIGHT_WEIGHTED_PRESSURE_PLATE");

        int maxTimeSeconds = config.getInt("max-time", 0);
        this.maxTime = (maxTimeSeconds > 0) ? maxTimeSeconds * 1000L : 0;

        this.medals = MedalEvaluator.parse(config.getMapList("medailles"),
            warning -> plugin.getLogger().warning("Parcours " + internalName + ", " + warning));

        List<Location> loaded = new ArrayList<>();
        for (String s : config.getStringList("checkpoints")) {
            Location loc = LocationUtil.deserialize(s);
            if (loc != null) {
                loaded.add(loc);
            }
        }
        this.checkpoints.clear();
        this.checkpoints.addAll(loaded);
    }

    /** Écrit les points et le nom affiché dans le fichier, sans toucher au reste ; un fichier illisible n'est pas écrasé. */
    private void save() {
        File parkourFile = plugin.getConfigManager().getParkourFile(internalName);
        YamlConfiguration config;
        try {
            config = plugin.getConfigManager().getParkourConfig(internalName);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe(e.getMessage() + ". Parcours non enregistré, le fichier n'a pas été touché.");
            return;
        }
        if (config == null) {
            config = new YamlConfiguration();
        }

        config.set("display-name", displayName);
        config.set("start", LocationUtil.serialize(start));
        config.set("end", LocationUtil.serialize(end));
        config.set("respawn", LocationUtil.serialize(respawn));
        config.set("end-spawn", LocationUtil.serialize(endSpawn));
        config.set("checkpoints", checkpoints.stream().map(LocationUtil::serialize).collect(Collectors.toList()));

        try {
            config.save(parkourFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Impossible de sauvegarder le parcours " + internalName + ": " + e.getMessage());
        }
    }

    private Material getMaterialFromString(String materialName, String defaultMaterial) {
        Material mat = NomsJeu.materiau(materialName, null, null);
        if (mat == null || !mat.name().endsWith("_PRESSURE_PLATE")) {
            plugin.getLogger().warning("Matériau invalide ou n'est pas une plaque de pression '" + materialName + "' pour le parcours " + internalName + ". Utilisation du défaut.");
            return Material.getMaterial(defaultMaterial);
        }
        return mat;
    }

    // Getters

    /**
     * Fichier du parcours. Gardé en mémoire et relu seulement quand le fichier a changé (modification à la main, ou
     * enregistrement par une commande), au lieu d'être lu et analysé à chaque appel. Null si le fichier n'existe plus.
     * Illisible, il est dit une fois en console et ses réglages d'avant restent : personne ne perd sa récompense.
     */
    public FileConfiguration getConfig() {
        File file = plugin.getConfigManager().getParkourFile(internalName);
        long stamp = file.lastModified() + file.length();
        FileConfiguration current = config;
        if (current != null && stamp == configStamp) {
            return current;
        }
        synchronized (this) {
            if (config == null || stamp != configStamp) {
                configStamp = stamp;
                try {
                    config = plugin.getConfigManager().getParkourConfig(internalName);
                } catch (IOException | InvalidConfigurationException e) {
                    plugin.getLogger().severe(e.getMessage() + ". Les réglages d'avant de ce parcours restent.");
                }
            }
            return config;
        }
    }

    public String getInternalName() {
        return internalName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Location getStart() {
        return start;
    }

    public Location getEnd() {
        return end;
    }

    public Location getRespawn() {
        return respawn;
    }

    public Location getEndSpawn() {
        return endSpawn;
    }

    public List<Location> getCheckpoints() {
        return checkpoints;
    }

    public int getCheckpointCount() {
        return checkpoints.size();
    }

    public Location getCheckpoint(int index) {
        if (index >= 0 && index < checkpoints.size()) {
            return checkpoints.get(index);
        }
        return null;
    }

    public Material getStartPlate() {
        return startPlate;
    }

    public Material getCheckpointPlate() {
        return checkpointPlate;
    }

    public Material getEndPlate() {
        return endPlate;
    }

    public long getMaxTime() {
        return maxTime;
    }

    /** Médailles de temps du parcours, dans l'ordre du fichier (la position sert d'identifiant). */
    public List<Medal> getMedals() {
        return medals;
    }

    /** Vrai si une des positions du parcours se trouve dans ce monde. */
    public boolean usesWorld(World world) {
        List<Location> locations = new ArrayList<>(checkpoints);
        locations.add(start);
        locations.add(end);
        locations.add(respawn);
        locations.add(endSpawn);
        for (Location location : locations) {
            if (location != null && world.equals(location.getWorld())) {
                return true;
            }
        }
        return false;
    }

    /** Résumé court des points du parcours (départ, checkpoints, arrivée) : il change dès que l'un d'eux bouge, s'ajoute ou disparaît. */
    public String getLayout() {
        List<Location> points = new ArrayList<>(checkpoints);
        points.add(start);
        points.add(end);
        return Integer.toHexString(points.stream().map(LocationUtil::serialize).collect(Collectors.joining("|")).hashCode());
    }

    // Setters
    public void setDisplayName(String displayName) {
        this.displayName = displayName;
        save();
    }

    public void setStart(Location start) {
        this.start = start;
        save();
        plugin.getParkourManager().rebuildIndex();
    }

    public void setEnd(Location end) {
        this.end = end;
        save();
        plugin.getParkourManager().rebuildIndex();
    }

    public void setRespawn(Location respawn) {
        this.respawn = respawn;
        save();
    }

    public void setEndSpawn(Location endSpawn) {
        this.endSpawn = endSpawn;
        save();
    }

    public int addCheckpoint(Location checkpoint) {
        this.checkpoints.add(checkpoint);
        save();
        plugin.getParkourManager().rebuildIndex();
        return this.checkpoints.size();
    }

    public boolean editCheckpoint(int index, Location checkpoint) {
        if (index < 0 || index >= this.checkpoints.size()) {
            return false;
        }
        this.checkpoints.set(index, checkpoint);
        save();
        plugin.getParkourManager().rebuildIndex();
        return true;
    }

    public boolean removeCheckpoint(int index) {
        if (index < 0 || index >= this.checkpoints.size()) {
            return false;
        }
        this.checkpoints.remove(index);
        save();
        plugin.getParkourManager().rebuildIndex();
        return true;
    }
}
