package org.Cry_Legende.sHParkour.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Un temps affiché porte son unité, et un temps absent n'en a pas. */
class TimeUtilTest {

    private static String duree(long millis) {
        return TimeUtil.duree(millis, "—", "{s} s", "{m} min {s} s");
    }

    @Test
    void uneDureeSeLitAvecSonUnite() {
        assertEquals("—", duree(-1));
        assertEquals("0,00 s", duree(0));
        assertEquals("58,42 s", duree(58_429));
        assertEquals("59,99 s", duree(59_999));
        assertEquals("1 min 0,00 s", duree(60_000));
        assertEquals("1 min 2,45 s", duree(62_458));
        assertEquals("40 min 0,00 s", duree(2_400_000));
    }

    @Test
    void unTempsQuiResteSeLitEnSecondesEntieres() {
        assertEquals("0 s", TimeUtil.decompte(-5, "{s} s", "{m} min {s} s"));
        assertEquals("59 s", TimeUtil.decompte(59_999, "{s} s", "{m} min {s} s"));
        assertEquals("9 min 56 s", TimeUtil.decompte(596_400, "{s} s", "{m} min {s} s"));
    }
}
