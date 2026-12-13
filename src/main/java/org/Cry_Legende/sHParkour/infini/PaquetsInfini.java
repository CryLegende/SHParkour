package org.Cry_Legende.sHParkour.infini;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;

import java.util.UUID;
import java.util.logging.Logger;

/**
 * Garde les blocs d'un joueur en mode infini devant ce que le serveur lui envoie. Le serveur ne les connaît pas (il y a de l'air à
 * leur place) : tout paquet de correction qui les vise (un clic sur le bloc, un bloc posé à côté, la mise à jour d'un autre plugin)
 * les effacerait chez le joueur, qui tomberait. Pour ce joueur seulement, un changement de bloc sur une de ses positions est
 * réécrit à l'envoi avec son bloc, et un morceau de monde envoyé fait renvoyer ses blocs au tick suivant.
 */
public final class PaquetsInfini extends PacketListenerAbstract {

    private final ManagerInfini manager;
    private final Logger log;
    private static final int ERREURS_MAX = 20;

    private final java.util.concurrent.atomic.AtomicInteger erreurs = new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean coupe;

    public PaquetsInfini(ManagerInfini manager, Logger log) {
        super(PacketListenerPriority.NORMAL);
        this.manager = manager;
        this.log = log;
    }

    /**
     * Un clic de casse ou de pose, ou un objet utilisé : le client du joueur a pu retirer un de ses blocs de son côté en attendant la
     * réponse du serveur (casse terminée, bloc posé contre lui). Ses blocs lui sont renvoyés dès que le serveur a répondu.
     */
    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (coupe || manager.aucunePartie()) {
            return;
        }
        PacketTypeCommon type = event.getPacketType();
        if (type != PacketType.Play.Client.PLAYER_DIGGING && type != PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT
            && type != PacketType.Play.Client.USE_ITEM) {
            return;
        }
        UUID uuid = event.getUser() == null ? null : event.getUser().getUUID();
        PartieInfinie partie = uuid == null ? null : manager.partie(uuid);
        if (partie != null) {
            partie.renvoyerBientot();
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (coupe || manager.aucunePartie()) {
            return;
        }
        PacketTypeCommon type = event.getPacketType();
        boolean unBloc = type == PacketType.Play.Server.BLOCK_CHANGE;
        boolean plusieurs = type == PacketType.Play.Server.MULTI_BLOCK_CHANGE;
        boolean morceau = type == PacketType.Play.Server.CHUNK_DATA;
        if (!unBloc && !plusieurs && !morceau) {
            return;
        }
        try {
            UUID uuid = event.getUser() == null ? null : event.getUser().getUUID();
            PartieInfinie partie = uuid == null ? null : manager.partie(uuid);
            if (partie == null || !partie.enCours()) {
                return;
            }
            if (morceau) {
                partie.renvoyerBientot();
            } else if (unBloc) {
                WrapperPlayServerBlockChange w = new WrapperPlayServerBlockChange(event);
                Vector3i p = w.getBlockPosition();
                Integer vu = partie.etatVu(Bloc.cle(p.getX(), p.getY(), p.getZ()));
                if (vu != null && w.getBlockId() != vu) {
                    w.setBlockID(vu);
                    event.markForReEncode(true);
                }
            } else {
                WrapperPlayServerMultiBlockChange w = new WrapperPlayServerMultiBlockChange(event);
                boolean change = false;
                for (WrapperPlayServerMultiBlockChange.EncodedBlock b : w.getBlocks()) {
                    Integer vu = partie.etatVu(Bloc.cle(b.getX(), b.getY(), b.getZ()));
                    if (vu != null && b.getBlockId() != vu) {
                        b.setBlockId(vu);
                        change = true;
                    }
                }
                if (change) {
                    event.markForReEncode(true);
                }
            }
        } catch (Throwable e) {
            // Un paquet qu'on ne sait pas lire est laissé tel quel. Si PacketEvents ne comprend plus ces paquets (mise à jour de
            // Minecraft), la réécriture s'arrête après quelques erreurs : le renvoi des blocs toutes les deux secondes reste.
            int n = erreurs.incrementAndGet();
            if (n == 1) {
                log.warning("Mode infini : paquet de blocs illisible (" + e + ").");
            }
            if (n >= ERREURS_MAX) {
                coupe = true;
                log.warning("Mode infini : lecture des paquets de blocs coupée après " + n + " erreurs, les blocs sont seulement renvoyés toutes les deux secondes.");
            }
        }
    }
}
