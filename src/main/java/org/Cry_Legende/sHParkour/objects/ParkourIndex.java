package org.Cry_Legende.sHParkour.objects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Index des plaques et des hologrammes de tous les parcours, par monde. Instantané immuable reconstruit quand un parcours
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

    /**
     * Hologramme d'un point. {@code type} et {@code name} sont calculés une fois : « start », « end » ou « checkpoint_N », et
     * « shparkour_&lt;parcours&gt;_&lt;type&gt; », le nom que FancyHolograms connaît.
     */
    public static final class HoloPoint<P> {
        public final P parkour;
        public final String type;
        public final String name;
        public final double x;
        public final double y;
        public final double z;
        /**
         * Prochain essai de création permis, en {@link System#nanoTime()} (comparer par différence) : un hologramme qui ne peut
         * pas être créé n'est pas retenté à chaque pas. Le premier essai est permis tout de suite.
         */
        public volatile long nextAttempt = System.nanoTime();

        HoloPoint(P parkour, String type, String name, Point point) {
            this.parkour = parkour;
            this.type = type;
            this.name = name;
            this.x = point.x();
            this.y = point.y();
            this.z = point.z();
        }
    }

    private static final class World<P> {
        final Map<Long, Plate<P>> plates = new HashMap<>();
        final List<HoloPoint<P>> holos = new ArrayList<>();
        HoloPoint<P>[] holoArray;
    }

    @SuppressWarnings("rawtypes")
    private static final HoloPoint[] NONE = new HoloPoint[0];

    private final Map<UUID, World<P>> worlds;

    private ParkourIndex(Map<UUID, World<P>> worlds) {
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
        World<P> w = worlds.get(world);
        return w == null ? null : w.plates.get(key(x, y, z));
    }

    /** Hologrammes des parcours de ce monde (tableau vide s'il n'y en a pas). */
    @SuppressWarnings("unchecked")
    public HoloPoint<P>[] holoPoints(UUID world) {
        World<P> w = worlds.get(world);
        return w == null ? NONE : w.holoArray;
    }

    /** Nombre de plaques indexées (tests, journal). */
    public int plateCount() {
        int total = 0;
        for (World<P> w : worlds.values()) {
            total += w.plates.size();
        }
        return total;
    }

    public static final class Builder<P> {
        private final Map<UUID, World<P>> worlds = new HashMap<>();

        /**
         * Ajoute un parcours. Départ, arrivée puis checkpoints dans l'ordre : comme la boucle d'origine, le premier point qui
         * tombe sur une plaque la garde. Un point sans monde est ignoré.
         */
        public Builder<P> add(P parkour, String internalName, Point start, Point end, List<Point> checkpoints) {
            point(parkour, internalName, Kind.START, -1, "start", start);
            point(parkour, internalName, Kind.END, -1, "end", end);
            for (int i = 0; i < checkpoints.size(); i++) {
                point(parkour, internalName, Kind.CHECKPOINT, i, "checkpoint_" + i, checkpoints.get(i));
            }
            return this;
        }

        private void point(P parkour, String internalName, Kind kind, int index, String type, Point point) {
            if (point == null || point.world() == null) {
                return;
            }
            World<P> w = worlds.computeIfAbsent(point.world(), id -> new World<>());
            int x = (int) Math.floor(point.x());
            int y = (int) Math.floor(point.y());
            int z = (int) Math.floor(point.z());
            w.plates.putIfAbsent(key(x, y, z), new Plate<>(parkour, kind, index));
            w.holos.add(new HoloPoint<>(parkour, type, "shparkour_" + internalName + "_" + type, point));
        }

        @SuppressWarnings("unchecked")
        public ParkourIndex<P> build() {
            for (World<P> w : worlds.values()) {
                w.holoArray = w.holos.toArray(new HoloPoint[0]);
            }
            return new ParkourIndex<>(Map.copyOf(worlds));
        }
    }
}
