package org.Cry_Legende.sHParkour.managers;

import org.Cry_Legende.sHParkour.FichierConfig;
import org.Cry_Legende.sHParkour.NomsJeu;
import org.Cry_Legende.sHParkour.SHParkour;
import org.Cry_Legende.sHParkour.utils.ParkourItems;
import org.Cry_Legende.sHParkour.utils.Couleurs;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;

public class ConfigManager {

    /** Sections de config.yml qui sont du contenu : les entrées d'exemple du jar n'y sont jamais recopiées dans le fichier du serveur. */
    private static final String[] CONTENUS_CONFIG = {"infini.recompenses.paliers", "infini.recompenses.scores"};

    private final SHParkour plugin;
    // Remplacés au rechargement, lus par tous les fils : volatile
    private volatile FileConfiguration mainConfig;
    private volatile FileConfiguration messages;
    private File parkoursFolder;
    private volatile List<PotionEffectType> forbiddenEffects = List.of();
    // Options lues à chaque pas de joueur, calculées une fois par lecture de config.yml
    private volatile boolean fallProtectionEnabled = true;
    private volatile double maxFallDistance = 8.0;
    private volatile double hologramDistanceSquared = 2500.0;
    private volatile Set<String> whitelistedCommands = Set.of();
    private volatile String actionbarFormat = "&b{parkour_display_name} &7| Temps: &f{time}";

    public ConfigManager(SHParkour plugin) {
        this.plugin = plugin;
    }

    public void loadConfigs() {
        mainConfig = loadOrDefaults("config.yml");
        messages = loadMessages();
        applyConfig();

        parkoursFolder = new File(plugin.getDataFolder(), "parkours");
        if (!parkoursFolder.exists()) {
            parkoursFolder.mkdirs();
        }
    }

    /**
     * Relit config.yml, messages.yml et les parcours. Un fichier qui n'est pas du YAML valide n'est pas appliqué : la
     * configuration en mémoire reste celle d'avant, et le fichier fautif est nommé en console. Rend le nom de ce fichier,
     * ou null si tout est relu.
     */
    public String reloadConfigs() {
        YamlConfiguration newConfig;
        YamlConfiguration newMessages;
        try {
            newConfig = FichierConfig.charger(plugin, "config.yml", CONTENUS_CONFIG);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "config.yml n'est pas un YAML valide, rechargement annulé : " + e.getMessage());
            return "config.yml";
        }
        try {
            newMessages = FichierConfig.charger(plugin, "messages.yml");
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "messages.yml n'est pas un YAML valide, rechargement annulé : " + e.getMessage());
            return "messages.yml";
        }
        mainConfig = newConfig;
        messages = newMessages;
        applyConfig();
        plugin.getParkourManager().reloadParkours();
        // Zones, portails et réglages du mode infini ; les parties en cours gardent ceux de leur départ
        return plugin.getInfini().charger();
    }

    /** Ce qui se calcule une fois par lecture de config.yml. */
    private void applyConfig() {
        ParkourItems.ignore(mainConfig.getStringList("objets-recus.ignorer"), plugin.getLogger());
        List<PotionEffectType> effects = new ArrayList<>();
        for (String name : mainConfig.getStringList("effets-interdits")) {
            PotionEffectType type = NomsJeu.effet(name, plugin.getLogger(), "config.yml, effets-interdits");
            if (type != null && !effects.contains(type)) {
                effects.add(type);
            }
        }
        forbiddenEffects = List.copyOf(effects);
        fallProtectionEnabled = mainConfig.getBoolean("fall-protection.enabled", true);
        maxFallDistance = mainConfig.getDouble("fall-protection.max-fall-distance", 8.0);
        double distance = mainConfig.getDouble("hologrammes.distance-apparition", 50);
        hologramDistanceSquared = distance * distance;
        actionbarFormat = mainConfig.getString("actionbar-format", "&b{parkour_display_name} &7| Temps: &f{time}");
        whitelistedCommands = buildWhitelistedCommands();
    }

    /**
     * Fichier du dossier du plugin, complété des options nouvelles du jar. Illisible au démarrage : les valeurs du jar
     * s'appliquent et l'erreur est écrite dans la console.
     */
    private YamlConfiguration loadOrDefaults(String name) {
        try {
            return FichierConfig.charger(plugin, name, name.equals("config.yml") ? CONTENUS_CONFIG : new String[0]);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, name + " illisible, valeurs du jar utilisées : " + e.getMessage());
            YamlConfiguration empty = new YamlConfiguration();
            InputStream defaults = plugin.getResource(name);
            if (defaults != null) {
                try (InputStreamReader reader = new InputStreamReader(defaults, StandardCharsets.UTF_8)) {
                    empty.setDefaults(YamlConfiguration.loadConfiguration(reader));
                } catch (IOException ex) {
                    plugin.getLogger().log(Level.WARNING, name + " du jar illisible", ex);
                }
            }
            return empty;
        }
    }

    /**
     * messages.yml du serveur, complété des messages nouveaux du jar (et avec celui du jar en valeurs par défaut). Au
     * premier démarrage le fichier est créé à partir du jar, et les textes d'une section « messages: » de config.yml y
     * sont repris.
     */
    private FileConfiguration loadMessages() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            createMessagesFile(file);
        }
        return loadOrDefaults("messages.yml");
    }

    private void createMessagesFile(File file) {
        plugin.saveResource("messages.yml", false);
        ConfigurationSection legacy = mainConfig.getConfigurationSection("messages");
        if (legacy == null) {
            return;
        }
        YamlConfiguration created = YamlConfiguration.loadConfiguration(file);
        int moved = 0;
        for (String key : legacy.getKeys(true)) {
            if (legacy.isString(key) && !legacy.getString(key).equals(created.getString(key))) {
                created.set(key, legacy.getString(key));
                moved++;
            }
        }
        try {
            created.save(file);
            plugin.getLogger().info("messages.yml créé, " + moved + " texte(s) repris de la section 'messages' de config.yml (qui peut être supprimée).");
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "messages.yml créé sans les textes de config.yml", e);
        }
    }

    /**
     * Message de messages.yml : le texte du serveur, sinon celui du jar.
     */
    public String getMessage(String path) {
        String message = messages.getString(path);
        if (message == null) {
            message = "&cMessage non trouve: " + path;
        }
        String prefix = mainConfig.getString("prefix");
        if (prefix == null) {
            prefix = "";
        }
        return Couleurs.colorer(prefix + message);
    }

    /** Commandes autorisées en parcours : la liste de config.yml plus /parkour et ses alias (calculée à chaque lecture de config.yml). */
    public Set<String> getWhitelistedCommands() {
        return whitelistedCommands;
    }

    private Set<String> buildWhitelistedCommands() {
        Set<String> commands = new HashSet<>();
        mainConfig.getStringList("allowed-commands").forEach(command -> commands.add(command.toLowerCase(Locale.ROOT)));
        PluginCommand parkourCommand = plugin.getCommand("parkour");
        if (parkourCommand != null) {
            commands.add(parkourCommand.getName().toLowerCase(Locale.ROOT));
            parkourCommand.getAliases().forEach(alias -> commands.add(alias.toLowerCase(Locale.ROOT)));
        }
        return Set.copyOf(commands);
    }

    /** config.yml, fall-protection.enabled. */
    public boolean isFallProtectionEnabled() {
        return fallProtectionEnabled;
    }

    /** config.yml, fall-protection.max-fall-distance (0 ou moins : pas de limite). */
    public double getMaxFallDistance() {
        return maxFallDistance;
    }

    /** Carré de hologrammes.distance-apparition : distance à laquelle un joueur fait apparaître les hologrammes. */
    public double getHologramDistanceSquared() {
        return hologramDistanceSquared;
    }

    /** Effets de potion retirés à un joueur en parcours (config.yml effets-interdits). */
    public List<PotionEffectType> getForbiddenEffects() {
        return forbiddenEffects;
    }

    /** Texte de messages.yml sans préfixe, codes couleur traduits, "" s'il manque : mots insérés dans d'autres textes. */
    public String getText(String path) {
        String text = messages.getString(path);
        return text == null ? "" : Couleurs.colorer(text);
    }

    /** Format des dates de /parkour top (messages.yml top.date-format), celui du jar si le motif est invalide. */
    public DateTimeFormatter getTopDateFormat() {
        String pattern = messages.getString("top.date-format");
        try {
            return DateTimeFormatter.ofPattern(pattern == null ? "dd/MM/yyyy HH:mm" : pattern).withZone(ZoneId.systemDefault());
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("messages.yml, top.date-format : motif de date invalide « " + pattern + " », dd/MM/yyyy HH:mm utilisé.");
            return DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());
        }
    }

    public String getActionbarFormat() {
        return actionbarFormat;
    }

    public FileConfiguration getMainConfig() {
        return mainConfig;
    }

    public File getParkoursFolder() {
        return parkoursFolder;
    }

    public File getParkourFile(String parkourName) {
        return new File(parkoursFolder, parkourName.toLowerCase() + ".yml");
    }

    public FileConfiguration getParkourConfig(String parkourName) {
        File parkourFile = getParkourFile(parkourName);
        if (!parkourFile.exists()) {
            return null;
        }
        return YamlConfiguration.loadConfiguration(parkourFile);
    }

    public boolean createParkourFile(String parkourName) {
        File parkourFile = getParkourFile(parkourName);
        if (parkourFile.exists()) {
            return false;
        }

        try {
            InputStream templateStream = plugin.getResource("parkour_template.yml");
            if (templateStream == null) {
                plugin.getLogger().severe("Impossible de trouver parkour_template.yml dans les ressources du jar !");
                return false;
            }

            String templateContent;
            try (templateStream) {
                templateContent = new String(templateStream.readAllBytes(), StandardCharsets.UTF_8);
            }

            String placeholdersComment = buildPlaceholdersComment(parkourName.toLowerCase());
            String fileContent = templateContent + System.lineSeparator() + placeholdersComment;
            Files.writeString(parkourFile.toPath(), fileContent, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Impossible de creer le fichier de parcours pour " + parkourName, e);
            return false;
        }
    }

    private String buildPlaceholdersComment(String parkourName) {
        String lineSeparator = System.lineSeparator();
        StringBuilder builder = new StringBuilder();
        builder.append("# --- Placeholders utiles ---").append(lineSeparator);
        builder.append("# Variables internes SHParkour:").append(lineSeparator);
        builder.append("# - {player}").append(lineSeparator);
        builder.append("# - {parkour_display_name}").append(lineSeparator);
        builder.append("# - {checkpoint_index} (uniquement dans checkpoint-rewards)").append(lineSeparator);
        builder.append("# - {medal}, {time}, {time_ms} (uniquement dans medailles)").append(lineSeparator);
        builder.append("#").append(lineSeparator);
        builder.append("# Placeholders PlaceholderAPI pour ce parcours:").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_time_formatted%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_time_ms%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_top_1_name%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_top_1_time%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_top_2_name%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_top_2_time%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_top_3_name%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_top_3_time%").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_medals% (medailles obtenues)").append(lineSeparator);
        builder.append("# - %shparkour_").append(parkourName).append("_medal% (la plus difficile)");
        return builder.toString();
    }

    public boolean deleteParkourFile(String parkourName) {
        File parkourFile = getParkourFile(parkourName);
        if (!parkourFile.exists()) {
            return false;
        }
        return parkourFile.delete();
    }
}
