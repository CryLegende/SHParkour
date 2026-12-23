package org.Cry_Legende.sHParkour.placeholders;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.managers.PlayerDataManager;
import org.Cry_Legende.sHParkour.objects.Medal;
import org.Cry_Legende.sHParkour.objects.MedalEvaluator;
import org.Cry_Legende.sHParkour.objects.Parkour;
import org.Cry_Legende.sHParkour.utils.Couleurs;
import org.Cry_Legende.sHParkour.utils.TimeUtil;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Placeholders (le nom du parcours peut contenir des "_") :
 * <ul>
 *     <li>%shparkour_&lt;parcours&gt;_duration% : meilleur temps du joueur, avec son unité (« 5 min 12,45 s »), un tiret sans temps</li>
 *     <li>%shparkour_&lt;parcours&gt;_time_formatted% : meilleur temps du joueur (secondes, 3 décimales)</li>
 *     <li>%shparkour_&lt;parcours&gt;_time_ms% : meilleur temps du joueur en millisecondes</li>
 *     <li>%shparkour_&lt;parcours&gt;_rank% : position du joueur au classement</li>
 *     <li>%shparkour_&lt;parcours&gt;_top_&lt;n&gt;_name|duration|time|ms% : n-ième du classement</li>
 *     <li>%shparkour_&lt;parcours&gt;_medals% : nombre de médailles de temps obtenues par le joueur</li>
 *     <li>%shparkour_&lt;parcours&gt;_medal% : sa médaille la plus difficile (nom sans couleur), N/A sinon</li>
 * </ul>
 * Mode infini (zone facultative, sans elle : toutes les zones ; le nom de la zone peut contenir des « _ ») :
 * <ul>
 *     <li>%shparkour_infini_top_&lt;n&gt;_name|score|time% : n-ième du classement (le temps est celui de sa meilleure partie, « 2m 5s »)</li>
 *     <li>%shparkour_infini_&lt;zone&gt;_top_&lt;n&gt;_name|score|time% : le même, dans une zone</li>
 *     <li>%shparkour_infini_best% et %shparkour_infini_&lt;zone&gt;_best% : meilleur score du joueur</li>
 *     <li>%shparkour_infini_rank% et %shparkour_infini_&lt;zone&gt;_rank% : sa place au classement</li>
 *     <li>%shparkour_infini_games% : parties commencées ; %shparkour_infini_score% : score de la partie en cours</li>
 *     <li>%shparkour_infini_playing% et %shparkour_infini_&lt;zone&gt;_playing% : joueurs en partie</li>
 * </ul>
 * Les classements viennent du cache de PlayerDataManager : un temps retiré par /parkour resettime
 * disparaît au rafraîchissement suivant de l'hologramme ou du menu qui affiche le placeholder.
 */
public class ParkourExpansion extends PlaceholderExpansion {

    private static final Pattern TOP = Pattern.compile("^(.+)_top_(\\d+)_(name|duration|time|ms)$");
    private static final Pattern TOP_INFINI = Pattern.compile("^(?:(.+)_)?top_(\\d+)_(name|score|time)$");
    private static final Pattern PERSO_INFINI = Pattern.compile("^(?:(.+)_)?(best|rank|games|score|playing)$");
    private static final Pattern PERSONAL = Pattern.compile("^(.+)_(duration|time_formatted|time_ms|rank|medals|medal)$");

    private final SHParkour plugin;

    public ParkourExpansion(SHParkour plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "shparkour";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Cry_Legende";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, @NotNull String params) {
        String request = params.toLowerCase(Locale.ROOT);
        PlayerDataManager data = plugin.getPlayerDataManager();

        String none = plugin.getConfigManager().getText("placeholders.aucun");
        if (request.startsWith("infini_")) {
            return infini(player, request.substring("infini_".length()));
        }
        Matcher top = TOP.matcher(request);
        if (top.matches()) {
            return topValue(data, top.group(1), top.group(2), top.group(3), none);
        }

        Matcher personal = PERSONAL.matcher(request);
        if (personal.matches()) {
            if (player == null) {
                return none;
            }
            String parkour = personal.group(1);
            long time = data.getBestTime(player.getUniqueId(), parkour);
            return switch (personal.group(2)) {
                case "duration" -> duree(time);
                case "time_formatted" -> time < 0 ? none : TimeUtil.formatTime(time);
                case "time_ms" -> time != -1 ? String.valueOf(time) : none;
                case "medals" -> String.valueOf(medalCount(data, player, parkour));
                case "medal" -> bestMedal(data, player, parkour, none);
                default -> {
                    Integer rank = data.getLeaderboard(parkour).ranks().get(player.getUniqueId());
                    yield rank != null ? String.valueOf(rank) : none;
                }
            };
        }

        return null; // Placeholder inconnu : PlaceholderAPI le laisse tel quel, l'erreur se voit.
    }

    private String infini(@Nullable OfflinePlayer player, String demande) {
        PlayerDataManager data = plugin.getPlayerDataManager();
        String aucun = plugin.getConfigManager().getText("placeholders.infini-aucun");
        Matcher top = TOP_INFINI.matcher(demande);
        if (top.matches()) {
            int rang;
            try {
                rang = Integer.parseInt(top.group(2));
            } catch (NumberFormatException e) {
                return aucun;
            }
            var entrees = data.getClassementInfini(top.group(1)).entries();
            if (rang < 1 || rang > entrees.size()) {
                return aucun;
            }
            var entree = entrees.get(rang - 1);
            return switch (top.group(3)) {
                case "name" -> {
                    String nom = data.getName(entree.uuid());
                    yield nom != null ? nom : plugin.getConfigManager().getText("placeholders.inconnu");
                }
                case "score" -> String.valueOf(entree.score());
                default -> plugin.getConfigManager().getText("placeholders.infini-temps")
                    .replace("{m}", String.valueOf(entree.secondes() / 60)).replace("{s}", String.valueOf(entree.secondes() % 60));
            };
        }
        Matcher perso = PERSO_INFINI.matcher(demande);
        if (!perso.matches()) {
            return null;
        }
        String zone = perso.group(1);
        var infini = plugin.getInfini();
        switch (perso.group(2)) {
            case "playing" -> {
                if (zone == null) {
                    return String.valueOf(infini.parties().size());
                }
                var z = infini.zone(zone);
                return z == null ? "!" : String.valueOf(infini.joueursDans(z));
            }
            case "score" -> {
                var partie = player instanceof org.bukkit.entity.Player p ? infini.partie(p) : null;
                return partie == null ? plugin.getConfigManager().getText("placeholders.infini-hors-partie") : String.valueOf(partie.score());
            }
            default -> {
                if (player == null) {
                    return "0";
                }
                return switch (perso.group(2)) {
                    case "best" -> String.valueOf(data.getInfiniBest(player.getUniqueId(), zone));
                    case "games" -> String.valueOf(data.getInfiniGames(player.getUniqueId()));
                    default -> {
                        Integer rang = data.getClassementInfini(zone).ranks().get(player.getUniqueId());
                        yield rang != null ? String.valueOf(rang) : aucun;
                    }
                };
            }
        }
    }

    private int medalCount(PlayerDataManager data, OfflinePlayer player, String parkourName) {
        Parkour parkour = plugin.getParkourManager().getParkour(parkourName);
        if (parkour == null) {
            return 0;
        }
        return MedalEvaluator.count(parkour.getMedals(), position -> data.hasClaimedMedal(player.getUniqueId(), parkourName, position));
    }

    private String bestMedal(PlayerDataManager data, OfflinePlayer player, String parkourName, String none) {
        Parkour parkour = plugin.getParkourManager().getParkour(parkourName);
        if (parkour == null) {
            return none;
        }
        Medal best = MedalEvaluator.best(parkour.getMedals(), position -> data.hasClaimedMedal(player.getUniqueId(), parkourName, position));
        return best == null ? none : Couleurs.retirer(Couleurs.colorer(best.name()));
    }

    /** Un temps lisible, unité comprise, selon les formats de messages.yml ; un temps absent a le sien, sans unité. */
    private String duree(long millis) {
        return TimeUtil.duree(millis, plugin.getConfigManager().getText("placeholders.duree-aucune"),
            plugin.getConfigManager().getText("placeholders.duree-courte"), plugin.getConfigManager().getText("placeholders.duree-longue"));
    }

    private String topValue(PlayerDataManager data, String parkour, String rankText, String type, String none) {
        int rank;
        try {
            rank = Integer.parseInt(rankText);
        } catch (NumberFormatException e) {
            return none;
        }
        List<PlayerDataManager.Entry> entries = data.getLeaderboard(parkour).entries();
        if (rank < 1 || rank > entries.size()) {
            return type.equals("duration") ? duree(-1) : none;
        }
        PlayerDataManager.Entry entry = entries.get(rank - 1);
        return switch (type) {
            case "name" -> {
                String name = data.getName(entry.uuid());
                yield name != null ? name : plugin.getConfigManager().getText("placeholders.inconnu");
            }
            case "duration" -> duree(entry.time());
            case "time" -> TimeUtil.formatTime(entry.time());
            default -> String.valueOf(entry.time());
        };
    }
}
