package org.Cry_Legende.sHParkour.infini;

import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.managers.ConfigManager;
import org.Cry_Legende.sHParkour.managers.PlayerDataManager;
import org.Cry_Legende.sHParkour.utils.LocationUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Commandes du mode infini : {@code /jumpsecret} pour les joueurs (commencer, arrêter, classement, qui joue) et
 * {@code /parkour endless} pour le staff (zones, portails, forcer ou arrêter une partie, retirer un score).
 */
public final class CommandesInfini implements CommandExecutor, TabCompleter {

    private final SHParkour plugin;
    private final ManagerInfini manager;

    public CommandesInfini(SHParkour plugin, ManagerInfini manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    private ConfigManager messages() {
        return plugin.getConfigManager();
    }

    private void dire(CommandSender qui, String cle, String... remplacements) {
        String texte = messages().getMessage(cle);
        for (int i = 0; i + 1 < remplacements.length; i += 2) {
            texte = texte.replace(remplacements[i], remplacements[i + 1]);
        }
        qui.sendMessage(texte);
    }

    // ------------------------------------------------------------------ /jumpsecret

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        String sous = args.length == 0 ? "start" : args[0].toLowerCase(Locale.ROOT);
        switch (sous) {
            case "start", "commencer" -> {
                if (!(sender instanceof Player joueur)) {
                    dire(sender, "player-only");
                    return true;
                }
                if (!joueur.hasPermission("shparkour.endless")) {
                    dire(sender, "no-permission");
                    return true;
                }
                manager.demarrer(joueur, null);
            }
            case "quitter", "stop", "arreter" -> {
                if (!(sender instanceof Player joueur)) {
                    dire(sender, "player-only");
                    return true;
                }
                PartieInfinie partie = manager.partie(joueur);
                if (partie == null) {
                    dire(sender, "infini.pas-en-partie");
                } else {
                    partie.terminer(PartieInfinie.Fin.ARRET);
                }
            }
            case "top", "classement" -> afficherTop(sender, args.length > 1 ? args[1] : null, 1, manager.regles().topAffiches(), false);
            case "liste", "list" -> afficherListe(sender);
            default -> dire(sender, "infini.usage");
        }
        return true;
    }

    private void afficherListe(CommandSender sender) {
        List<PartieInfinie> parties = new ArrayList<>(manager.parties());
        if (parties.isEmpty()) {
            dire(sender, "infini.liste-vide");
            return;
        }
        dire(sender, "infini.liste-entete");
        for (PartieInfinie p : parties) {
            dire(sender, "infini.liste-ligne", "{joueur}", p.joueur().getName(), "{score}", String.valueOf(p.score()), "{zone}", p.zone().nom());
        }
    }

    /** Classement d'une zone (ou de toutes), {@code page} de {@code taille} lignes. */
    private void afficherTop(CommandSender sender, String nomZone, int page, int taille, boolean staff) {
        Zone zone = null;
        if (nomZone != null) {
            zone = manager.zone(nomZone);
            if (zone == null) {
                dire(sender, "infini.zone-inconnue", "{zone}", nomZone);
                return;
            }
        }
        PlayerDataManager data = plugin.getPlayerDataManager();
        var entrees = data.getClassementInfini(zone == null ? null : zone.nom()).entries();
        if (entrees.isEmpty()) {
            dire(sender, "infini.top-vide");
            return;
        }
        int pages = (entrees.size() + taille - 1) / taille;
        page = Math.max(1, Math.min(pages, page));
        dire(sender, staff ? "infini.top-entete-page" : "infini.top-entete", "{zone}", zone == null ? "" : zone.nom(),
            "{page}", String.valueOf(page), "{pages}", String.valueOf(pages), "{nombre}", String.valueOf(entrees.size()));
        for (int i = (page - 1) * taille; i < Math.min(entrees.size(), page * taille); i++) {
            var e = entrees.get(i);
            String nom = data.getName(e.uuid());
            dire(sender, "infini.top-ligne", "{rang}", String.valueOf(i + 1), "{joueur}", nom == null ? e.uuid().toString() : nom,
                "{score}", String.valueOf(e.score()));
        }
    }

    // ------------------------------------------------------------------ /parkour endless

    /** Les sous-commandes de /parkour endless et leur permission (shparkour.admin.endless.<sous-commande> ; « list » demande « top »). */
    private static final java.util.Map<String, String> DROITS = java.util.Map.of("zone", "zone", "portal", "portal", "start", "start",
        "stop", "stop", "reset", "reset", "top", "top", "list", "top");

    /** Vrai si l'expéditeur peut utiliser au moins une sous-commande de /parkour endless. */
    public static boolean peutAdministrer(CommandSender sender) {
        if (sender.hasPermission("shparkour.admin.endless")) {
            return true;
        }
        for (String sous : DROITS.values()) {
            if (sender.hasPermission("shparkour.admin.endless." + sous)) {
                return true;
            }
        }
        return false;
    }

    /** {@code args} : ce qui suit « endless ». */
    public void admin(CommandSender sender, String[] args) {
        if (!peutAdministrer(sender)) {
            dire(sender, "no-permission");
            return;
        }
        if (args.length == 0) {
            dire(sender, "infini.admin.usage");
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "zone" -> adminZone(sender, args);
            case "portal" -> adminPortail(sender, args);
            case "start" -> adminDemarrer(sender, args);
            case "stop" -> adminArreter(sender, args);
            case "reset" -> adminReset(sender, args);
            case "top" -> adminTop(sender, args);
            case "list" -> {
                if (!droit(sender, "top")) {
                    return;
                }
                if (args.length == 1) {
                    afficherListe(sender);
                    for (PartieInfinie p : manager.parties()) {
                        dire(sender, "infini.admin.partie-blocs", "{joueur}", p.joueur().getName(), "{blocs}",
                            p.visibles().stream().map(b -> b.x() + " " + b.y() + " " + b.z()).collect(Collectors.joining(" ; ")));
                    }
                    afficherZones(sender);
                } else {
                    dire(sender, "infini.admin.usage");
                }
            }
            default -> dire(sender, "infini.admin.usage");
        }
    }

    private boolean droit(CommandSender sender, String sous) {
        if (sender.hasPermission("shparkour.admin.endless." + sous)) {
            return true;
        }
        dire(sender, "no-permission");
        return false;
    }

    private void afficherZones(CommandSender sender) {
        if (manager.zones().isEmpty()) {
            dire(sender, "infini.admin.aucune-zone");
        }
        for (Zone z : manager.zones()) {
            dire(sender, "infini.admin.zone-ligne", "{zone}", z.nom(), "{monde}", z.monde(), "{difficulte}", z.difficulte().nom(),
                "{joueurs}", String.valueOf(manager.joueursDans(z)), "{max}", z.illimitee() ? "∞" : String.valueOf(z.maxJoueurs()));
        }
        for (ManagerInfini.Portail p : manager.portails()) {
            dire(sender, "infini.admin.portail-ligne", "{portail}", p.nom(), "{monde}", p.monde(),
                "{position}", p.position().x() + ", " + p.position().y() + ", " + p.position().z(),
                "{zone}", p.zone().isEmpty() ? "-" : p.zone());
        }
    }

    private void adminZone(CommandSender sender, String[] args) {
        if (!droit(sender, "zone")) {
            return;
        }
        if (args.length < 3) {
            dire(sender, "infini.admin.usage-zone");
            return;
        }
        String nom = args[1].toLowerCase(Locale.ROOT);
        String action = args[2].toLowerCase(Locale.ROOT);
        Zone zone = manager.zone(nom);
        if (action.equals("create")) {
            if (!(sender instanceof Player joueur)) {
                dire(sender, "player-only");
                return;
            }
            if (!ConfigManager.isValidName(nom)) {
                dire(sender, "name-invalid");
                return;
            }
            if (zone != null) {
                dire(sender, "infini.admin.zone-existe", "{zone}", nom);
                return;
            }
            Location l = joueur.getLocation();
            Bloc ici = new Bloc(l.getBlockX(), l.getBlockY(), l.getBlockZ());
            manager.definirZone(new Zone(nom, l.getWorld().getName(), ici, ici, LocationUtil.serialize(l), Difficulte.PROGRESSIVE, 0));
            dire(sender, "infini.admin.zone-creee", "{zone}", nom);
            return;
        }
        if (zone == null) {
            dire(sender, "infini.zone-inconnue", "{zone}", nom);
            return;
        }
        switch (action) {
            case "pos1", "pos2" -> {
                if (!(sender instanceof Player joueur)) {
                    dire(sender, "player-only");
                    return;
                }
                Location l = joueur.getLocation();
                if (!l.getWorld().getName().equals(zone.monde())) {
                    manager.definirZone(new Zone(nom, l.getWorld().getName(), new Bloc(l.getBlockX(), l.getBlockY(), l.getBlockZ()),
                        new Bloc(l.getBlockX(), l.getBlockY(), l.getBlockZ()), zone.chute(), zone.difficulte(), zone.maxJoueurs()));
                } else {
                    manager.definirZone(zone.avecCoin(action.equals("pos1"), new Bloc(l.getBlockX(), l.getBlockY(), l.getBlockZ())));
                }
                dire(sender, "infini.admin.coin-defini", "{zone}", nom, "{coin}", action);
            }
            case "fall" -> {
                if (!(sender instanceof Player joueur)) {
                    dire(sender, "player-only");
                    return;
                }
                manager.definirZone(zone.avecChute(LocationUtil.serialize(joueur.getLocation())));
                dire(sender, "infini.admin.chute-definie", "{zone}", nom);
            }
            case "difficulty" -> {
                Difficulte d = args.length > 3 ? Difficulte.lire(args[3]) : null;
                if (d == null) {
                    dire(sender, "infini.admin.usage-difficulte");
                    return;
                }
                manager.definirZone(zone.avecDifficulte(d));
                dire(sender, "infini.admin.difficulte-definie", "{zone}", nom, "{difficulte}", d.nom());
            }
            case "max" -> {
                int max;
                try {
                    max = args.length > 3 ? Integer.parseInt(args[3]) : -1;
                } catch (NumberFormatException e) {
                    max = -1;
                }
                if (max < 0) {
                    dire(sender, "infini.admin.usage-max");
                    return;
                }
                manager.definirZone(zone.avecMax(max));
                dire(sender, "infini.admin.max-defini", "{zone}", nom, "{max}", max == 0 ? "∞" : String.valueOf(max));
            }
            case "remove" -> {
                manager.supprimerZone(nom);
                dire(sender, "infini.admin.zone-supprimee", "{zone}", nom);
            }
            case "info" -> {
                Bloc a = zone.coin1();
                Bloc b = zone.coin2();
                dire(sender, "infini.admin.zone-info", "{zone}", nom, "{monde}", zone.monde(),
                    "{coin1}", a.x() + ", " + a.y() + ", " + a.z(), "{coin2}", b.x() + ", " + b.y() + ", " + b.z(),
                    "{difficulte}", zone.difficulte().nom(), "{max}", zone.illimitee() ? "∞" : String.valueOf(zone.maxJoueurs()),
                    "{chute}", zone.chute() == null ? "-" : zone.chute());
            }
            default -> dire(sender, "infini.admin.usage-zone");
        }
    }

    private void adminPortail(CommandSender sender, String[] args) {
        if (!droit(sender, "portal")) {
            return;
        }
        if (args.length < 3) {
            dire(sender, "infini.admin.usage-portail");
            return;
        }
        String nom = args[1].toLowerCase(Locale.ROOT);
        switch (args[2].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (!(sender instanceof Player joueur)) {
                    dire(sender, "player-only");
                    return;
                }
                if (!ConfigManager.isValidName(nom)) {
                    dire(sender, "name-invalid");
                    return;
                }
                String zone = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
                if (!zone.isEmpty() && manager.zone(zone) == null) {
                    dire(sender, "infini.zone-inconnue", "{zone}", zone);
                    return;
                }
                Location l = joueur.getLocation();
                manager.definirPortail(new ManagerInfini.Portail(nom, l.getWorld().getName(),
                    new Bloc(l.getBlockX(), l.getBlockY(), l.getBlockZ()), zone));
                dire(sender, "infini.admin.portail-cree", "{portail}", nom);
            }
            case "remove" -> dire(sender, manager.supprimerPortail(nom) ? "infini.admin.portail-supprime" : "infini.admin.portail-inconnu", "{portail}", nom);
            default -> dire(sender, "infini.admin.usage-portail");
        }
    }

    private void adminDemarrer(CommandSender sender, String[] args) {
        if (!droit(sender, "start")) {
            return;
        }
        if (args.length < 2) {
            dire(sender, "infini.admin.usage-start");
            return;
        }
        Player cible = Bukkit.getPlayerExact(args[1]);
        if (cible == null) {
            dire(sender, "infini.admin.joueur-absent", "{joueur}", args[1]);
            return;
        }
        String zone = args.length > 2 ? args[2] : null;
        if (zone != null && manager.zone(zone) == null) {
            dire(sender, "infini.zone-inconnue", "{zone}", zone);
            return;
        }
        // Le départ se fait sur le fil du joueur
        cible.getScheduler().run(plugin, t -> manager.demarrer(cible, zone), null);
        dire(sender, "infini.admin.demarre", "{joueur}", cible.getName());
    }

    private void adminArreter(CommandSender sender, String[] args) {
        if (!droit(sender, "stop")) {
            return;
        }
        if (args.length < 2) {
            dire(sender, "infini.admin.usage-stop");
            return;
        }
        Player cible = Bukkit.getPlayerExact(args[1]);
        PartieInfinie partie = cible == null ? null : manager.partie(cible);
        if (partie == null) {
            dire(sender, "infini.admin.pas-en-partie", "{joueur}", args[1]);
            return;
        }
        cible.getScheduler().run(plugin, t -> partie.terminer(PartieInfinie.Fin.ARRET), null);
        dire(sender, "infini.admin.arrete", "{joueur}", cible.getName());
    }

    private void adminReset(CommandSender sender, String[] args) {
        if (!droit(sender, "reset")) {
            return;
        }
        if (args.length < 2) {
            dire(sender, "infini.admin.usage-reset");
            return;
        }
        PlayerDataManager data = plugin.getPlayerDataManager();
        UUID cible = trouver(args[1]);
        String zone = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : null;
        if (zone != null && manager.zone(zone) == null) {
            dire(sender, "infini.zone-inconnue", "{zone}", zone);
            return;
        }
        if (cible == null) {
            dire(sender, "infini.admin.joueur-inconnu", "{joueur}", args[1]);
            return;
        }
        String nom = java.util.Objects.requireNonNullElse(data.getName(cible), args[1]);
        int avant = data.getInfiniBest(cible, zone);
        if (data.resetInfini(cible, zone)) {
            data.savePlayerDataAsync();
            plugin.getLogger().info(sender.getName() + " a retire le score de " + nom + " (" + cible + ") du mode infini"
                + (zone == null ? "" : ", zone " + zone) + " : " + avant);
            dire(sender, "infini.admin.reset", "{joueur}", nom, "{score}", String.valueOf(avant));
        } else {
            dire(sender, "infini.admin.pas-de-score", "{joueur}", nom);
        }
    }

    private UUID trouver(String saisie) {
        try {
            return UUID.fromString(saisie);
        } catch (IllegalArgumentException ignore) {
            // pas un UUID : un pseudo
        }
        UUID connu = plugin.getPlayerDataManager().findPlayerInfini(saisie);
        if (connu != null) {
            return connu;
        }
        Player en_ligne = Bukkit.getPlayerExact(saisie);
        return en_ligne == null ? null : en_ligne.getUniqueId();
    }

    private void adminTop(CommandSender sender, String[] args) {
        if (!droit(sender, "top")) {
            return;
        }
        String zone = null;
        int page = 1;
        for (int i = 1; i < args.length; i++) {
            try {
                page = Integer.parseInt(args[i]);
            } catch (NumberFormatException e) {
                zone = args[i];
            }
        }
        afficherTop(sender, zone, page, manager.regles().topAffiches(), true);
    }

    // ------------------------------------------------------------------ complétion

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return filtrer(List.of("start", "quitter", "top", "liste"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("top")) {
            return filtrer(noms(), args[1]);
        }
        return List.of();
    }

    private List<String> noms() {
        return manager.zones().stream().map(Zone::nom).collect(Collectors.toList());
    }

    public List<String> completerAdmin(CommandSender sender, String[] args) {
        if (!peutAdministrer(sender)) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> permises = new ArrayList<>();
            for (String sous : List.of("zone", "portal", "start", "stop", "reset", "top", "list")) {
                if (sender.hasPermission("shparkour.admin.endless") || sender.hasPermission("shparkour.admin.endless." + DROITS.get(sous))) {
                    permises.add(sous);
                }
            }
            return filtrer(permises, args[0]);
        }
        String sous = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sous) {
                case "zone" -> filtrer(noms(), args[1]);
                case "portal" -> filtrer(manager.portails().stream().map(ManagerInfini.Portail::nom).collect(Collectors.toList()), args[1]);
                case "start", "stop", "reset" -> filtrer(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()), args[1]);
                case "top" -> filtrer(noms(), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3) {
            return switch (sous) {
                case "zone" -> filtrer(List.of("create", "pos1", "pos2", "fall", "difficulty", "max", "remove", "info"), args[2]);
                case "portal" -> filtrer(List.of("add", "remove"), args[2]);
                case "start", "reset" -> filtrer(noms(), args[2]);
                default -> List.of();
            };
        }
        if (args.length == 4 && sous.equals("zone") && args[2].equalsIgnoreCase("difficulty")) {
            return filtrer(List.of("facile", "moyen", "difficile", "expert", "progressive"), args[3]);
        }
        if (args.length == 4 && sous.equals("portal") && args[2].equalsIgnoreCase("add")) {
            return filtrer(noms(), args[3]);
        }
        return List.of();
    }

    private static List<String> filtrer(List<String> valeurs, String debut) {
        String d = debut.toLowerCase(Locale.ROOT);
        return valeurs.stream().filter(v -> v.toLowerCase(Locale.ROOT).startsWith(d)).collect(Collectors.toList());
    }
}
