package net.chestloot.plugin.config;

import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

/** Loads your existing types.yml + itemz/ or items/ folders, from the plugin's data folder:
 *    plugins/LOSTLootz/types.yml
 *    plugins/LOSTLootz/itemz/*.yml
 */
public class LootConfig {
    public final Map<String, ChestTypeDef> chestTypes = new LinkedHashMap<>();
    public final Map<String, ItemPool> pools = new LinkedHashMap<>();

    @SuppressWarnings("unchecked")
    public static LootConfig load(File dataFolder, Logger log) {
        LootConfig cfg = new LootConfig();
        Yaml yaml = new Yaml();

        File typesFile = new File(dataFolder, "types.yml");
        if (!typesFile.exists()) {
            log.severe("[LOSTLootz] types.yml not found in " + dataFolder + " -- copy your existing file there.");
            return cfg;
        }
        try (FileInputStream in = new FileInputStream(typesFile)) {
            Map<String, Object> raw = yaml.load(in);
            if (raw == null) throw new IllegalArgumentException("types.yml is empty");
            for (var e : raw.entrySet()) {
                String label=e.getKey().trim().toLowerCase(java.util.Locale.ROOT);
                cfg.chestTypes.put(label, new ChestTypeDef(label, (Map<String, Object>) e.getValue()));
            }
        } catch (Exception e) {
            log.severe("[LOSTLootz] Failed to read types.yml: " + e.getMessage());
        }

        File itemzDir = new File(dataFolder, "itemz");
        if (!itemzDir.isDirectory()) itemzDir = new File(dataFolder, "items");
        if (!itemzDir.isDirectory()) {
            log.severe("[LOSTLootz] itemz/ folder not found in " + dataFolder + " -- copy your existing folder there.");
            return cfg;
        }
        File[] files = itemzDir.listFiles((d, n) -> n.toLowerCase().endsWith(".yml"));
        if (files != null) java.util.Arrays.sort(files, java.util.Comparator.comparing(File::getName));
        if (files != null) {
            for (File f : files) {
                String slug = f.getName().substring(0, f.getName().length() - 4).trim().toLowerCase().replace(" ", "_");
                try (FileInputStream in = new FileInputStream(f)) {
                    Map<String, Object> raw = yaml.load(in);
                    cfg.pools.put(slug, new ItemPool(slug, raw));
                } catch (Exception e) {
                    log.warning("[LOSTLootz] Failed to read " + f.getName() + ": " + e.getMessage());
                }
            }
        }

        log.info("[LOSTLootz] Loaded " + cfg.chestTypes.size() + " chest types, " + cfg.pools.size() + " item pools.");
        return cfg;
    }
}
