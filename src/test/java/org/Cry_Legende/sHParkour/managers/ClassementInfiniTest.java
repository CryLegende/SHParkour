package org.Cry_Legende.sHParkour.managers;

import org.Cry_Legende.sHParkour.managers.PlayerDataManager.ClassementInfini;
import org.Cry_Legende.sHParkour.managers.PlayerDataManager.EntreeInfinie;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Le joueur nommé dans la barre du mode infini : le suivant à dépasser au classement, jamais le joueur lui-même. */
class ClassementInfiniTest {

    private static final UUID MOI = new UUID(0, 99);

    /** Classement dont les scores sont donnés du premier au dernier ; {@code moi} : la place du joueur (0 : pas classé). */
    private static ClassementInfini classement(int moi, int... scores) {
        List<EntreeInfinie> entrees = new ArrayList<>();
        Map<UUID, Integer> rangs = new HashMap<>();
        for (int i = 0; i < scores.length; i++) {
            UUID id = i + 1 == moi ? MOI : new UUID(0, i + 1);
            entrees.add(new EntreeInfinie(id, scores[i], 10, i));
            rangs.put(id, i + 1);
        }
        return new ClassementInfini(entrees, rangs);
    }

    private static int place(ClassementInfini classement, int score) {
        EntreeInfinie devant = classement.devant(MOI, score);
        return devant == null ? 0 : (int) devant.uuid().getLeastSignificantBits();
    }

    @Test
    void unNouveauJoueurRemonteLeClassement() {
        ClassementInfini c = classement(0, 50, 20, 20, 3);
        assertEquals(4, place(c, 1));
        assertEquals(4, place(c, 3)); // à égalité il n'est pas encore dépassé
        assertEquals(3, place(c, 4));
        assertEquals(3, place(c, 20));
        assertEquals(1, place(c, 21));
        assertEquals(1, place(c, 50));
        assertEquals(0, place(c, 51));
    }

    @Test
    void unJoueurClasseViseCeluiQuiEstDevantSonRecord() {
        ClassementInfini c = classement(3, 50, 30, 20, 10);
        assertEquals(2, place(c, 1)); // pas celui qui a 10, déjà derrière lui
        assertEquals(2, place(c, 20)); // ni lui-même
        assertEquals(2, place(c, 30));
        assertEquals(1, place(c, 31));
        assertEquals(0, place(c, 51));
    }

    @Test
    void lePremierNaPersonneDevant() {
        assertNull(classement(1, 50, 30).devant(MOI, 5));
        assertNull(ClassementInfini.VIDE.devant(MOI, 5));
    }
}
