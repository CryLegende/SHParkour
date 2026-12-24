package org.Cry_Legende.sHParkour.commands;

import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.infini.CommandesInfini;
import org.Cry_Legende.sHParkour.managers.ConfigManager;
import org.Cry_Legende.sHParkour.managers.ParkourManager;
import org.Cry_Legende.sHParkour.managers.PlayerDataManager;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.utils.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

public class ParkourCommand implements CommandExecutor, TabCompleter {

    private final SHParkour plugin;
    private final ParkourManager parkourManager;
    private final PlayerDataManager playerDataManager;

    public ParkourCommand(SHParkour plugin) {
        this.plugin = plugin;
        this.parkourManager = plugin.getParkourManager();
        this.playerDataManager = plugin.getPlayerDataManager();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            sender.sendMessage(usage(sender));
            return true;
        }

        String subCommand = args[0].toLowerCase();

        switch (subCommand) {
            case "create":
                handleCreate(sender, args);
                break;
            case "delete":
                handleDelete(sender, args);
                break;
            case "setup":
                handleSetup(sender, args);
                break;
            case "reload":
                handleReload(sender);
                break;
            case "resettime":
            case "rt":
                handleResetTime(sender, args);
                break;
            case "top":
                handleTop(sender, args);
                break;
            case "endless":
                plugin.getCommandesInfini().admin(sender, Arrays.copyOfRange(args, 1, args.length));
                break;
            case "reprendre":
                if (sender instanceof Player player) {
                    plugin.getResumeManager().resume(player);
                } else {
                    sender.sendMessage(plugin.getConfigManager().getMessage("player-only"));
                }
                break;
            default:
                sender.sendMessage(usage(sender));
                break;
        }
        return true;
    }

    /** Aide de la commande : les sous-commandes que l'expéditeur peut utiliser. */
    private String usage(CommandSender sender) {
        List<String> subs = new ArrayList<>(List.of("create", "delete", "setup", "reload", "resettime", "top", "endless"));
        subs.removeIf(sub -> sub.equals("endless") ? !CommandesInfini.peutAdministrer(sender) : !sender.hasPermission("shparkour.admin." + sub));
        if (sender instanceof Player) subs.add("reprendre");
        return plugin.getConfigManager().getMessage("usage").replace("{subs}", String.join("|", subs));
    }

    private void handleCreate(CommandSender sender, String[] args) {
        if (!sender.hasPermission("shparkour.admin.create")) {
            sender.sendMessage(plugin.getConfigManager().getMessage("no-permission"));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(plugin.getConfigManager().getMessage("usage-create"));
            return;
        }
        String parkourName = args[1];
        if (!ConfigManager.isValidName(parkourName)) {
            sender.sendMessage(plugin.getConfigManager().getMessage("name-invalid"));
            return;
        }
        // Le fichier aussi : un parcours dont le fichier est illisible n'est pas chargé, mais il existe
        if (parkourManager.getParkour(parkourName) != null || plugin.getConfigManager().getParkourFile(parkourName).exists()) {
            sender.sendMessage(plugin.getConfigManager().getMessage("parkour-already-exists").replace("{parkour}", parkourName));
            return;
        }

        sender.sendMessage(plugin.getConfigManager().getMessage(parkourManager.createParkour(parkourName) ? "parkour-created" : "parkour-create-failed")
            .replace("{parkour}", parkourName));
    }

    private void handleDelete(CommandSender sender, String[] args) {
        if (!sender.hasPermission("shparkour.admin.delete")) {
            sender.sendMessage(plugin.getConfigManager().getMessage("no-permission"));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(plugin.getConfigManager().getMessage("usage-delete"));
            return;
        }
        String parkourName = args[1];
        if (parkourManager.getParkour(parkourName) == null && !parkourManager.isPending(parkourName)) {
            sender.sendMessage(plugin.getConfigManager().getMessage("parkour-not-found").replace("{parkour}", parkourName));
            return;
        }

        parkourManager.deleteParkour(parkourName);
        sender.sendMessage(plugin.getConfigManager().getMessage("parkour-deleted").replace("{parkour}", parkourName));
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("shparkour.admin.reload")) {
            sender.sendMessage(plugin.getConfigManager().getMessage("no-permission"));
            return;
        }
        // config.yml (objets, commandes autorisées), messages.yml puis les parcours (médailles comprises).
        String failed = plugin.getConfigManager().reloadConfigs();
        if (failed != null) {
            // infini.yml est lu en dernier : le reste est déjà rechargé, seules les zones d'avant restent
            sender.sendMessage(plugin.getConfigManager().getMessage(failed.equals("infini.yml") ? "reload-infini-failed" : "reload-failed")
                .replace("{file}", failed));
            return;
        }
        sender.sendMessage(plugin.getConfigManager().getMessage("parkour-reloaded"));
    }

    private void handleSetup(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.getConfigManager().getMessage("player-only"));
            return;
        }
        if (!player.hasPermission("shparkour.admin.setup")) {
            player.sendMessage(plugin.getConfigManager().getMessage("no-permission"));
            return;
        }
        if (args.length < 3) {
            player.sendMessage(plugin.getConfigManager().getMessage("usage-setup"));
            return;
        }

        String parkourName = args[1];
        Parkour parkour = parkourManager.getParkour(parkourName);
        if (parkour == null && parkourManager.isPending(parkourName)) {
            // Parcours en attente de son monde (voir ParkourManager) : rien à configurer avant son chargement.
            player.sendMessage(plugin.getConfigManager().getMessage("setup.pending-world").replace("{parkour}", parkourName)
                .replace("{worlds}", String.join(", ", parkourManager.getPendingWorlds(parkourName))));
            return;
        }
        if (parkour == null) {
            player.sendMessage(plugin.getConfigManager().getMessage("parkour-not-found").replace("{parkour}", parkourName));
            return;
        }
        try {
            plugin.getConfigManager().getParkourConfig(parkourName);
        } catch (IOException | InvalidConfigurationException e) {
            // Une faute en cours de modification à la main : rien n'est changé tant que le fichier ne peut pas être réécrit
            plugin.getLogger().severe(e.getMessage());
            player.sendMessage(plugin.getConfigManager().getMessage("setup.file-invalid")
                .replace("{file}", "parkours/" + parkour.getInternalName().toLowerCase() + ".yml"));
            return;
        }

        Location playerBlockLocation = player.getLocation().getBlock().getLocation();
        String option = args[2].toLowerCase();
        boolean needsVisualUpdate = false;

        switch (option) {
            case "setstart":
                Location oldStart = parkour.getStart();
                parkour.setStart(playerBlockLocation);
                plugin.getBlockManager().removePlate(oldStart, parkour.getStartPlate());
                player.sendMessage(plugin.getConfigManager().getMessage("setup.set-start").replace("{parkour}", parkour.getDisplayName()));
                needsVisualUpdate = true;
                break;
            case "setend":
                Location oldEnd = parkour.getEnd();
                parkour.setEnd(playerBlockLocation);
                plugin.getBlockManager().removePlate(oldEnd, parkour.getEndPlate());
                player.sendMessage(plugin.getConfigManager().getMessage("setup.set-end").replace("{parkour}", parkour.getDisplayName()));
                needsVisualUpdate = true;
                break;
            case "addcheckpoint":
                int index = parkour.addCheckpoint(player.getLocation());
                player.sendMessage(plugin.getConfigManager().getMessage("setup.add-checkpoint")
                    .replace("{parkour}", parkour.getDisplayName())
                    .replace("{index}", String.valueOf(index)));
                needsVisualUpdate = true;
                break;
            case "editcheckpoint":
                if (args.length < 4) {
                    player.sendMessage(plugin.getConfigManager().getMessage("setup.usage-editcheckpoint").replace("{parkour}", parkourName));
                    return;
                }
                Integer editIndex = parseCheckpointIndex(args[3], player);
                if (editIndex == null) {
                    return;
                }
                Location oldCheckpointLocation = parkour.getCheckpoint(editIndex);
                if (!parkour.editCheckpoint(editIndex, player.getLocation())) {
                    player.sendMessage(plugin.getConfigManager().getMessage("setup.checkpoint-not-found").replace("{count}", String.valueOf(parkour.getCheckpointCount())));
                    return;
                }
                plugin.getBlockManager().removePlate(oldCheckpointLocation, parkour.getCheckpointPlate());
                plugin.getHologramManager().deleteCheckpointHologram(parkour, editIndex);
                player.sendMessage(plugin.getConfigManager().getMessage("setup.edit-checkpoint").replace("{index}", String.valueOf(editIndex + 1))
                    .replace("{parkour}", parkour.getDisplayName()));
                needsVisualUpdate = true;
                break;
            case "deletecheckpoint":
            case "removecheckpoint":
                if (args.length < 4) {
                    player.sendMessage(plugin.getConfigManager().getMessage("setup.usage-deletecheckpoint").replace("{parkour}", parkourName));
                    return;
                }
                Integer deleteIndex = parseCheckpointIndex(args[3], player);
                if (deleteIndex == null) {
                    return;
                }
                int checkpointCountBeforeDelete = parkour.getCheckpointCount();
                Location removedCheckpointLocation = parkour.getCheckpoint(deleteIndex);
                if (!parkour.removeCheckpoint(deleteIndex)) {
                    player.sendMessage(plugin.getConfigManager().getMessage("setup.checkpoint-not-found").replace("{count}", String.valueOf(parkour.getCheckpointCount())));
                    return;
                }
                plugin.getBlockManager().removePlate(removedCheckpointLocation, parkour.getCheckpointPlate());
                plugin.getHologramManager().deleteCheckpointHologram(parkour, deleteIndex);
                if (checkpointCountBeforeDelete > 0) {
                    plugin.getHologramManager().deleteCheckpointHologram(parkour, checkpointCountBeforeDelete - 1);
                }
                player.sendMessage(plugin.getConfigManager().getMessage("setup.delete-checkpoint").replace("{index}", String.valueOf(deleteIndex + 1))
                    .replace("{parkour}", parkour.getDisplayName()));
                needsVisualUpdate = true;
                break;
            case "setrespawn":
                parkour.setRespawn(player.getLocation());
                player.sendMessage(plugin.getConfigManager().getMessage("setup.set-respawn").replace("{parkour}", parkour.getDisplayName()));
                break;
            case "setendspawn":
                parkour.setEndSpawn(player.getLocation());
                player.sendMessage(plugin.getConfigManager().getMessage("setup.set-endspawn").replace("{parkour}", parkour.getDisplayName()));
                break;
            case "setname":
                if (args.length < 4) {
                    player.sendMessage(plugin.getConfigManager().getMessage("setup.usage-setname").replace("{parkour}", parkourName));
                    return;
                }
                String newName = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
                parkour.setDisplayName(newName);
                player.sendMessage(plugin.getConfigManager().getMessage("setup.set-displayname")
                    .replace("{parkour}", parkourName)
                    .replace("{name}", newName));
                break;
            default:
                player.sendMessage(plugin.getConfigManager().getMessage("setup.unknown-option"));
                break;
        }

        if (needsVisualUpdate) {
            plugin.getHologramManager().deleteHolograms(parkour);
            plugin.getBlockManager().placeParkourBlocks(parkour);
        }
    }

    private void handleResetTime(CommandSender sender, String[] args) {
        if (!sender.hasPermission("shparkour.admin.resettime")) {
            sender.sendMessage(plugin.getConfigManager().getMessage("no-permission"));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(plugin.getConfigManager().getMessage("usage-resettime"));
            return;
        }

        String parkourName = args[1];
        String playerName = args[2];

        Parkour parkour = parkourManager.getParkour(parkourName);
        if (parkour == null && !parkourManager.isPending(parkourName)) {
            sender.sendMessage(plugin.getConfigManager().getMessage("parkour-not-found").replace("{parkour}", parkourName));
            return;
        }
        // Les temps sont rangés par nom : un parcours en attente de son monde se réinitialise aussi.
        String internalName = parkour != null ? parkour.getInternalName() : parkourName.toLowerCase();
        String displayName = parkour != null ? parkour.getDisplayName() : parkourName;

        UUID target = resolvePlayer(playerName, internalName);
        if (target == null) {
            sender.sendMessage(plugin.getConfigManager().getMessage("player-not-found-for-reset").replace("{player}", playerName));
            return;
        }
        String targetName = Objects.requireNonNullElse(playerDataManager.getName(target), playerName);
        long removedTime = playerDataManager.getBestTime(target, internalName);
        if (removedTime >= 0 && playerDataManager.resetPlayerTime(target, internalName)) {
            sender.sendMessage(plugin.getConfigManager().getMessage("reset-time-success")
                .replace("{player}", targetName)
                .replace("{parkour}", displayName));
            plugin.getLogger().info(sender.getName() + " a retiré le temps de " + targetName + " (" + target + ") sur '"
                + internalName + "' : " + TimeUtil.formatTime(removedTime) + "s");
            playerDataManager.savePlayerDataAsync();
        } else {
            sender.sendMessage(plugin.getConfigManager().getMessage("reset-time-no-time")
                .replace("{player}", targetName)
                .replace("{parkour}", displayName));
        }
    }

    /**
     * Joueur visé par resettime : UUID, joueur connecté, ou pseudo connu de nos données.
     * Jamais Bukkit.getOfflinePlayer(nom) : avec le proxy en online-mode il interroge Mojang (thread principal
     * bloqué) et rend l'UUID premium, alors que le serveur range les joueurs sous leur UUID offline.
     */
    private UUID resolvePlayer(String input, String internalName) {
        try {
            return UUID.fromString(input);
        } catch (IllegalArgumentException ignored) {
            // Ce n'est pas un UUID : on cherche un pseudo.
        }
        UUID known = playerDataManager.findPlayer(input, internalName);
        if (known != null) {
            return known;
        }
        Player online = Bukkit.getPlayerExact(input);
        return online == null ? null : online.getUniqueId();
    }

    private static final int TOP_PAGE_SIZE = 10;

    /** /parkour top <parcours> [page] : classement complet, pour repérer les temps impossibles. */
    private void handleTop(CommandSender sender, String[] args) {
        if (!sender.hasPermission("shparkour.admin.top")) {
            sender.sendMessage(plugin.getConfigManager().getMessage("no-permission"));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(plugin.getConfigManager().getMessage("usage-top"));
            return;
        }
        Parkour parkour = parkourManager.getParkour(args[1]);
        String internalName = parkour != null ? parkour.getInternalName() : args[1].toLowerCase();
        String displayName = parkour != null ? parkour.getDisplayName() : args[1];
        List<PlayerDataManager.Entry> entries = playerDataManager.getLeaderboard(internalName).entries();
        if (entries.isEmpty()) {
            sender.sendMessage(plugin.getConfigManager().getMessage("top.empty").replace("{parkour}", displayName));
            return;
        }
        int pages = (entries.size() + TOP_PAGE_SIZE - 1) / TOP_PAGE_SIZE;
        int page = 1;
        if (args.length >= 3) {
            try {
                page = Math.max(1, Math.min(pages, Integer.parseInt(args[2])));
            } catch (NumberFormatException e) {
                sender.sendMessage(plugin.getConfigManager().getMessage("top.page-invalid"));
                return;
            }
        }
        sender.sendMessage(plugin.getConfigManager().getMessage("top.header").replace("{parkour}", displayName).replace("{page}", String.valueOf(page))
            .replace("{pages}", String.valueOf(pages)).replace("{count}", String.valueOf(entries.size())));
        DateTimeFormatter dateFormat = plugin.getConfigManager().getTopDateFormat();
        String dateText = plugin.getConfigManager().getText("top.date");
        String lineText = plugin.getConfigManager().getMessage("top.line");
        int from = (page - 1) * TOP_PAGE_SIZE;
        for (int i = from; i < Math.min(entries.size(), from + TOP_PAGE_SIZE); i++) {
            PlayerDataManager.Entry entry = entries.get(i);
            String name = Objects.requireNonNullElse(playerDataManager.getName(entry.uuid()), entry.uuid().toString());
            String date = entry.date() > 0 ? dateText.replace("{date}", dateFormat.format(Instant.ofEpochMilli(entry.date()))) : "";
            sender.sendMessage(lineText.replace("{rank}", String.valueOf(i + 1)).replace("{time}", TimeUtil.formatTime(entry.time()))
                .replace("{player}", name).replace("{date}", date));
        }
    }

    @Nullable
    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        List<String> completions = new ArrayList<>();
        String currentArg = args[args.length - 1].toLowerCase();

        if (args.length == 1) {
            if (sender.hasPermission("shparkour.admin.create")) completions.add("create");
            if (sender.hasPermission("shparkour.admin.delete")) completions.add("delete");
            if (sender.hasPermission("shparkour.admin.setup")) completions.add("setup");
            if (sender.hasPermission("shparkour.admin.reload")) completions.add("reload");
            if (sender.hasPermission("shparkour.admin.resettime")) {
                completions.add("resettime");
                completions.add("rt");
            }
            if (sender.hasPermission("shparkour.admin.top")) completions.add("top");
            if (CommandesInfini.peutAdministrer(sender)) completions.add("endless");
            if (sender instanceof Player) completions.add("reprendre");
            return completions.stream().filter(s -> s.startsWith(currentArg)).collect(Collectors.toList());
        }

        String subCommand = args[0].toLowerCase();
        if (subCommand.equals("endless")) {
            return plugin.getCommandesInfini().completerAdmin(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        if (args.length == 2) {
            if (subCommand.equals("delete") || subCommand.equals("setup") || subCommand.equals("resettime") || subCommand.equals("rt") || subCommand.equals("top")) {
                if (sender.hasPermission("shparkour.admin." + (subCommand.equals("rt") ? "resettime" : subCommand))) {
                    return parkourManager.getAllParkours().stream()
                        .map(Parkour::getInternalName)
                        .filter(name -> name.toLowerCase().startsWith(currentArg))
                        .collect(Collectors.toList());
                }
            }
        }

        if (args.length == 3) {
            if (subCommand.equals("setup") && sender.hasPermission("shparkour.admin.setup")) {
                List<String> setupOptions = Arrays.asList(
                    "setstart",
                    "setend",
                    "addcheckpoint",
                    "editcheckpoint",
                    "deletecheckpoint",
                    "removecheckpoint",
                    "setrespawn",
                    "setendspawn",
                    "setname"
                );
                return setupOptions.stream()
                    .filter(s -> s.startsWith(currentArg))
                    .collect(Collectors.toList());
            } else if ((subCommand.equals("resettime") || subCommand.equals("rt")) && sender.hasPermission("shparkour.admin.resettime")) {
                // Joueurs qui ont un temps sur ce parcours, du plus rapide au plus lent (connectés ou non).
                return playerDataManager.getLeaderboard(args[1]).entries().stream()
                    .map(entry -> playerDataManager.getName(entry.uuid()))
                    .filter(name -> name != null && name.toLowerCase().startsWith(currentArg))
                    .collect(Collectors.toList());
            }
        }

        if (args.length == 4 && subCommand.equals("setup") && sender.hasPermission("shparkour.admin.setup")) {
            String setupOption = args[2].toLowerCase();
            if (setupOption.equals("editcheckpoint") || setupOption.equals("deletecheckpoint") || setupOption.equals("removecheckpoint")) {
                Parkour parkour = parkourManager.getParkour(args[1]);
                if (parkour == null || parkour.getCheckpointCount() == 0) {
                    return completions;
                }
                for (int i = 1; i <= parkour.getCheckpointCount(); i++) {
                    completions.add(String.valueOf(i));
                }
                return completions.stream()
                    .filter(s -> s.startsWith(currentArg))
                    .collect(Collectors.toList());
            }
        }

        return completions;
    }

    private Integer parseCheckpointIndex(String value, Player player) {
        int index;
        try {
            index = Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            player.sendMessage(plugin.getConfigManager().getMessage("setup.index-not-number"));
            return null;
        }

        if (index <= 0) {
            player.sendMessage(plugin.getConfigManager().getMessage("setup.index-min"));
            return null;
        }

        return index - 1;
    }
}
