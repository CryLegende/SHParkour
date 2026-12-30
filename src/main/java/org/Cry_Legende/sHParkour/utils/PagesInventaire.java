package org.Cry_Legende.sHParkour.utils;

import org.Cry_Legende.sHInventoryPages.SHInventoryPages;
import org.Cry_Legende.sHInventoryPages.api.ISHInventoryPagesAPI;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.Nullable;

/** L'accès à SHInventoryPages, à part : sur un serveur qui ne l'a pas, cette classe n'est jamais chargée. */
public final class PagesInventaire {

    private PagesInventaire() {
    }

    /** L'API des pages d'inventaire, ou {@code null} si le plugin est arrêté. */
    public static @Nullable ISHInventoryPagesAPI api() {
        return Bukkit.getPluginManager().getPlugin("SHInventoryPages") instanceof SHInventoryPages plugin && plugin.isEnabled()
            ? plugin.getApi() : null;
    }
}
