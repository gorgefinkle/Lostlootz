package net.chestloot.plugin.legacy;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.HashMap;
import java.util.Map;

/** Decodes pre-1.9 Bukkit potion 'damage' values (bit-packed: bits 0-3 = effect id,
 *  bit 5 = tier II, bit 6 = extended, bit 14 = splash) the same way the vanilla-loot-table
 *  conversion did, then applies the result to a modern PotionMeta via the Registry API. */
public final class PotionDecoder {

    private static final Map<Integer, String> EFFECT_IDS = new HashMap<>();
    static {
        EFFECT_IDS.put(1, "regeneration"); EFFECT_IDS.put(2, "swiftness");
        EFFECT_IDS.put(3, "fire_resistance"); EFFECT_IDS.put(4, "poison");
        EFFECT_IDS.put(5, "healing"); EFFECT_IDS.put(6, "night_vision");
        EFFECT_IDS.put(8, "weakness"); EFFECT_IDS.put(9, "strength");
        EFFECT_IDS.put(10, "slowness"); EFFECT_IDS.put(12, "harming");
        EFFECT_IDS.put(14, "invisibility");
    }
    private static final Map<String, Integer> BASE_DURATION = new HashMap<>();
    static {
        BASE_DURATION.put("regeneration", 900); BASE_DURATION.put("swiftness", 3600);
        BASE_DURATION.put("fire_resistance", 3600); BASE_DURATION.put("poison", 900);
        BASE_DURATION.put("healing", 0); BASE_DURATION.put("night_vision", 3600);
        BASE_DURATION.put("weakness", 1800); BASE_DURATION.put("strength", 3600);
        BASE_DURATION.put("slowness", 1800); BASE_DURATION.put("harming", 0);
        BASE_DURATION.put("invisibility", 3600);
    }
    // (effect, amplifier, extended) -> vanilla named potion id, only where vanilla actually has one
    private static final Map<String, String> NAMED = new HashMap<>();
    static {
        NAMED.put("regeneration|0|false", "regeneration"); NAMED.put("regeneration|0|true", "long_regeneration");
        NAMED.put("regeneration|1|false", "strong_regeneration");
        NAMED.put("swiftness|0|false", "swiftness"); NAMED.put("swiftness|0|true", "long_swiftness");
        NAMED.put("swiftness|1|false", "strong_swiftness");
        NAMED.put("fire_resistance|0|false", "fire_resistance"); NAMED.put("fire_resistance|0|true", "long_fire_resistance");
        NAMED.put("poison|0|false", "poison"); NAMED.put("poison|0|true", "long_poison");
        NAMED.put("poison|1|false", "strong_poison");
        NAMED.put("healing|0|false", "healing"); NAMED.put("healing|1|false", "strong_healing");
        NAMED.put("night_vision|0|false", "night_vision"); NAMED.put("night_vision|0|true", "long_night_vision");
        NAMED.put("weakness|0|false", "weakness"); NAMED.put("weakness|0|true", "long_weakness");
        NAMED.put("strength|0|false", "strength"); NAMED.put("strength|0|true", "long_strength");
        NAMED.put("strength|1|false", "strong_strength");
        NAMED.put("slowness|0|false", "slowness"); NAMED.put("slowness|0|true", "long_slowness");
        NAMED.put("slowness|1|false", "strong_slowness");
        NAMED.put("harming|0|false", "harming"); NAMED.put("harming|1|false", "strong_harming");
        NAMED.put("invisibility|0|false", "invisibility"); NAMED.put("invisibility|0|true", "long_invisibility");
    }

    public record Decoded(String kind, boolean splash, String effect, int amplifier, int durationTicks) {}

    private PotionDecoder() {}

    public static Decoded decode(int damage) {
        boolean splash = (damage & 0x4000) != 0;
        int base = damage & ~0x4000;
        if (base == 0 || base == 8192) return new Decoded("water", splash, null, 0, 0);
        if (base == 16) return new Decoded("awkward", splash, null, 0, 0);
        if (base == 32) return new Decoded("thick", splash, null, 0, 0);
        if (base == 64) return new Decoded("mundane", splash, null, 0, 0);

        boolean extended = (damage & 0x40) != 0;
        boolean tier2 = (damage & 0x20) != 0;
        int typeId = damage & 0x0F;
        String effect = EFFECT_IDS.get(typeId);
        if (effect == null) return new Decoded("mundane", splash, null, 0, 0);
        int dur = BASE_DURATION.get(effect);
        if (extended) dur = (int) (dur * (8.0 / 3.0));
        return new Decoded("effect", splash, effect, tier2 ? 1 : 0, dur);
    }

    /** Applies the decoded potion to a PotionMeta and returns whether it should be a splash potion
     *  (caller is responsible for picking Material.POTION vs Material.SPLASH_POTION accordingly). */
    public static boolean apply(int damage, PotionMeta meta) {
        Decoded d = decode(damage);
        if (!d.kind().equals("effect")) {
            PotionType type = Registry.POTION.get(NamespacedKey.minecraft(d.kind()));
            if (type != null) meta.setBasePotionType(type);
            return d.splash();
        }
        boolean extended = d.durationTicks() > BASE_DURATION.getOrDefault(d.effect(), 0) * 1.5;
        String namedId = NAMED.get(d.effect() + "|" + d.amplifier() + "|" + extended);
        if (namedId != null) {
            PotionType type = Registry.POTION.get(NamespacedKey.minecraft(namedId));
            if (type != null) {
                meta.setBasePotionType(type);
                return d.splash();
            }
        }
        // Fallback for combos vanilla has no named potion for (e.g. amplified Invisibility)
        PotionEffectType effectType = Registry.EFFECT.get(NamespacedKey.minecraft(d.effect()));
        if (effectType != null) {
            int dur = d.durationTicks() > 0 ? d.durationTicks() : 200;
            meta.addCustomEffect(new PotionEffect(effectType, dur, d.amplifier()), true);
        }
        return d.splash();
    }
}
