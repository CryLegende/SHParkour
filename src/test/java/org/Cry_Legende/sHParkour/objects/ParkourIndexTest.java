package org.Cry_Legende.sHParkour.objects;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Index des plaques et des hologrammes : même résultat que la boucle sur tous les parcours, sans la boucle. */
class ParkourIndexTest {

    private static final UUID SPAWN = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID EASTER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private static ParkourIndex.Point p(UUID world, double x, double y, double z) {
        return new ParkourIndex.Point(world, x, y, z);
    }

    @Test
    void retrouveDepartArriveeEtCheckpoints() {
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("jump", "jump", p(SPAWN, -125, 85, -88), p(SPAWN, -33, 89, 36),
                List.of(p(SPAWN, -107.67, 84, -105.46), p(SPAWN, -31.43, 84, -26.48)))
            .build();

        ParkourIndex.Plate<String> start = index.plateAt(SPAWN, -125, 85, -88);
        assertEquals(ParkourIndex.Kind.START, start.kind());
        assertEquals("jump", start.parkour());
        assertEquals(ParkourIndex.Kind.END, index.plateAt(SPAWN, -33, 89, 36).kind());
        // coordonnées décimales : le bloc est le sol de la coordonnée, y compris en négatif (-107.67 -> -108)
        ParkourIndex.Plate<String> first = index.plateAt(SPAWN, -108, 84, -106);
        assertEquals(ParkourIndex.Kind.CHECKPOINT, first.kind());
        assertEquals(0, first.index());
        assertEquals(1, index.plateAt(SPAWN, -32, 84, -27).index());
        assertEquals(4, index.plateCount());
    }

    @Test
    void rienAilleursQueSurLesPlaques() {
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("a", "a", p(SPAWN, 10, 65, 10), null, List.of())
            .build();
        assertNull(index.plateAt(SPAWN, 11, 65, 10));
        assertNull(index.plateAt(SPAWN, 10, 66, 10));
        assertNull(index.plateAt(SPAWN, 10, 65, 11));
        // même position dans un autre monde : pas une plaque
        assertNull(index.plateAt(EASTER, 10, 65, 10));
        assertNotNull(index.plateAt(SPAWN, 10, 65, 10));
    }

    @Test
    void positionsNegativesEtLointainesNeSeConfondentPas() {
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("a", "a", p(SPAWN, -1, 64, -1), p(SPAWN, 1, 64, 1), List.of(p(SPAWN, -29_999_000, 300, 29_999_000), p(SPAWN, 29_999_000, -64, -29_999_000)))
            .build();
        assertEquals(ParkourIndex.Kind.START, index.plateAt(SPAWN, -1, 64, -1).kind());
        assertEquals(ParkourIndex.Kind.END, index.plateAt(SPAWN, 1, 64, 1).kind());
        assertEquals(0, index.plateAt(SPAWN, -29_999_000, 300, 29_999_000).index());
        assertEquals(1, index.plateAt(SPAWN, 29_999_000, -64, -29_999_000).index());
        assertNull(index.plateAt(SPAWN, 1, 64, -1));
        assertNull(index.plateAt(SPAWN, -1, 64, 1));
    }

    @Test
    void lePremierPointSurUneMemePlaqueLEmporte() {
        // départ du premier parcours et checkpoint du second sur le même bloc : le premier ajouté décide, comme la boucle d'origine
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("premier", "premier", p(SPAWN, 5, 65, 5), p(SPAWN, 9, 65, 5), List.of())
            .add("second", "second", p(SPAWN, 20, 65, 5), p(SPAWN, 30, 65, 5), List.of(p(SPAWN, 5, 65, 5), p(SPAWN, 9, 65, 5)))
            .build();
        assertEquals("premier", index.plateAt(SPAWN, 5, 65, 5).parkour());
        assertEquals(ParkourIndex.Kind.START, index.plateAt(SPAWN, 5, 65, 5).kind());
        assertEquals("premier", index.plateAt(SPAWN, 9, 65, 5).parkour());
        assertEquals("second", index.plateAt(SPAWN, 20, 65, 5).parkour());
    }

    @Test
    void unParcoursAvecDepartEtArriveeSurLeMemeBlocGardeLeDepart() {
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("a", "a", p(SPAWN, 5, 65, 5), p(SPAWN, 5, 65, 5), List.of(p(SPAWN, 5, 65, 5)))
            .build();
        assertEquals(ParkourIndex.Kind.START, index.plateAt(SPAWN, 5, 65, 5).kind());
    }

    @Test
    void pointsSansMondeIgnores() {
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("a", "a", p(null, 5, 65, 5), null, List.of(p(null, 1, 1, 1)))
            .build();
        assertEquals(0, index.plateCount());
        assertEquals(0, index.holoPoints(SPAWN).length);
    }

    @Test
    void hologrammesParMondeAvecLeursNoms() {
        ParkourIndex<String> index = ParkourIndex.<String>builder()
            .add("jump", "jump", p(SPAWN, -125, 85, -88), p(SPAWN, -33, 89, 36), List.of(p(SPAWN, -107.5, 84, -105.5)))
            .add("easter", "easter", p(EASTER, -1, 52, -49), p(EASTER, 0, 231, -1), List.of(p(EASTER, -14.5, 59, -39.5), p(EASTER, -34.5, 62, -29.5)))
            .build();
        ParkourIndex.HoloPoint<String>[] spawn = index.holoPoints(SPAWN);
        assertEquals(3, spawn.length);
        assertEquals("shparkour_jump_start", spawn[0].name);
        assertEquals("start", spawn[0].type);
        assertEquals("shparkour_jump_end", spawn[1].name);
        assertEquals("shparkour_jump_checkpoint_0", spawn[2].name);
        assertEquals("checkpoint_0", spawn[2].type);
        assertEquals(-107.5, spawn[2].x);
        assertEquals(84, spawn[2].y);
        assertEquals("jump", spawn[2].parkour);

        ParkourIndex.HoloPoint<String>[] easter = index.holoPoints(EASTER);
        assertEquals(4, easter.length);
        assertEquals("shparkour_easter_checkpoint_1", easter[3].name);
        assertEquals(0, index.holoPoints(UUID.randomUUID()).length);
    }

    @Test
    void indexVideNeTrouveRien() {
        ParkourIndex<String> index = ParkourIndex.empty();
        assertNull(index.plateAt(SPAWN, 0, 0, 0));
        assertEquals(0, index.holoPoints(SPAWN).length);
        assertEquals(0, index.plateCount());
    }

    /** Premier essai de création permis tout de suite, sur l'horloge monotone (System.nanoTime peut être négatif). */
    @Test
    void premierEssaiDHologrammePermisToutDeSuite() {
        ParkourIndex<String> index = ParkourIndex.<String>builder().add("a", "a", p(SPAWN, 1, 1, 1), null, List.of()).build();
        ParkourIndex.HoloPoint<String> point = index.holoPoints(SPAWN)[0];
        assertTrue(System.nanoTime() - point.nextAttempt >= 0);
        point.nextAttempt = System.nanoTime() + 2_000_000_000L;
        assertTrue(System.nanoTime() - point.nextAttempt < 0);
    }

    @Test
    void lesPointsSontLesMemesPourToutLeMonde() {
        ParkourIndex<String> index = ParkourIndex.<String>builder().add("a", "a", p(SPAWN, 1, 1, 1), null, List.of()).build();
        assertSame(index.holoPoints(SPAWN), index.holoPoints(SPAWN));
    }

    /** Lecture simultanée pendant qu'un autre fil publie des instantanés (comme les fils de région et un rechargement). */
    @Test
    void lectureSimultaneeSansErreur() throws Exception {
        final class Holder {
            volatile ParkourIndex<String> index = ParkourIndex.empty();
        }
        Holder holder = new Holder();
        AtomicInteger bad = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < 7; t++) {
            futures.add(pool.submit(() -> {
                for (int i = 0; i < 200_000; i++) {
                    ParkourIndex<String> snapshot = holder.index;
                    ParkourIndex.Plate<String> plate = snapshot.plateAt(SPAWN, 5, 65, 5);
                    // un instantané est entier : vide, ou avec sa plaque ET ses trois hologrammes
                    boolean full = snapshot.holoPoints(SPAWN).length == 3;
                    if ((plate != null) != full) {
                        bad.incrementAndGet();
                    }
                }
            }));
        }
        futures.add(pool.submit(() -> {
            for (int i = 0; i < 20_000; i++) {
                holder.index = (i & 1) == 0
                    ? ParkourIndex.<String>builder().add("a", "a", p(SPAWN, 5, 65, 5), p(SPAWN, 9, 65, 5), List.of(p(SPAWN, 7, 65, 5))).build()
                    : ParkourIndex.empty();
            }
        }));
        for (Future<?> future : futures) {
            future.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        assertEquals(0, bad.get());
        assertTrue(holder.index != null);
    }
}
