package net.chestloot.plugin.config;

import java.util.List;
import java.util.Map;

/** Mirrors one entry from an itemz/*.yml file, e.g.:
 *    "2 Interrogation Spade":
 *      chance: 100
 *      min: 1
 *      max: 1
 *      iteminfo: { type: WOOD_SPADE, meta: { display-name: '&6&oInterrogation Spade', ... } }
 */
public class PoolItem {
    public final String key;          // the YAML key, e.g. "2 Interrogation Spade" -- also used
                                       // to resolve MONSTER_EGG spawn eggs, see LegacyMaterials
    public final double chancePercent; // 0-100, independent per-item chance
    public final int min;
    public final int max;
    public final String legacyType;
    public final int damage;
    public final int minDamage;
    public final int maxDamage;
    public final String displayName;   // may be null
    public final List<String> lore;    // may be null
    public final Map<String, Integer> enchants; // legacy enchant name -> level, may be null
    public final Integer repairCost;   // may be null
    public final Map<String,Integer> storedEnchants;
    public final String bookTitle,bookAuthor;
    public final List<String> bookPages;
    public final Map<String,Object> leatherColor;
    public final List<Map<String,Object>> fireworkEffects;
    public final int fireworkPower;

    @SuppressWarnings("unchecked")
    public PoolItem(String key, Map<String, Object> entry) {
        this.key = key;
        this.chancePercent = num(entry.getOrDefault("chance", 100));
        this.min = (int) num(entry.getOrDefault("min", 1));
        this.max = (int) num(entry.getOrDefault("max", 1));

        Map<String, Object> info = (Map<String, Object>) entry.getOrDefault("iteminfo", Map.of());
        this.legacyType = String.valueOf(info.getOrDefault("type", "AIR"));
        this.damage = (int) num(info.getOrDefault("damage", 0));
        this.minDamage=(int)num(entry.getOrDefault("mindamage", 0));
        this.maxDamage=(int)num(entry.getOrDefault("maxdamage", 0));

        Map<String, Object> meta = (Map<String, Object>) info.getOrDefault("meta", Map.of());
        this.displayName = meta.containsKey("display-name") ? String.valueOf(meta.get("display-name")) : null;
        this.lore = meta.containsKey("lore") ? (List<String>) meta.get("lore") : null;
        this.enchants = meta.containsKey("enchants")
                ? castEnchants((Map<String, Object>) meta.get("enchants")) : null;
        this.repairCost = meta.containsKey("repair-cost") ? (int) num(meta.get("repair-cost")) : null;
        this.storedEnchants=meta.containsKey("stored-enchants")?castEnchants((Map<String,Object>)meta.get("stored-enchants")):Map.of();
        this.bookTitle=meta.containsKey("title")?String.valueOf(meta.get("title")):null;
        this.bookAuthor=meta.containsKey("author")?String.valueOf(meta.get("author")):null;
        this.bookPages=meta.containsKey("pages")?(List<String>)meta.get("pages"):List.of();
        this.leatherColor=meta.containsKey("color")?(Map<String,Object>)meta.get("color"):Map.of();
        this.fireworkEffects=meta.containsKey("firework-effects")?(List<Map<String,Object>>)meta.get("firework-effects"):List.of();
        this.fireworkPower=meta.containsKey("power")?(int)num(meta.get("power")):1;
    }

    private static Map<String, Integer> castEnchants(Map<String, Object> raw) {
        Map<String, Integer> out = new java.util.HashMap<>();
        for (var e : raw.entrySet()) out.put(e.getKey(), (int) num(e.getValue()));
        return out;
    }

    private static double num(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        return Double.parseDouble(String.valueOf(o));
    }
}
