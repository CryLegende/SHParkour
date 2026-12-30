package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.sHParkour.utils.LocationUtil;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Une zone du mode infini : le volume de monde où les blocs d'un joueur apparaissent, le point où il revient quand la partie
 * se termine, la difficulté et le nombre de joueurs maximal. Valeur figée : modifier une zone en crée une nouvelle.
 */
public final class Zone {

    private final String nom;
    private final String monde;
    private final int xMin, yMin, zMin, xMax, yMax, zMax;
    private final String chute;
    private final Difficulte difficulte;
    private final int maxJoueurs;

    public Zone(String nom, String monde, Bloc coin1, Bloc coin2, String chute, Difficulte difficulte, int maxJoueurs) {
        this.nom = nom.toLowerCase(Locale.ROOT);
        this.monde = monde;
        this.xMin = Math.min(coin1.x(), coin2.x());
        this.yMin = Math.min(coin1.y(), coin2.y());
        this.zMin = Math.min(coin1.z(), coin2.z());
        this.xMax = Math.max(coin1.x(), coin2.x());
        this.yMax = Math.max(coin1.y(), coin2.y());
        this.zMax = Math.max(coin1.z(), coin2.z());
        this.chute = chute;
        this.difficulte = difficulte;
        this.maxJoueurs = maxJoueurs;
    }

    public String nom() {
        return nom;
    }

    public String monde() {
        return monde;
    }

    public Bloc coin1() {
        return new Bloc(xMin, yMin, zMin);
    }

    public Bloc coin2() {
        return new Bloc(xMax, yMax, zMax);
    }

    /** Point de retour sérialisé (monde;x;y;z;yaw;pitch), ou {@code null}. */
    public String chute() {
        return chute;
    }

    public Difficulte difficulte() {
        return difficulte;
    }

    /** Nombre de joueurs maximal ; négatif ou 0 : pas de limite. */
    public int maxJoueurs() {
        return maxJoueurs;
    }

    public boolean illimitee() {
        return maxJoueurs <= 0;
    }

    public Zone avecCoin(boolean premier, Bloc bloc) {
        return premier ? new Zone(nom, monde, bloc, coin2(), chute, difficulte, maxJoueurs)
            : new Zone(nom, monde, coin1(), bloc, chute, difficulte, maxJoueurs);
    }

    public Zone avecChute(String chute) {
        return new Zone(nom, monde, coin1(), coin2(), chute, difficulte, maxJoueurs);
    }

    public Zone avecDifficulte(Difficulte difficulte) {
        return new Zone(nom, monde, coin1(), coin2(), chute, difficulte, maxJoueurs);
    }

    public Zone avecMax(int max) {
        return new Zone(nom, monde, coin1(), coin2(), chute, difficulte, max);
    }

    public boolean contient(Bloc b) {
        return contient(b.x(), b.y(), b.z());
    }

    public boolean contient(int x, int y, int z) {
        return x >= xMin && x <= xMax && y >= yMin && y <= yMax && z >= zMin && z <= zMax;
    }

    /** Distance du bloc à la paroi la plus proche (la plus petite des six distances aux plans de la zone). */
    public double distanceParoi(Bloc b) {
        double d = Math.abs(xMax - b.x());
        d = Math.min(d, Math.abs(b.x() - xMin));
        d = Math.min(d, Math.abs(yMax - b.y()));
        d = Math.min(d, Math.abs(b.y() - yMin));
        d = Math.min(d, Math.abs(zMax - b.z()));
        return Math.min(d, Math.abs(b.z() - zMin));
    }

    /** Vrai si l'autre zone couvre exactement le même volume du même monde. */
    public boolean memeLieu(Zone autre) {
        return monde.equals(autre.monde) && coin1().equals(autre.coin1()) && coin2().equals(autre.coin2());
    }

    /** Le plus petit des trois côtés de la zone, en blocs. */
    public int plusPetitCote() {
        return Math.min(Math.min(xMax - xMin, yMax - yMin), zMax - zMin) + 1;
    }

    /** Position de départ tirée au hasard dans la zone. */
    public Bloc auHasard(java.util.Random hasard) {
        return auHasard(hasard, 0);
    }

    /** La même, à {@code marge} blocs au moins de chaque paroi (la marge doit tenir deux fois dans le plus petit côté). */
    public Bloc auHasard(java.util.Random hasard, int marge) {
        return new Bloc(entre(hasard, xMin + marge, xMax - marge), entre(hasard, yMin + marge, yMax - marge),
            entre(hasard, zMin + marge, zMax - marge));
    }

    private static int entre(java.util.Random hasard, int min, int max) {
        return min == max ? min : min + hasard.nextInt(max - min + 1);
    }

    /** Les morceaux de monde (coordonnées de chunk) que la zone couvre, pour les charger avant de commencer. */
    public List<int[]> chunks() {
        List<int[]> liste = new ArrayList<>();
        for (int cx = xMin >> 4; cx <= xMax >> 4; cx++) {
            for (int cz = zMin >> 4; cz <= zMax >> 4; cz++) {
                liste.add(new int[]{cx, cz});
            }
        }
        return liste;
    }

    /** Point de retour du joueur, au centre du bloc (comme la position de chute d'origine), ou {@code null} sans point ou sans monde. */
    public Location emplacementChute() {
        Location base = LocationUtil.deserialize(chute);
        if (base == null || base.getWorld() == null) {
            return null;
        }
        return new Location(base.getWorld(), base.getBlockX() + 0.5, base.getBlockY() + 0.5, base.getBlockZ() + 0.5,
            base.getYaw(), base.getPitch());
    }
}
