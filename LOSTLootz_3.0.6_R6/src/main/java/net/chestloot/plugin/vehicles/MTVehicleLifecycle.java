package net.chestloot.plugin.vehicles;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Small, no-hard-dependency bridge to MTVehicles' PUBLIC vehicle/health/deletion APIs.
 * MTV owns movement, passengers and hit-point calculation; LOSTLootz owns converting
 * zero-HP CARS to salvage sites. Never create a wreck unless MTV has deleted the
 * original license plate (prevents simultaneously usable car + free wreck).
 *
 * Requires MTVehicles config: damageEnabled=true, destructibleVehicle=false.
 * Destructible must be false because MTV would otherwise delete the car itself
 * before LOSTLootz can obtain its location, name and intact license plate.
 */
final class MTVehicleLifecycle implements Listener {
    private final JavaPlugin plugin;
    private final VehicleModule vehicles;
    private final Plugin mtv;
    private final Class<?> utils;
    private final Method getVehicle;
    private final Method deleteVehicle;
    private final Method getLocation;
    private final Method getSpawned;
    private final Method currentHealth;
    private final Object vehicleDataConfig;
    private final Map<String, Spot> pending = new HashMap<>();
    private final Set<String> processing = new HashSet<>();
    private long converts, failures;

    private record Spot(Location lastLocation, long lastSeen) {}

    MTVehicleLifecycle(JavaPlugin plugin, VehicleModule vehicles){
        this.plugin=plugin;
        this.vehicles=vehicles;
        this.mtv=Bukkit.getPluginManager().getPlugin("MTVehicles");
        Class<?> lookup=null;
        Method getter=null, deleter=null, locator=null, spawned=null, health=null;
        Object dataConfig=null;
        if(mtv!=null && mtv.isEnabled()){
            try{
                lookup=Class.forName("nl.mtvehicles.core.infrastructure.vehicle.VehicleUtils",false,mtv.getClass().getClassLoader());
                getter=lookup.getMethod("getVehicle",String.class);
                deleter=lookup.getMethod("deleteVehicle",String[].class);
                locator=lookup.getMethod("getLocation",String.class);
                spawned=lookup.getMethod("getUniqueSpawnedVehiclePlates",World.class);
                Class<?> module=Class.forName("nl.mtvehicles.core.infrastructure.modules.ConfigModule",false,mtv.getClass().getClassLoader());
                dataConfig=module.getField("vehicleDataConfig").get(null);
                if(dataConfig==null)throw new IllegalStateException("MTVehicles vehicleDataConfig was null");
                health=dataConfig.getClass().getMethod("getHealth",String.class);
            }catch(ReflectiveOperationException | RuntimeException ex){
                plugin.getLogger().warning("MTVehicles zero-health conversion unavailable: " + ex);
            }
        }
        utils=lookup;getVehicle=getter;deleteVehicle=deleter;getLocation=locator;getSpawned=spawned;currentHealth=health;vehicleDataConfig=dataConfig;
        if(available()){
            Bukkit.getPluginManager().registerEvents(this,plugin);
            // The MTV custom event is fired before its damage is applied, so check
            // the actual zero HP one tick later instead of trusting damage guesses.
            try{
                @SuppressWarnings("unchecked")
                Class<? extends Event> event=(Class<? extends Event>)Class.forName(
                    "nl.mtvehicles.core.events.VehicleDamageEvent",false,mtv.getClass().getClassLoader());
                Bukkit.getPluginManager().registerEvent(event,this,EventPriority.MONITOR,(listener,e)->{
                    try{
                        String license=(String)e.getClass().getMethod("getLicensePlate").invoke(e);
                        if(license!=null && !license.isBlank()){
                            remember(license);
                            scheduleCheck(license);
                        }
                    }catch(ReflectiveOperationException ignored){}
                },plugin,true);
            }catch(ReflectiveOperationException ex){
                plugin.getLogger().warning("MTVehicles damage event listener unavailable, using entity hit + periodic health checks: " + ex);
            }
            // Covers fall/explosion/fire damage that doesn't produce a player hit.
            // Only inspect nearby loaded entities, never force world generation.
            Bukkit.getScheduler().runTaskTimer(plugin,this::scanNearPlayers,40L,60L);
            plugin.getLogger().info("MTVehicles zero-health salvage bridge initialized. " + status());
        }
    }
    private boolean available(){
        return getVehicle!=null && deleteVehicle!=null && getLocation!=null && getSpawned!=null
                && currentHealth!=null && vehicleDataConfig!=null && mtv!=null && mtv.isEnabled();
    }
    /** Get real positions from MTVehicles rather than guessing armorstand name format. */
    private void remember(String license){
        if(!available())return;
        try{
            Object v=getLocation.invoke(null,license);
            if(v instanceof Location pos && pos.getWorld()!=null)
                pending.put(license,new Spot(pos.clone(),System.currentTimeMillis()));
        }catch(ReflectiveOperationException | RuntimeException ignored){}
    }
    private void scheduleCheck(String license){
        Bukkit.getScheduler().runTaskLater(plugin,()->checkHealth(license),1L);
    }
    private void scanNearPlayers(){
        if(!available())return;
        try{
            Map<World,java.util.List<Player>> watchers=new HashMap<>();
            for(Player p:Bukkit.getOnlinePlayers()) watchers.computeIfAbsent(p.getWorld(),w->new java.util.ArrayList<>()).add(p);
            for(var entry:watchers.entrySet()){
                Object plates=getSpawned.invoke(null,entry.getKey());
                if(!(plates instanceof Iterable<?> iterable))continue;
                for(Object value:iterable){
                    if(!(value instanceof String license)||license.isBlank())continue;
                    remember(license);
                    Spot spot=pending.get(license);
                    if(spot==null||spot.lastLocation()==null)continue;
                    boolean nearby=false;
                    for(Player p:entry.getValue())if(p.getLocation().distanceSquared(spot.lastLocation())<=96*96){nearby=true;break;}
                    if(nearby)checkHealth(license);
                }
            }
        }catch(ReflectiveOperationException | RuntimeException ex){
            if(failures++<3)plugin.getLogger().warning("MTVehicles current-health poll failed: "+ex);
        }
        long cutoff=System.currentTimeMillis()-120_000L;
        pending.entrySet().removeIf(e->e.getValue().lastSeen()<cutoff);
    }
    private void checkHealth(String license){
        if(!available() || processing.contains(license))return;
        Spot saved=pending.get(license);
        if(saved==null)return;
        try{
            Object car=getVehicle.invoke(null,license);
            if(car==null){pending.remove(license);return;}
            String vehicleType=String.valueOf(car.getClass().getMethod("getVehicleType").invoke(car)).toUpperCase(java.util.Locale.ROOT);
            boolean helicopter=vehicleType.equals("HELICOPTER");
            if(!helicopter && !vehicleType.equals("CAR"))return;
            // Vehicle.getHealth() can be a configured/base value. The data config
            // tracks the actual health of this specific licensed vehicle.
            double health=((Number)currentHealth.invoke(vehicleDataConfig,license)).doubleValue();
            if(health>0)return;
            remember(license); // last real position immediately before deletion
            Spot updated=pending.getOrDefault(license,saved);
            Location position=onGround(updated.lastLocation(),helicopter);
            if(position==null)return; // Can't create a floating or terrain-destroying wreck.
            boolean plotWorld = updated.lastLocation() != null
                    && updated.lastLocation().getWorld() != null
                    && "PlotWorld".equalsIgnoreCase(updated.lastLocation().getWorld().getName());
            String originalName=String.valueOf(car.getClass().getMethod("getName").invoke(car));
            if(originalName==null || originalName.isBlank() || originalName.equals("null"))originalName=null;
            String kind=helicopter?"helicopter":kindFor(originalName);
            processing.add(license);
            // Public API atomically despawns the actual MTVehicle and deletes its
            // database record. If this fails, NEVER create a second lootable car.
            try{
                deleteVehicle.invoke(null,(Object)new String[]{license});
                if(getVehicle.invoke(null,license)!=null){
                    failures++;
                    plugin.getLogger().warning("MTVehicles delete did not remove car " + license + "; refusing duplicate wreck");
                    return;
                }
                if (!plotWorld) vehicles.createWreck(position,kind,false,originalName);
                converts++;
                pending.remove(license);
                if (plotWorld) {
                    plugin.getLogger().info("MTVehicle " + license + " destroyed in PlotWorld; salvage wreck suppressed.");
                } else {
                    plugin.getLogger().info("MTVehicle " + license + " destroyed -> repairable " + kind + " wreck at "
                            + position.getBlockX()+","+position.getBlockY()+","+position.getBlockZ());
                }
            }finally{processing.remove(license);}
        }catch(ReflectiveOperationException | RuntimeException ex){
            failures++;
            pending.remove(license);
            plugin.getLogger().warning("Failed to convert zero-HP MTVehicle " + license + "; inspect MTVehicles config (damageEnabled=true, destructibleVehicle=false). Cause: " + ex);
        }
    }
    private Location onGround(Location saved,boolean helicopter){
        if(saved==null || saved.getWorld()==null)return null;
        World world=saved.getWorld();
        int bx=saved.getBlockX(), bz=saved.getBlockZ();
        if(!world.isChunkLoaded(bx>>4,bz>>4))return null;
        int from=Math.min(world.getMaxHeight()-5,saved.getBlockY()+3);
        // A helicopter may fail while airborne. Search farther downward than a
        // road vehicle, but only inside its already-loaded chunk; never load terrain.
        int search=helicopter?128:8;
        int to=Math.max(world.getMinHeight()+1,saved.getBlockY()-search);
        for(int y=from;y>=to;y--){
            if(!world.getBlockAt(bx,y,bz).getType().isSolid())continue;
            if(!world.getBlockAt(bx,y+1,bz).isPassable())continue;
            Location center=new Location(world,bx+.5,y+1,bz+.5,saved.getYaw(),0);
            return center;
        }
        return null;
    }
    private String kindFor(String name){
        String s=name==null?"":name.toLowerCase(java.util.Locale.ROOT);
        if(s.matches(".*(pickup|truck|jeep|land rover|suv|hummer).*"))return "pickup";
        if(s.matches(".*(van|bus|ambulance|transit|transport).*"))return "van";
        if(s.matches(".*(sport|race|ferrari|lamborghini|porsche|supercar).*"))return "sport";
        return "sedan";
    }
    String status(){
        if(!available())return "MTVehicles destruction bridge=unavailable (check MTVehicles version/loading)";
        File file=new File(mtv.getDataFolder(),"config.yml");
        if(!file.isFile())return "MTVehicles destruction bridge=ready; MTVehicles config not yet created";
        YamlConfiguration config=YamlConfiguration.loadConfiguration(file);
        boolean enabled=config.getBoolean("damageEnabled",false);
        boolean nativeDelete=config.getBoolean("destructibleVehicle",false);
        return "MTVehicles damageEnabled="+enabled+", destructibleVehicle="+nativeDelete
          +" (required true/false), working-to-wreck conversions="+converts+", failures="+failures
          +(enabled&&!nativeDelete?" [READY]":" [CONFIG CHANGE REQUIRED]");
    }
}
