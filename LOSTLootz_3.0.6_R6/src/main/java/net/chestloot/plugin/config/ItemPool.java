package net.chestloot.plugin.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One itemz/*.yml file (e.g. food_1.yml) -- a flat list of independently-rolled items. */
public class ItemPool {
    public final String name; // file name without .yml, e.g. "food_1"
    public final List<PoolItem> items;

    @SuppressWarnings("unchecked")
    public ItemPool(String name, Map<String, Object> raw) {
        this.name = name;
        this.items = new ArrayList<>();
        if (raw == null) return;
        for (var e : raw.entrySet()) {
            items.add(new PoolItem(String.valueOf(e.getKey()), (Map<String, Object>) e.getValue()));
        }
    }
}
