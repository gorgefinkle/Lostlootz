package net.chestloot.plugin.resourcepacks;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Two independently hosted additive packs, loaded sequentially.
 * Never ask the client to apply MTVehicles while QualityArmory is still being
 * accepted, downloaded or reloaded; this can cause overlapping client reloads.
 */
public final class MTVPackSender implements Listener {
    private static final String OFFICIAL_PACK_URL =
            "https://mtvehicles.nl/resourcepack/MTVehicles_Pack_v0.2.3_1.21.4.zip";
    private static final String OBSOLETE_PACK_URL =
            "https://mediafilez.forgecdn.net/files/8732/996/MTVehicles_Pack_v0.2.3_1.21.4.zip";
    private static final UUID MTV_PACK_ID = UUID.nameUUIDFromBytes(
            "lostlootz:mtvehicles-resource-pack:v023".getBytes(StandardCharsets.UTF_8));
    // Must match QualityArmory 2.1.4 AdditiveStack's independent pack UUID.
    private static final UUID QA_PACK_ID = UUID.nameUUIDFromBytes(
            "qualityarmory:server-resource-pack:v1".getBytes(StandardCharsets.UTF_8));
    private static final long POST_QA_DELAY_TICKS = 80L; // apply first pack, then allow a few seconds for UI settling
    private static final long NO_QA_EVENT_FALLBACK_TICKS = 1800L; // only when QA never sent any pack event

    private final JavaPlugin plugin;
    private final AtomicBoolean running = new AtomicBoolean();
    // All collections except these volatile fields are accessed on the server thread.
    private final Set<UUID> requested = new HashSet<>();
    private final Set<UUID> sent = new HashSet<>();
    private final Set<UUID> scheduled = new HashSet<>();
    private final Set<UUID> qaTerminated = new HashSet<>();
    private final Set<UUID> qaHadEvent = new HashSet<>();
    private final Set<UUID> fallbackAllowed = new HashSet<>();
    private final Map<UUID, PlayerResourcePackStatusEvent.Status> mtvStatuses = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerResourcePackStatusEvent.Status> qaStatuses = new ConcurrentHashMap<>();
    private volatile byte[] sha1;
    private volatile String validatedUrl;
    private volatile String failure;

    public MTVPackSender(JavaPlugin plugin) { this.plugin = plugin; }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        String configured = plugin.getConfig().getString("resourcePacks.mtvehicles.url", "").trim();
        String url = (configured.isEmpty() || OBSOLETE_PACK_URL.equals(configured))
                ? OFFICIAL_PACK_URL : configured;
        if (!configured.equals(url))
            plugin.getLogger().info("Using official MTVehicles resource pack URL");
        if (!url.startsWith("https://")) {
            failure = "Set resourcePacks.mtvehicles.url to a direct HTTPS ZIP URL";
            plugin.getLogger().warning("MTVehicles pack not sent: " + failure);
            return;
        }
        CompletableFuture.runAsync(() -> resolve(url));
    }

    private void resolve(String url) {
        try {
            byte[] hash = hashZip(url);
            if (!running.get()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                sha1 = hash;
                validatedUrl = url;
                failure = null;
                plugin.getLogger().info("MTVehicles ZIP verified (sha1=" + hex(hash)
                        + "); queued additive delivery will wait for QualityArmory to finish");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    queue(p);
                    maybeSend(p);
                }
            });
        } catch (Exception ex) {
            failure = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            plugin.getLogger().warning("MTVehicles pack URL verification failed: " + failure);
        }
    }

    private static byte[] hashZip(String url) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(9000);
        connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "LOSTLootz-MTVehicles-ResourcePack/2");
        int size = 0;
        try (InputStream input = connection.getInputStream()) {
            byte[] buffer = new byte[8192];
            byte[] magic = input.readNBytes(4);
            if (!Arrays.equals(magic, new byte[]{0x50, 0x4b, 0x03, 0x04}))
                throw new IOException("response is not a ZIP");
            digest.update(magic);
            size += magic.length;
            int len;
            while ((len = input.read(buffer)) != -1) {
                size += len;
                if (size > 40_000_000) throw new IOException("pack exceeds 40MB safety limit");
                digest.update(buffer, 0, len);
            }
            if (size < 64_000) throw new IOException("ZIP unexpectedly small: " + size);
            return digest.digest();
        } finally { connection.disconnect(); }
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        // One join, one MTV request; avoid sending twice when the ZIP resolves late.
        clear(id);
        queue(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) maybeSend(p);
        }, 40L);
        if (qaInstalled()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!running.get() || !p.isOnline() || sent.contains(id)) return;
                // If QA was never asked to load at all, allow MTV after a generous timeout.
                // If QA is actively loading, NEVER interrupt it with the MTV request.
                if (!qaHadEvent.contains(id)) {
                    fallbackAllowed.add(id);
                    plugin.getLogger().info("No QualityArmory resource-pack status for " + p.getName()
                            + "; attempting MTVehicles pack after QA idle timeout");
                    maybeSend(p);
                }
            }, NO_QA_EVENT_FALLBACK_TICKS);
        }
    }

    private boolean qaInstalled() {
        return Bukkit.getPluginManager().isPluginEnabled("QualityArmory");
    }

    private void queue(Player p) {
        if (p == null || !p.isOnline()) return;
        requested.add(p.getUniqueId());
    }

    private void maybeSend(Player p) {
        if (p == null || !p.isOnline() || !running.get() || sha1 == null || validatedUrl == null) return;
        UUID id = p.getUniqueId();
        if (!requested.contains(id) || sent.contains(id) || scheduled.contains(id)) return;
        if (qaInstalled() && !qaTerminated.contains(id) && !fallbackAllowed.contains(id)) return;
        scheduled.add(id);
        // Status event is emitted only once Minecraft has finished applying QA.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            scheduled.remove(id);
            if (!running.get() || !p.isOnline() || sent.contains(id)) return;
            if (qaInstalled() && !qaTerminated.contains(id) && !fallbackAllowed.contains(id)) return;
            try {
                p.addResourcePack(MTV_PACK_ID, validatedUrl, sha1, "MTVehicles cars", false);
                sent.add(id);
                plugin.getLogger().info("MTVehicles resource pack requested for " + p.getName()
                        + " AFTER QualityArmory completed (or no QA request was observed)");
            } catch (Exception ex) {
                plugin.getLogger().warning("MTVehicles pack request failed for " + p.getName() + ": " + ex);
            }
        }, POST_QA_DELAY_TICKS);
    }

    @EventHandler public void onPackStatus(PlayerResourcePackStatusEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        PlayerResourcePackStatusEvent.Status state = event.getStatus();
        if (QA_PACK_ID.equals(event.getID())) {
            qaHadEvent.add(id);
            qaStatuses.put(id, state);
            if (isTerminal(state)) {
                qaTerminated.add(id);
                plugin.getLogger().info("QualityArmory pack reached " + state + " for "
                        + event.getPlayer().getName() + "; MTVehicles request can follow");
                queue(event.getPlayer());
                maybeSend(event.getPlayer());
            }
        } else if (MTV_PACK_ID.equals(event.getID())) {
            mtvStatuses.put(id, state);
            if (isTerminal(state))
                plugin.getLogger().info("MTVehicles pack status for " + event.getPlayer().getName() + ": " + state);
        }
    }

    private static boolean isTerminal(PlayerResourcePackStatusEvent.Status state) {
        return state == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED
                || state == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD
                || state == PlayerResourcePackStatusEvent.Status.INVALID_URL
                || state == PlayerResourcePackStatusEvent.Status.FAILED_RELOAD
                || state == PlayerResourcePackStatusEvent.Status.DECLINED
                || state == PlayerResourcePackStatusEvent.Status.DISCARDED;
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { clear(event.getPlayer().getUniqueId()); }

    private void clear(UUID id) {
        requested.remove(id); sent.remove(id); scheduled.remove(id);
        qaHadEvent.remove(id); qaTerminated.remove(id); fallbackAllowed.remove(id);
        mtvStatuses.remove(id); qaStatuses.remove(id);
    }

    public String status() {
        if (sha1 == null) return failure == null ? "MTVehicles ZIP verification in progress" : failure;
        long loaded = mtvStatuses.values().stream().filter(s -> s == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED).count();
        return "MTVehicles ZIP verified; QA-first delivery ON; MTV loaded=" + loaded
                + ", pending=" + (requested.size() - sent.size()) + ", requested=" + sent.size();
    }

    public String playerStatus(Player p) {
        UUID id = p.getUniqueId();
        String qa = qaStatuses.containsKey(id) ? qaStatuses.get(id).name()
                : qaInstalled() ? "awaiting QA event" : "QA not installed";
        String mtv = mtvStatuses.containsKey(id) ? mtvStatuses.get(id).name()
                : sent.contains(id) ? "sent, awaiting client" : requested.contains(id) ? "queued" : "not queued";
        return "Your resource packs: QualityArmory=" + qa + ", MTVehicles=" + mtv;
    }

    public void stop() {
        running.set(false);
        org.bukkit.event.HandlerList.unregisterAll(this);
        requested.clear(); sent.clear(); scheduled.clear();
        qaHadEvent.clear(); qaTerminated.clear(); fallbackAllowed.clear();
        mtvStatuses.clear(); qaStatuses.clear();
    }

    private static String hex(byte[] bytes) {
        StringBuilder str = new StringBuilder();
        for (byte b : bytes) str.append(String.format("%02x", b & 0xff));
        return str.toString();
    }
}
