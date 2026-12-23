package org.Cry_Legende.sHParkour.objects;

import org.Cry_Legende.sHParkour.utils.TimeUtil;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PassageCheckpointTest {

    private static final PassageCheckpoint.Textes TEXTES = new PassageCheckpoint.Textes(" {temps}", " {temps} (-{ecart})", " {temps} (+{ecart})");

    private static String suite(long time, List<Long> record, int index, int checkpoints) {
        return PassageCheckpoint.suite(time, record, index, checkpoints, ms -> TimeUtil.duree(ms, "aucun", "{s} s", "{m} min {s} s"), TEXTES);
    }

    @Test
    void avanceEtRetardSurLeRecord() {
        assertEquals(" 12,35 s (-0,85 s)", suite(12_350, List.of(6_000L, 13_200L), 1, 2));
        assertEquals(" 7,10 s (+1,10 s)", suite(7_100, List.of(6_000L, 13_200L), 0, 2));
        assertEquals(" 1 min 5,00 s (+5,00 s)", suite(65_000, List.of(60_000L), 0, 1));
    }

    @Test
    void sansRecordOuRecordSansPassages() {
        assertEquals(" 12,35 s", suite(12_350, List.of(), 0, 2));
    }

    @Test
    void recordFaitAvecUnAutreNombreDeCheckpoints() {
        assertEquals(" 12,35 s", suite(12_350, List.of(6_000L), 0, 2));
        assertEquals(" 12,35 s", suite(12_350, List.of(6_000L, 9_000L, 15_000L), 1, 2));
    }
}
