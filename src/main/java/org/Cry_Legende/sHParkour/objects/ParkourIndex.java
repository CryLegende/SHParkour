package org.Cry_Legende.sHParkour.objects;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Index des plaques de tous les parcours, par monde. Instantané immuable reconstruit quand un parcours
 * est chargé, retiré ou modifié, et lu sans verrou par les écouteurs de mouvement (fils de région compris) : un pas de joueur
 * coûte une recherche dans une table au lieu d'une boucle sur tous les parcours et tous leurs checkpoints.
 * <p>
 * Rien de Bukkit ici : les positions arrivent en nombres, ce qui permet de le tester seul. {@code P} est le type du parcours.
 *
 * @param <P> parcours
 */
public final class ParkourIndex<P> {

    public enum Kind {START, END, CHECKPOINT}

    /** Plaque posée à une position de bloc : le premier parcours (dans l'ordre d'ajout) qui y met un point l'emporte. */
    public record Plate<P>(P parkour, Kind kind, int index) {
    }

    /** Position d'un point d'un parcours (départ, arrivée, checkpoint), telle qu'écrite dans son fichier. */
    public record Point(UUID world, double x, double y, double z) {
    }

    private final Map<UUID, Map<Long, Plate<P>>> worlds;

    private ParkourIndex(Map<UUID, Map<Long, Plate<P>>> worlds) {
        this.worlds = worlds;
    }

    /** Index vide. */
    public static <P> ParkourIndex<P> empty() {
        return new ParkourIndex<>(Map.of());
    }

    public static <P> Builder<P> builder() {
        return new Builder<>();
    }

    /** Clé d'une position de bloc (x et z sur 26 bits, y sur 12 : la hauteur d'un monde tient largement). */
    static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    /** Plaque de parcours à cette position de bloc, ou null. */
    public Plate<P> plateAt(UUID world, int x, int y, int z) {
        Map<Long, Plate<P>> plates = worlds.get(world);
        return plates == null ? null : plates.get(key(x, y, z));
    }

    /** Nombre de plaques indexées (essais). */
    int plateCount() {
        return worlds.values().stream().mapToInt(Map::size).sum();
    }

    public static final class Builder<P> {
        private final Map<UUID, Map<Long, Plate<P>>> worlds = new HashMap<>();

        /**
         * Ajoute un parcours. Départ, arrivée puis checkpoints dans l'ordre : comme la boucle d'origine, le premier point qui
         * tombe sur une plaque la garde. Un point sans monde est ignoré.
         */
        public Builder<P> add(P parkour, Point start, Point end, List<Point> checkpoints) {
            point(parkour, Kind.START, -1, start);
            point(parkour, Kind.END, -1, end);
            for (int i = 0; i < checkpoints.size(); i++) {
                point(parkour, Kind.CHECKPOINT, i, checkpoints.get(i));
            }
            return this;
        }

        private void point(P parkour, Kind kind, int index, Point point) {
            if (point == null || point.world() == null) {
                return;
            }
            int x = (int) Math.floor(point.x());
            int y = (int) Math.floor(point.y());
            int z = (int) Math.floor(point.z());
            worlds.computeIfAbsent(point.world(), id -> new HashMap<>()).putIfAbsent(key(x, y, z), new Plate<>(parkour, kind, index));
        }

        public ParkourIndex<P> build() {
            return new ParkourIndex<>(Map.copyOf(worlds));
        }
    }
}
