package net.chestloot.plugin.legacy;

import org.bukkit.Material;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

/** Maps pre-1.13 Bukkit Material names (as used in your existing itemz/*.yml
 *  files) to modern org.bukkit.Material constants. Mirrors the same table
 *  used for the vanilla-loot-table conversion, so behaviour matches. */
public final class LegacyMaterials {

    private static final Map<String, String> OVERRIDES = new HashMap<>();
    static {
        OVERRIDES.put("IRON_SPADE", "IRON_SHOVEL");
        OVERRIDES.put("WOOD_SPADE", "WOODEN_SHOVEL");
        OVERRIDES.put("GOLD_SPADE", "GOLDEN_SHOVEL");
        OVERRIDES.put("DIAMOND_SPADE", "DIAMOND_SHOVEL");
        OVERRIDES.put("STONE_SPADE", "STONE_SHOVEL");
        OVERRIDES.put("WOOD_SWORD", "WOODEN_SWORD");
        OVERRIDES.put("WOOD_AXE", "WOODEN_AXE");
        OVERRIDES.put("WOOD_PICKAXE", "WOODEN_PICKAXE");
        OVERRIDES.put("WOOD_HOE", "WOODEN_HOE");
        OVERRIDES.put("GOLD_SWORD", "GOLDEN_SWORD");
        OVERRIDES.put("GOLD_AXE", "GOLDEN_AXE");
        OVERRIDES.put("GOLD_PICKAXE", "GOLDEN_PICKAXE");
        OVERRIDES.put("GOLD_HOE", "GOLDEN_HOE");
        OVERRIDES.put("GOLD_HELMET", "GOLDEN_HELMET");
        OVERRIDES.put("GOLD_CHESTPLATE", "GOLDEN_CHESTPLATE");
        OVERRIDES.put("GOLD_LEGGINGS", "GOLDEN_LEGGINGS");
        OVERRIDES.put("GOLD_BOOTS", "GOLDEN_BOOTS");
        OVERRIDES.put("GOLD_BARDING", "GOLDEN_HORSE_ARMOR");
        OVERRIDES.put("IRON_BARDING", "IRON_HORSE_ARMOR");
        OVERRIDES.put("DIAMOND_BARDING", "DIAMOND_HORSE_ARMOR");
        OVERRIDES.put("RAW_FISH", "COD");
        OVERRIDES.put("RAW_CHICKEN", "CHICKEN");
        OVERRIDES.put("RAW_BEEF", "BEEF");
        OVERRIDES.put("PORK", "PORKCHOP");
        OVERRIDES.put("GRILLED_PORK", "COOKED_PORKCHOP");
        OVERRIDES.put("COOKED_FISH", "COOKED_COD");
        OVERRIDES.put("MELON", "MELON_SLICE");
        OVERRIDES.put("MELON_SEEDS", "MELON_SEEDS");
        OVERRIDES.put("CARROT_ITEM", "CARROT");
        OVERRIDES.put("POTATO_ITEM", "POTATO");
        OVERRIDES.put("CARROT_STICK", "CARROT_ON_A_STICK");
        OVERRIDES.put("EXP_BOTTLE", "EXPERIENCE_BOTTLE");
        OVERRIDES.put("WATCH", "CLOCK");
        OVERRIDES.put("DIODE", "REPEATER");
        OVERRIDES.put("REDSTONE_COMPARATOR", "COMPARATOR");
        OVERRIDES.put("REDSTONE_TORCH_ON", "REDSTONE_TORCH");
        OVERRIDES.put("REDSTONE_LAMP_OFF", "REDSTONE_LAMP");
        OVERRIDES.put("PISTON_BASE", "PISTON");
        OVERRIDES.put("PISTON_STICKY_BASE", "STICKY_PISTON");
        OVERRIDES.put("EMPTY_MAP", "MAP");
        OVERRIDES.put("SNOW_BALL", "SNOWBALL");
        OVERRIDES.put("MYCEL", "MYCELIUM");
        OVERRIDES.put("SULPHUR", "GUNPOWDER");
        OVERRIDES.put("NETHER_STALK", "NETHER_WART");
        OVERRIDES.put("SPECKLED_MELON", "GLISTERING_MELON_SLICE");
        OVERRIDES.put("BOOK_AND_QUILL", "WRITABLE_BOOK"); // one of the two constants that
        OVERRIDES.put("YELLOW_FLOWER", "DANDELION");      // crashed the original jar outright
        OVERRIDES.put("BREWING_STAND_ITEM", "BREWING_STAND");
        OVERRIDES.put("QUARTZ_ORE", "NETHER_QUARTZ_ORE");
        OVERRIDES.put("ENCHANTMENT_TABLE", "ENCHANTING_TABLE");
        OVERRIDES.put("FIREWORK", "FIREWORK_ROCKET");
        OVERRIDES.put("LEASH", "LEAD");
        OVERRIDES.put("MUSHROOM_SOUP", "MUSHROOM_STEW");
        OVERRIDES.put("SEEDS", "WHEAT_SEEDS");
        OVERRIDES.put("RAILS", "RAIL");
        OVERRIDES.put("GOLD_RECORD", "MUSIC_DISC_13");
        OVERRIDES.put("GREEN_RECORD", "MUSIC_DISC_CAT");
        OVERRIDES.put("RECORD_3", "MUSIC_DISC_BLOCKS");
        OVERRIDES.put("RECORD_4", "MUSIC_DISC_CHIRP");
        OVERRIDES.put("RECORD_5", "MUSIC_DISC_FAR");
        OVERRIDES.put("RECORD_6", "MUSIC_DISC_MALL");
        OVERRIDES.put("RECORD_7", "MUSIC_DISC_MELLOHI");
        OVERRIDES.put("RECORD_8", "MUSIC_DISC_STAL");
        OVERRIDES.put("RECORD_9", "MUSIC_DISC_STRAD");
        OVERRIDES.put("RECORD_10", "MUSIC_DISC_WARD");
        OVERRIDES.put("RECORD_11", "MUSIC_DISC_11");
        OVERRIDES.put("RECORD_12", "MUSIC_DISC_WAIT");
        OVERRIDES.put("EYE_OF_ENDER", "ENDER_EYE");
        OVERRIDES.put("FIREBALL", "FIRE_CHARGE");
        OVERRIDES.put("FIREWORK_CHARGE", "FIREWORK_STAR");
        OVERRIDES.put("REDSTONE_COMPARATOR", "COMPARATOR");
        OVERRIDES.put("REDSTONE_LAMP_OFF", "REDSTONE_LAMP");
        OVERRIDES.put("PISTON_BASE", "PISTON");
        OVERRIDES.put("TRIPWIRE_HOOK", "TRIPWIRE_HOOK");
        OVERRIDES.put("GOLDEN_APPLE", "GOLDEN_APPLE");
        // MONSTER_EGG and INK_SACK are resolved specially below (see resolve()).
    }

    private static final String[] DYE_TABLE = {
        "INK_SAC", "RED_DYE", "GREEN_DYE", "COCOA_BEANS", "LAPIS_LAZULI",
        "PURPLE_DYE", "CYAN_DYE", "LIGHT_GRAY_DYE", "GRAY_DYE", "PINK_DYE",
        "LIME_DYE", "YELLOW_DYE", "LIGHT_BLUE_DYE", "MAGENTA_DYE", "ORANGE_DYE", "BONE_MEAL",
    };

    private LegacyMaterials() {}

    /** @param legacyType  the 'type' field from an itemz/*.yml entry, e.g. "WOOD_SPADE"
     *  @param damage      the legacy 'damage' sub-id (dye colour, potion id, etc.), 0 if absent
     *  @param displayHint the entry's YAML key, e.g. "2 MONSTER_EGG VILLAGER" -- used only to
     *                     resolve spawn eggs, since the legacy numeric mob ids are unreliable
     *                     to hand-transcribe correctly */
    public static Material resolve(String legacyType, int damage, String displayHint, Logger log) {
        String key = legacyType == null ? "" : legacyType.trim().toUpperCase();

        if (key.equals("INK_SACK")) {
            String modern = DYE_TABLE[Math.max(0, Math.min(15, damage))];
            return safeValueOf(modern, key, log);
        }
        if (key.equals("MONSTER_EGG")) {
            String hint = displayHint == null ? "" : displayHint.toUpperCase();
            hint = hint.replace("MONSTER_EGG", "").replaceAll("^[0-9 ]+", "").trim();
            String modern = hint.replace(" ", "_") + "_SPAWN_EGG";
            return safeValueOf(modern, key, log);
        }
        String modern = OVERRIDES.getOrDefault(key, key);
        return safeValueOf(modern, key, log);
    }

    private static Material safeValueOf(String modernName, String originalLegacyName, Logger log) {
        try {
            return Material.valueOf(modernName);
        } catch (IllegalArgumentException e) {
            if (log != null) {
                log.warning("[LOSTLootz] Could not resolve legacy material '" + originalLegacyName
                        + "' (tried '" + modernName + "') -- skipping this item. Check your itemz/ files.");
            }
            return null;
        }
    }
}
