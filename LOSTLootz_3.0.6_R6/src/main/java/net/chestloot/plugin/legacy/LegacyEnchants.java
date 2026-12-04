package net.chestloot.plugin.legacy;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

public final class LegacyEnchants {

    private static final Map<String, String> MAP = new HashMap<>();
    static {
        MAP.put("DAMAGE_ALL", "sharpness");
        MAP.put("DAMAGE_UNDEAD", "smite");
        MAP.put("DAMAGE_ARTHROPODS", "bane_of_arthropods");
        MAP.put("DIG_SPEED", "efficiency");
        MAP.put("DURABILITY", "unbreaking");
        MAP.put("LOOT_BONUS_BLOCKS", "fortune");
        MAP.put("LOOT_BONUS_MOBS", "looting");
        MAP.put("KNOCKBACK", "knockback");
        MAP.put("FIRE_ASPECT", "fire_aspect");
        MAP.put("SILK_TOUCH", "silk_touch");
        MAP.put("ARROW_DAMAGE", "power");
        MAP.put("ARROW_KNOCKBACK", "punch");
        MAP.put("ARROW_FIRE", "flame");
        MAP.put("ARROW_INFINITE", "infinity");
        MAP.put("THORNS", "thorns");
        MAP.put("WATER_WORKER", "aqua_affinity");
        MAP.put("PROTECTION_ENVIRONMENTAL", "protection");
        MAP.put("PROTECTION_FIRE", "fire_protection");
        MAP.put("PROTECTION_FALL", "feather_falling");
        MAP.put("PROTECTION_EXPLOSIONS", "blast_protection");
        MAP.put("PROTECTION_PROJECTILE", "projectile_protection");
        MAP.put("OXYGEN", "respiration");
        MAP.put("DEPTH_STRIDER", "depth_strider");
        MAP.put("FROST_WALKER", "frost_walker");
        MAP.put("MENDING", "mending");
        MAP.put("VANISHING_CURSE", "vanishing_curse");
        MAP.put("BINDING_CURSE", "binding_curse");
        MAP.put("LUCK", "luck_of_the_sea");
        MAP.put("LURE", "lure");
        MAP.put("SWEEPING_EDGE", "sweeping_edge");
    }

    private LegacyEnchants() {}

    /** Looks the enchant up via the modern Registry (not the old deprecated static
     *  Enchantment.SHARPNESS-style fields), since that's the forward-compatible API. */
    public static Enchantment resolve(String legacyName, Logger log) {
        String modernId = MAP.getOrDefault(legacyName.trim().toUpperCase(), legacyName.trim().toLowerCase());
        Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(modernId));
        if (e == null && log != null) {
            log.warning("[ChestLoot] Unknown enchantment '" + legacyName + "' (tried '" + modernId + "')");
        }
        return e;
    }
}
