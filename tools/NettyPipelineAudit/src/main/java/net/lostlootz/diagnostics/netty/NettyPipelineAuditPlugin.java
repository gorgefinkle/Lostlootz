package net.lostlootz.diagnostics.netty;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class NettyPipelineAuditPlugin extends JavaPlugin implements Listener, CommandExecutor {

    private static final String[] WATCHED_PLUGINS = {
            "MTVehicles", "BetterModel", "CraftEngine", "ResourcePackManager",
            "LodServerSupport", "ProtocolLib", "PacketEvents"
    };

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("nettyaudit") != null) {
            getCommand("nettyaudit").setExecutor(this);
        }

        getLogger().info("Read-only Netty audit enabled.");
        getLogger().info("Server=" + Bukkit.getName() + " | " + Bukkit.getVersion()
                + " | Java=" + System.getProperty("java.version"));
        for (String pluginName : WATCHED_PLUGINS) {
            Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
            getLogger().info("Plugin " + pluginName + "="
                    + (plugin == null ? "NOT INSTALLED" : plugin.getDescription().getVersion()
                    + (plugin.isEnabled() ? " (enabled)" : " (disabled)")));
        }
    }

    @Override
    public void onDisable() {
        getLogger().info("Read-only Netty audit disabled.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoinLowest(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Object channel = captureChannel(player, "join/LOWEST");
        if (channel == null) return;

        dumpChannel(player.getName(), channel, "join/LOWEST");
        scheduleDump(player.getName(), channel, 1);
        scheduleDump(player.getName(), channel, 5);
        scheduleDump(player.getName(), channel, 20);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoinNormal(PlayerJoinEvent event) {
        dumpPlayer(event.getPlayer(), "join/NORMAL");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoinHighest(PlayerJoinEvent event) {
        dumpPlayer(event.getPlayer(), "join/HIGHEST");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoinMonitor(PlayerJoinEvent event) {
        dumpPlayer(event.getPlayer(), "join/MONITOR");
    }

    private void scheduleDump(String playerName, Object channel, long delayTicks) {
        BukkitTask ignored = Bukkit.getScheduler().runTaskLater(
                this,
                () -> dumpChannel(playerName, channel, "join/+" + delayTicks + "t"),
                delayTicks
        );
    }

    private void dumpPlayer(Player player, String phase) {
        Object channel = captureChannel(player, phase);
        if (channel != null) dumpChannel(player.getName(), channel, phase);
    }

    private Object captureChannel(Player player, String phase) {
        try {
            Object serverPlayer = invoke(player, "getHandle");
            Object gameListener = readField(serverPlayer, "connection");
            Object networkConnection = readField(gameListener, "connection");
            return readField(networkConnection, "channel");
        } catch (Throwable error) {
            getLogger().warning("SNAPSHOT player=" + player.getName() + " phase=" + phase
                    + " channel-resolution=FAILED cause=" + rootCause(error));
            return null;
        }
    }

    private void dumpChannel(String playerName, Object channel, String phase) {
        try {
            Object pipeline = invoke(channel, "pipeline");
            @SuppressWarnings("unchecked")
            List<String> names = (List<String>) invoke(pipeline, "names");
            @SuppressWarnings("unchecked")
            Map<String, Object> handlers = (Map<String, Object>) invoke(pipeline, "toMap");

            List<String> typed = new ArrayList<>();
            List<String> connectionHandlers = new ArrayList<>();
            for (Map.Entry<String, Object> entry : handlers.entrySet()) {
                String type = entry.getValue().getClass().getName();
                typed.add(entry.getKey() + "=" + type);
                if (type.equals("net.minecraft.network.Connection")
                        || type.endsWith(".network.Connection")
                        || entry.getKey().equals("packet_handler")) {
                    connectionHandlers.add(entry.getKey() + "=" + type);
                }
            }

            Object active = invoke(channel, "isActive");
            getLogger().info("SNAPSHOT player=" + playerName + " phase=" + phase
                    + " channelId=" + Integer.toHexString(System.identityHashCode(channel))
                    + " active=" + active
                    + " packet_handler=" + names.contains("packet_handler")
                    + " connectionHandlers=" + connectionHandlers);
            getLogger().info("PIPELINE player=" + playerName + " phase=" + phase + " " + typed);
        } catch (Throwable error) {
            getLogger().warning("SNAPSHOT player=" + playerName + " phase=" + phase
                    + " pipeline-read=FAILED cause=" + rootCause(error));
        }
    }

    private static Object invoke(Object target, String methodName) throws Exception {
        if (target == null) throw new IllegalStateException("Cannot call " + methodName + " on null");
        Method method = target.getClass().getMethod(methodName);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static Object readField(Object target, String fieldName) throws Exception {
        if (target == null) throw new IllegalStateException("Cannot read " + fieldName + " from null");
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(fieldName);
                field.setAccessible(true);
                Object value = field.get(target);
                if (value == null) {
                    throw new IllegalStateException(type.getName() + "." + fieldName + " is null");
                }
                return value;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(target.getClass().getName() + "." + fieldName);
    }

    private static String rootCause(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        return current.getClass().getName() + ": " + current.getMessage();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("nettyaudit.use")) {
            sender.sendMessage("You do not have permission.");
            return true;
        }

        if (args.length > 0) {
            Player player = Bukkit.getPlayerExact(args[0]);
            if (player == null) {
                sender.sendMessage("Player is not online: " + args[0]);
            } else {
                dumpPlayer(player, "command");
                sender.sendMessage("Netty pipeline snapshot written to console for " + player.getName() + ".");
            }
            return true;
        }

        if (sender instanceof Player player) {
            dumpPlayer(player, "command");
            sender.sendMessage("Netty pipeline snapshot written to console for " + player.getName() + ".");
        } else {
            for (Player player : Bukkit.getOnlinePlayers()) dumpPlayer(player, "command");
            sender.sendMessage("Netty pipeline snapshots written to console for all online players.");
        }
        return true;
    }
}
