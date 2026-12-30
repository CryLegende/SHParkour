package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.sHParkour.SHParkour;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Locale;

/** Les événements du mode infini : déplacements (parties et portails), téléportation, départ, protections pendant une partie. */
public final class EcouteursInfini implements Listener {

    private final SHParkour plugin;
    private final ManagerInfini manager;

    public EcouteursInfini(SHParkour plugin, ManagerInfini manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    /** Un déplacement lu à chaque pas : une recherche dans une table, et rien d'autre pour qui n'est pas en partie. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player joueur = event.getPlayer();
        PartieInfinie partie = manager.partie(joueur);
        Location vers = event.getTo();
        if (partie != null) {
            partie.bouge(event.getFrom(), vers);
            return;
        }
        if (!manager.aDesPortails()) {
            return;
        }
        Location de = event.getFrom();
        int x = vers.getBlockX();
        int y = vers.getBlockY();
        int z = vers.getBlockZ();
        if (de.getBlockX() == x && de.getBlockY() == y && de.getBlockZ() == z) {
            return;
        }
        ManagerInfini.Portail portail = manager.portailEn(vers.getWorld().getName(), x, y, z);
        if (portail != null) {
            manager.demarrer(joueur, portail.zone().isEmpty() ? null : portail.zone(), false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        PartieInfinie partie = manager.partie(event.getPlayer());
        if (partie != null && event.getTo() != null) {
            partie.teleporte(event.getFrom(), event.getTo());
        }
    }

    /** Un joueur porté (monture, siège posé sur la tête d'un autre joueur) se déplace sans effort : sa partie s'arrête. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        if (event.getEntity() instanceof Player joueur) {
            PartieInfinie partie = manager.partie(joueur);
            if (partie != null) {
                partie.terminer(PartieInfinie.Fin.PORTE);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PartieInfinie partie = manager.partie(event.getPlayer());
        if (partie != null) {
            partie.terminer(PartieInfinie.Fin.QUITTE);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        manager.securiser(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && event.getEntity() instanceof Player joueur && manager.joue(joueur)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFaim(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player joueur && manager.joue(joueur) && event.getFoodLevel() <= 6) {
            event.setCancelled(true);
            joueur.setFoodLevel(7);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPose(BlockPlaceEvent event) {
        if (manager.joue(event.getPlayer())) {
            event.setCancelled(true);
            prevenir(event.getPlayer(), "infini.bloc.pose");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCasse(BlockBreakEvent event) {
        if (manager.joue(event.getPlayer())) {
            event.setCancelled(true);
            prevenir(event.getPlayer(), "infini.bloc.casse");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSeau(PlayerBucketEmptyEvent event) {
        if (manager.joue(event.getPlayer())) {
            event.setCancelled(true);
            prevenir(event.getPlayer(), "infini.bloc.pose");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJet(PlayerDropItemEvent event) {
        if (manager.joue(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventaire(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player joueur && manager.joue(joueur)) {
            event.setCancelled(true);
        }
    }

    /** Pendant une partie, seules les commandes de config.yml (infini.commandes-autorisees) passent ; liste vide : toutes. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommande(PlayerCommandPreprocessEvent event) {
        Player joueur = event.getPlayer();
        if (!manager.joue(joueur) || joueur.hasPermission("shparkour.admin.bypass.commands")) {
            return;
        }
        var autorisees = manager.regles().commandesAutorisees();
        if (autorisees.isEmpty()) {
            return;
        }
        String commande = event.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (commande.contains(":")) {
            commande = commande.substring(commande.indexOf(':') + 1);
        }
        if (commande.equals("jumpsecret") || autorisees.contains(commande)) {
            return;
        }
        event.setCancelled(true);
        prevenir(joueur, "infini.commande-refusee");
    }

    private void prevenir(Player joueur, String cle) {
        String message = plugin.getConfigManager().getMessage(cle);
        if (!message.isBlank()) {
            joueur.sendMessage(message);
        }
    }
}
