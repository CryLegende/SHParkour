package org.Cry_Legende.sHParkour.infini;

/** Position d'un bloc du monde (coordonnées entières). */
public record Bloc(int x, int y, int z) {

    /** Les trois coordonnées en un seul nombre (x et z sur 26 bits, y sur 12) : clé d'une table. */
    public long cle() {
        return cle(x, y, z);
    }

    public static long cle(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFFL);
    }

    public Bloc decale(int dx, int dy, int dz) {
        return new Bloc(x + dx, y + dy, z + dz);
    }

    public double distance(Bloc autre) {
        double dx = x - autre.x;
        double dy = y - autre.y;
        double dz = z - autre.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
