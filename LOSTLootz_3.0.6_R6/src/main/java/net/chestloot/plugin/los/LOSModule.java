package net.chestloot.plugin.los;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Port of LOSTNameTags 1.0.0's per-viewer visibility semantics.
 * Original 120-block radius, 5-tick cadence, same-world/range/LOS decision ordering,
 * 16-character team names and change-only packet sending.
 */
public final class LOSModule implements Listener {
    private final JavaPlugin plugin;
    private double radiusSquared;
    private double radius;
    private long interval;
    private boolean hideOutOfRange;
    private boolean losEnabled;
    private BukkitTask task;
    private boolean losDebug;
    private boolean scoreboardDebug;
    private final Map<UUID, Map<UUID, Boolean>> visibility = new HashMap<>();
    private final Map<UUID, Set<String>> clientTeams = new HashMap<>();

    public LOSModule(JavaPlugin plugin) { this.plugin = plugin; }

    public void enable() {
        File file = new File(plugin.getDataFolder(), "los.yml");
        if (!file.exists()) {
            File previous = new File(plugin.getDataFolder().getParentFile(), "LOSTNameTags/config.yml");
            try {
                if (previous.isFile()) Files.copy(previous.toPath(), file.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                else plugin.saveResource("los.yml", false);
            } catch (IOException ex) {
                plugin.getLogger().warning("Could not import LOSTNameTags config: " + ex);
                plugin.saveResource("los.yml", false);
            }
        }
        FileConfiguration conf = YamlConfiguration.loadConfiguration(file);
        radius = conf.getDouble("los-radius", 120.0);
        interval = conf.getLong("check-interval", 5L);
        hideOutOfRange = conf.getBoolean("hide-out-of-range", true);
        losEnabled = conf.getBoolean("los-enabled", true);
        if (!Double.isFinite(radius) || radius <= 0) { radius = 120.0; plugin.getLogger().warning("Invalid los-radius; using 120.0"); }
        if (interval <= 0) { interval = 5; plugin.getLogger().warning("Invalid check-interval; using 5 ticks"); }
        radiusSquared = radius * radius;
        TeamPackets.checkAvailable();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            visibility.putIfAbsent(player.getUniqueId(), new HashMap<>());
            clientTeams.putIfAbsent(player.getUniqueId(), new HashSet<>());
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::updateVisibility, 20L, interval);
        plugin.getLogger().info("LOST enabled: radius=" + radius + ", checkInterval=" + interval +
                ", hideOutOfRange=" + hideOutOfRange + ", losEnabled=" + losEnabled +
                " (Paper 26.2 native team packets; no ProtocolLib)");
    }

    public void disable() {
        if (task != null) { task.cancel(); task = null; }
        for (Player viewer : Bukkit.getOnlinePlayers()) removeAllTeams(viewer);
        visibility.clear(); clientTeams.clear();
        HandlerList.unregisterAll(this);
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        visibility.putIfAbsent(id, new HashMap<>());
        clientTeams.putIfAbsent(id, new HashSet<>());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        visibility.remove(id);
        clientTeams.remove(id);
        String team = teamName(id);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.getUniqueId().equals(id)) continue;
            Map<UUID, Boolean> state = visibility.get(viewer.getUniqueId());
            if (state != null) state.remove(id);
            Set<String> names = clientTeams.get(viewer.getUniqueId());
            if (names != null && names.remove(team)) {
                try { TeamPackets.send(viewer, TeamPackets.remove(team)); }
                catch (Exception ex) { plugin.getLogger().warning("Failed to remove departed player's team: " + ex); }
            }
        }
    }

    /** Same 1.12.2 decision ordering. null means leave the target's team state untouched. */
    public static Boolean decision(boolean sameWorld, double distanceSquared, double radiusSquared,
                                   boolean hideOutOfRange, boolean losEnabled, boolean hasLineOfSight) {
        if (!sameWorld) return losEnabled ? Boolean.FALSE : null;
        if (distanceSquared > radiusSquared) return hideOutOfRange ? Boolean.FALSE : null;
        if (!losEnabled) return Boolean.TRUE;
        return hasLineOfSight;
    }

    private void updateVisibility() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.size() < 2) return;
        for (Player viewer : players) {
            if (!viewer.isOnline()) continue;
            Map<UUID, Boolean> state = visibility.computeIfAbsent(viewer.getUniqueId(), k -> new HashMap<>());
            clientTeams.computeIfAbsent(viewer.getUniqueId(), k -> new HashSet<>());
            for (Player target : players) {
                if (viewer.equals(target)) continue;
                boolean same = viewer.getWorld().equals(target.getWorld());
                double distanceSquared = same ? viewer.getLocation().distanceSquared(target.getLocation()) : 0;
                // Do not ray trace targets in another world, out of range, or while LOS is disabled.
                boolean needSight = same && distanceSquared <= radiusSquared && losEnabled;
                Boolean visible = decision(same, distanceSquared, radiusSquared, hideOutOfRange, losEnabled,
                        needSight && viewer.hasLineOfSight(target));
                if (visible == null) continue;
                UUID tid = target.getUniqueId();
                Boolean previous = state.get(tid);
                if (previous != null && previous.equals(visible)) continue;
                try {
                    String team = teamName(tid);
                    Set<String> names = clientTeams.get(viewer.getUniqueId());
                    boolean created = names.add(team);
                    if (created) TeamPackets.send(viewer, TeamPackets.create(team, target.getName(), visible));
                    else TeamPackets.send(viewer, TeamPackets.update(team, target.getName(), visible));
                    state.put(tid, visible);
                    if (losDebug) {
                        plugin.getLogger().info("[LOS] " + viewer.getName() + " -> " + target.getName() +
                                " = " + (visible ? "VISIBLE" : "HIDDEN") +
                                " | distance=" + (same ? Math.sqrt(distanceSquared) : "different world"));
                    }
                    if (scoreboardDebug) {
                        plugin.getLogger().info("[SCOREBOARD] " + (created ? "CREATE" : "UPDATE") +
                                " | viewer=" + viewer.getName() + " | target=" + target.getName() +
                                " | team=" + team + " | nametag=" + (visible ? "always" : "never"));
                    }
                } catch (Exception ex) {
                    plugin.getLogger().warning("LOST update " + viewer.getName() + " -> " + target.getName() + " failed: " + ex);
                }
            }
        }
    }

    private static String teamName(UUID id) { return "lost_" + id.toString().replace("-", "").substring(0, 11); }

    private void removeAllTeams(Player viewer) {
        Set<String> teams = clientTeams.get(viewer.getUniqueId());
        if (teams == null) return;
        for (String name : new HashSet<>(teams)) {
            try { TeamPackets.send(viewer, TeamPackets.remove(name)); }
            catch (Exception ex) { plugin.getLogger().warning("Could not remove team " + name + ": " + ex); }
        }
        teams.clear();
    }

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("lostnametags.debug")) {
            sender.sendMessage(ChatColor.RED + "You do not have permission to use this command."); return true;
        }
        if (args.length < 2 || !args[0].equalsIgnoreCase("debug")) {
            sender.sendMessage(ChatColor.RED + "Usage: /lost debug <los|scoreboard|off|status>"); return true;
        }
        String prefix = ChatColor.GRAY + "[" + ChatColor.AQUA + "LOST" + ChatColor.GRAY + "] ";
        switch (args[1].toLowerCase(java.util.Locale.ROOT)) {
            case "los": losDebug = true; sender.sendMessage(prefix + ChatColor.GREEN + "LOS debug logging enabled."); break;
            case "scoreboard": scoreboardDebug = true; sender.sendMessage(prefix + ChatColor.GREEN + "Scoreboard debug logging enabled."); break;
            case "off": losDebug = false; scoreboardDebug = false; sender.sendMessage(prefix + ChatColor.YELLOW + "Debug logging disabled."); break;
            case "status":
                sender.sendMessage(prefix + ChatColor.AQUA + "LOS debug: " + (losDebug ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
                sender.sendMessage(prefix + ChatColor.AQUA + "Scoreboard debug: " + (scoreboardDebug ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
                break;
            default: sender.sendMessage(ChatColor.RED + "Usage: /lost debug <los|scoreboard|off|status>"); break;
        }
        return true;
    }
}
