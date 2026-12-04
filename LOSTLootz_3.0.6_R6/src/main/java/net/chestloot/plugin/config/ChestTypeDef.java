package net.chestloot.plugin.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One top-level entry from types.yml, e.g. "office_1". */
public class ChestTypeDef {
    public final String name;
    public final Map<String, Double> poolChances = new LinkedHashMap<>(); // pool name -> 0..1 chance
    public final int xpAmount; // parsed from "xp N {invoker}", 0 if none found
    public final List<String> otherCommands = new java.util.ArrayList<>(); // any non-xp commands, best-effort

    private static final Pattern XP_CMD = Pattern.compile("^\\s*xp\\s+(\\d+)\\s+\\{invoker}\\s*$");

    @SuppressWarnings("unchecked")
    public ChestTypeDef(String name, Map<String, Object> raw) {
        this.name = name;
        Map<String, Object> collections = (Map<String, Object>) raw.getOrDefault("collections", Map.of());
        Map<String, Object> def = (Map<String, Object>) collections.getOrDefault("default", Map.of());
        for (var e : def.entrySet()) {
            poolChances.put(e.getKey(), ((Number) e.getValue()).doubleValue());
        }

        int xp = 0;
        Map<String, Object> actions = (Map<String, Object>) raw.getOrDefault("actions", Map.of());
        List<String> commands = (List<String>) actions.getOrDefault("commands", List.of());
        for (String cmd : commands) {
            Matcher m = XP_CMD.matcher(cmd);
            if (m.matches()) {
                xp = Integer.parseInt(m.group(1));
            } else {
                otherCommands.add(cmd);
            }
        }
        this.xpAmount = xp;
    }
}
