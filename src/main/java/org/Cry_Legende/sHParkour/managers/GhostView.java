package org.Cry_Legende.sHParkour.managers;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.util.TriState;
import org.Cry_Legende.socle.Numeros;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Joueurs vus en transparence par un joueur précis, et par lui seul : chez ce joueur (le « spectateur »), les autres
 * (les « fantômes ») sont invisibles mais rangés avec lui dans une même équipe qui voit ses invisibles, et le jeu les
 * dessine en fantômes. Tout passe par des paquets propres à ce joueur : les autres joueurs du serveur continuent de les
 * voir normalement.
 * <p>
 * Chez le spectateur seulement : le drapeau « invisible » est ajouté aux métadonnées de chaque fantôme, leur équipement
 * (armure, objets en main) n'est pas montré, et l'équipe que leur donne le plugin de la liste des joueurs (TAB…) est
 * mise de côté puis rendue à la fin. Ni poussée ni pseudo vanilla ; le pseudo flottant (UnlimitedNameTags) reste.
 * <p>
 * Le spectateur lui-même reste visible pour tout le monde et voit sa main normalement.
 */
public final class GhostView {
    /** Métadonnées (26.3) : drapeaux de toute entité. */
    private static final int FLAGS = Numeros.DRAPEAUX;
    private static final byte INVISIBLE = 0x20;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAIN_HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.BOOTS,
            EquipmentSlot.LEGGINGS, EquipmentSlot.CHEST_PLATE, EquipmentSlot.HELMET};
    /** Paquet d'équipe sans informations (ajout ou retrait de membres, suppression). */
    private static final WrapperPlayServerTeams.ScoreBoardTeamInfo NO_INFO = null;

    private final String team;
    private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();
    /** Équipe de chaque pseudo d'après les paquets envoyés (celle de TAB en général) : rendue à la fin. */
    private final Map<String, String> teamOf = new ConcurrentHashMap<>();
    private PacketListenerCommon listener;
    private final Logger log;
    /** PacketEvents ne répond plus (version incompatible) : les joueurs transparents sont coupés, le parcours continue. */
    private volatile boolean off;

    /** Ce qu'un spectateur voit en fantômes. */
    private static final class Viewer {
        final String name;
        /** Numéro d'entité → pseudo des fantômes. */
        final Map<Integer, String> ghosts = new ConcurrentHashMap<>();
        /** Pseudos rangés dans l'équipe des fantômes chez ce client (le sien compris). */
        final Set<String> teamed = ConcurrentHashMap.newKeySet();

        Viewer(String name) {
            this.name = name;
        }
    }

    public GhostView(String team, Logger log) {
        this.team = team;
        this.log = log;
    }

    /**
     * Coupe les joueurs transparents à la première erreur de PacketEvents (mise à jour de Minecraft ou de PacketEvents) :
     * un message dans la console, et tout le reste du parcours (inventaire, temps, objets) continue de marcher.
     */
    private void couper(Throwable e) {
        if (!off) {
            off = true;
            log.warning("Joueurs transparents (objet toggle-players) désactivés, PacketEvents ne répond pas : " + e);
        }
        viewers.clear();
    }

    public void start() {
        if (off) {
            return;
        }
        try {
            if (listener == null) {
                listener = PacketEvents.getAPI().getEventManager().registerListener(new Filter());
            }
        } catch (Throwable e) {
            couper(e);
        }
    }

    /** Tout le monde se revoit, puis l'écoute des paquets s'arrête. Fil principal. */
    public void stop() {
        if (off) {
            return;
        }
        try {
            clear();
            if (listener != null) {
                PacketEvents.getAPI().getEventManager().unregisterListener(listener);
                listener = null;
            }
        } catch (Throwable e) {
            couper(e);
        }
    }

    public boolean sees(UUID viewer, int entityId) {
        Viewer state = viewers.get(viewer);
        return state != null && state.ghosts.containsKey(entityId);
    }

    public boolean watching(UUID viewer) {
        return viewers.containsKey(viewer);
    }

    /** Le spectateur voit ce joueur en fantôme. Fil principal. */
    public void add(Player viewer, Player ghost) {
        addAll(viewer, List.of(ghost));
    }

    /** Le spectateur voit ces joueurs en fantômes, en un seul paquet d'équipe. Fil principal. */
    public void addAll(Player viewer, Collection<? extends Player> targets) {
        if (off) {
            return;
        }
        try {
            ajouter(viewer, targets);
        } catch (Throwable e) {
            couper(e);
        }
    }

    private void ajouter(Player viewer, Collection<? extends Player> targets) {
        if (!viewer.isOnline()) {
            return;
        }
        Viewer state = viewers.computeIfAbsent(viewer.getUniqueId(), key -> new Viewer(viewer.getName()));
        List<Player> fresh = new ArrayList<>();
        for (Player ghost : targets) {
            if (ghost != viewer && ghost.isOnline() && state.ghosts.putIfAbsent(ghost.getEntityId(), ghost.getName()) == null) {
                fresh.add(ghost);
            }
        }
        if (fresh.isEmpty()) {
            return;
        }
        List<String> names = new ArrayList<>();
        boolean create = state.teamed.isEmpty();
        if (create) {
            state.teamed.add(state.name);
            names.add(state.name);
        }
        for (Player ghost : fresh) {
            if (state.teamed.add(ghost.getName())) {
                names.add(ghost.getName());
            }
        }
        if (create) {
            send(viewer, new WrapperPlayServerTeams(team, WrapperPlayServerTeams.TeamMode.CREATE, info(), names));
        } else if (!names.isEmpty()) {
            send(viewer, new WrapperPlayServerTeams(team, WrapperPlayServerTeams.TeamMode.ADD_ENTITIES, NO_INFO, names));
        }
        List<Equipment> empty = new ArrayList<>(SLOTS.length);
        for (EquipmentSlot slot : SLOTS) {
            empty.add(new Equipment(slot, ItemStack.EMPTY));
        }
        for (Player ghost : fresh) {
            int id = ghost.getEntityId();
            send(viewer, new WrapperPlayServerEntityMetadata(id, List.of(new EntityData<>(FLAGS, EntityDataTypes.BYTE, (byte) (flags(ghost) | INVISIBLE)))));
            send(viewer, new WrapperPlayServerEntityEquipment(id, empty));
        }
    }

    /** Le spectateur revoit ce joueur normalement (ghost peut être hors ligne : seul son pseudo sert). Fil principal. */
    public void remove(Player viewer, UUID viewerId, int ghostId, Player ghost) {
        Viewer state = viewers.get(viewerId);
        if (state == null) {
            return;
        }
        String name = state.ghosts.remove(ghostId);
        if (name == null) {
            return;
        }
        if (state.ghosts.isEmpty()) {
            viewers.remove(viewerId, state);
        }
        if (viewer == null || !viewer.isOnline()) {
            return;
        }
        if (state.ghosts.isEmpty()) {
            // L'équipe disparaît chez lui : chacun retrouve celle qu'il avait
            send(viewer, new WrapperPlayServerTeams(team, WrapperPlayServerTeams.TeamMode.REMOVE, NO_INFO, List.of()));
            giveBack(viewer, List.copyOf(state.teamed));
            state.teamed.clear();
        } else if (state.teamed.remove(name)) {
            send(viewer, new WrapperPlayServerTeams(team, WrapperPlayServerTeams.TeamMode.REMOVE_ENTITIES, NO_INFO, name));
            giveBack(viewer, List.of(name));
        }
        if (ghost != null && ghost.isOnline() && ghost.getEntityId() == ghostId) {
            send(viewer, new WrapperPlayServerEntityMetadata(ghostId, List.of(new EntityData<>(FLAGS, EntityDataTypes.BYTE, flags(ghost)))));
            send(viewer, new WrapperPlayServerEntityEquipment(ghostId, equipment(ghost)));
        }
    }

    /** Le spectateur revoit tout le monde normalement, en un seul paquet d'équipe. Fil principal. */
    public void release(Player viewer, UUID viewerId) {
        if (off) {
            return;
        }
        try {
            rendre(viewer, viewerId);
        } catch (Throwable e) {
            couper(e);
        }
    }

    private void rendre(Player viewer, UUID viewerId) {
        Viewer state = viewers.remove(viewerId);
        if (state == null || viewer == null || !viewer.isOnline()) {
            return;
        }
        send(viewer, new WrapperPlayServerTeams(team, WrapperPlayServerTeams.TeamMode.REMOVE, NO_INFO, List.of()));
        giveBack(viewer, List.copyOf(state.teamed));
        state.teamed.clear();
        Map<Integer, Player> online = new HashMap<>();
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            online.put(player.getEntityId(), player);
        }
        for (Integer id : state.ghosts.keySet()) {
            Player ghost = online.get(id);
            if (ghost != null) {
                send(viewer, new WrapperPlayServerEntityMetadata(id, List.of(new EntityData<>(FLAGS, EntityDataTypes.BYTE, flags(ghost)))));
                send(viewer, new WrapperPlayServerEntityEquipment(id, equipment(ghost)));
            }
        }
        state.ghosts.clear();
    }

    /** Fantômes de ce spectateur (numéros d'entité). */
    public Collection<Integer> ghostsOf(UUID viewer) {
        Viewer state = viewers.get(viewer);
        return state == null ? List.of() : List.copyOf(state.ghosts.keySet());
    }

    public Set<UUID> viewers() {
        return Set.copyOf(viewers.keySet());
    }

    /** Tout le monde revoit tout le monde. Fil principal. */
    public void clear() {
        for (UUID viewerId : viewers()) {
            Player viewer = org.bukkit.Bukkit.getPlayer(viewerId);
            rendre(viewer, viewerId);
        }
        viewers.clear();
    }

    /** Départ d'un joueur : il n'est plus spectateur, ni fantôme chez personne. Fil principal. */
    public void quit(Player player) {
        if (off) {
            return;
        }
        try {
            partir(player);
        } catch (Throwable e) {
            couper(e);
        }
    }

    private void partir(Player player) {
        Viewer own = viewers.remove(player.getUniqueId());
        if (own != null) {
            own.ghosts.clear();
        }
        int id = player.getEntityId();
        for (UUID viewerId : viewers()) {
            Viewer state = viewers.get(viewerId);
            if (state != null && state.ghosts.containsKey(id)) {
                remove(org.bukkit.Bukkit.getPlayer(viewerId), viewerId, id, null);
            }
        }
    }

    private void giveBack(Player viewer, List<String> names) {
        Map<String, List<String>> byTeam = new HashMap<>();
        for (String name : names) {
            String previous = teamOf.get(name);
            if (previous != null) {
                byTeam.computeIfAbsent(previous, key -> new ArrayList<>()).add(name);
            }
        }
        for (Map.Entry<String, List<String>> entry : byTeam.entrySet()) {
            send(viewer, new WrapperPlayServerTeams(entry.getKey(), WrapperPlayServerTeams.TeamMode.ADD_ENTITIES,
                    NO_INFO, entry.getValue()));
        }
    }

    private static WrapperPlayServerTeams.ScoreBoardTeamInfo info() {
        return new WrapperPlayServerTeams.ScoreBoardTeamInfo(Component.empty(), Component.empty(), Component.empty(),
                WrapperPlayServerTeams.NameTagVisibility.NEVER, WrapperPlayServerTeams.CollisionRule.NEVER,
                NamedTextColor.WHITE, WrapperPlayServerTeams.OptionData.FRIENDLY_CAN_SEE_INVISIBLE);
    }

    /** Drapeaux de l'entité tels que le serveur les envoie (feu, accroupi, sprint, nage, invisible, contour, élytres). */
    private static byte flags(Player player) {
        int flags = 0;
        if (player.getFireTicks() > 0 || player.getVisualFire() == TriState.TRUE) {
            flags |= 0x01;
        }
        if (player.isSneaking()) {
            flags |= 0x02;
        }
        if (player.isSprinting()) {
            flags |= 0x08;
        }
        if (player.isSwimming()) {
            flags |= 0x10;
        }
        if (player.isInvisible() || player.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            flags |= INVISIBLE;
        }
        if (player.isGlowing() || player.hasPotionEffect(PotionEffectType.GLOWING)) {
            flags |= 0x40;
        }
        if (player.isGliding()) {
            flags |= 0x80;
        }
        return (byte) flags;
    }

    private static List<Equipment> equipment(Player player) {
        EntityEquipment equipment = player.getEquipment();
        List<Equipment> list = new ArrayList<>(SLOTS.length);
        list.add(new Equipment(EquipmentSlot.MAIN_HAND, SpigotConversionUtil.fromBukkitItemStack(equipment.getItemInMainHand())));
        list.add(new Equipment(EquipmentSlot.OFF_HAND, SpigotConversionUtil.fromBukkitItemStack(equipment.getItemInOffHand())));
        list.add(new Equipment(EquipmentSlot.BOOTS, item(equipment.getBoots())));
        list.add(new Equipment(EquipmentSlot.LEGGINGS, item(equipment.getLeggings())));
        list.add(new Equipment(EquipmentSlot.CHEST_PLATE, item(equipment.getChestplate())));
        list.add(new Equipment(EquipmentSlot.HELMET, item(equipment.getHelmet())));
        return list;
    }

    private static ItemStack item(org.bukkit.inventory.ItemStack stack) {
        return stack == null ? ItemStack.EMPTY : SpigotConversionUtil.fromBukkitItemStack(stack);
    }

    private static void send(Player viewer, PacketWrapper<?> packet) {
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(viewer, packet);
        } catch (RuntimeException ignored) {
            // joueur en cours de déconnexion
        }
    }

    /** Paquets envoyés : équipes suivies pour tous ; métadonnées, équipement et équipes ajustés chez les spectateurs. */
    private final class Filter extends PacketListenerAbstract {
        Filter() {
            super(PacketListenerPriority.HIGH);
        }

        @Override
        public void onPacketSend(PacketSendEvent event) {
            PacketTypeCommon type = event.getPacketType();
            if (type == PacketType.Play.Server.TEAMS) {
                teams(event);
                return;
            }
            if (viewers.isEmpty() || event.getUser() == null || event.getUser().getUUID() == null) {
                return;
            }
            Viewer state = viewers.get(event.getUser().getUUID());
            if (state == null) {
                return;
            }
            if (type == PacketType.Play.Server.ENTITY_METADATA) {
                metadata(event, state);
            } else if (type == PacketType.Play.Server.ENTITY_EQUIPMENT) {
                WrapperPlayServerEntityEquipment packet = new WrapperPlayServerEntityEquipment(event);
                if (state.ghosts.containsKey(packet.getEntityId())) {
                    List<Equipment> empty = new ArrayList<>();
                    for (Equipment equipment : packet.getEquipment()) {
                        empty.add(new Equipment(equipment.getSlot(), ItemStack.EMPTY));
                    }
                    packet.setEquipment(empty);
                    event.markForReEncode(true);
                }
            }
        }

        private void metadata(PacketSendEvent event, Viewer state) {
            WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(event);
            if (!state.ghosts.containsKey(packet.getEntityId())) {
                return;
            }
            for (EntityData<?> data : packet.getEntityMetadata()) {
                if (data.getIndex() == FLAGS && data.getValue() instanceof Byte flags) {
                    @SuppressWarnings("unchecked") EntityData<Byte> bytes = (EntityData<Byte>) data;
                    bytes.setValue((byte) (flags | INVISIBLE));
                    event.markForReEncode(true);
                }
            }
        }

        /** Suit l'équipe de chaque pseudo ; chez un spectateur, ceux qui sont dans l'équipe des fantômes y restent. */
        private void teams(PacketSendEvent event) {
            WrapperPlayServerTeams packet = new WrapperPlayServerTeams(event);
            String name = packet.getTeamName();
            if (team.equals(name)) {
                return;
            }
            WrapperPlayServerTeams.TeamMode mode = packet.getTeamMode();
            if (mode == WrapperPlayServerTeams.TeamMode.REMOVE) {
                teamOf.values().removeIf(name::equals);
                return;
            }
            if (mode != WrapperPlayServerTeams.TeamMode.CREATE && mode != WrapperPlayServerTeams.TeamMode.ADD_ENTITIES
                    && mode != WrapperPlayServerTeams.TeamMode.REMOVE_ENTITIES) {
                return;
            }
            Collection<String> players = packet.getPlayers();
            if (players == null || players.isEmpty()) {
                return;
            }
            for (String entry : players) {
                if (mode == WrapperPlayServerTeams.TeamMode.REMOVE_ENTITIES) {
                    teamOf.remove(entry, name);
                } else {
                    teamOf.put(entry, name);
                }
            }
            Viewer state = event.getUser() == null || event.getUser().getUUID() == null ? null : viewers.get(event.getUser().getUUID());
            if (state == null || state.teamed.isEmpty()) {
                return;
            }
            List<String> kept = new ArrayList<>(players);
            if (!kept.removeIf(state.teamed::contains)) {
                return;
            }
            if (kept.isEmpty() && mode != WrapperPlayServerTeams.TeamMode.CREATE) {
                event.setCancelled(true);
                return;
            }
            packet.setPlayers(kept);
            event.markForReEncode(true);
        }
    }
}
