package net.chestloot.plugin;

import net.chestloot.plugin.config.LootConfig;
import net.chestloot.plugin.los.LOSModule;
import net.chestloot.plugin.cities.CityLimitsModule;
import net.chestloot.plugin.party.PartyModule;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import net.chestloot.plugin.vehicles.VehicleModule;
import net.chestloot.plugin.resourcepacks.MTVPackSender;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

public final class LostLootzPlugin extends JavaPlugin implements Listener {
    private ChestListener listener;
    private LOSModule los;
    private CityLimitsModule cityLimits;
    private PartyModule parties;
    private boolean lootEnabled;
    private LootConfig lootTables;
    private VehicleModule vehicleModule;
    private MTVPackSender mtvPackSender;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // R30s stored 120 as its default. Upgrade that old value to 250
        // without overwriting other settings or intentional custom radii.
        if(Math.abs(getConfig().getDouble("playerProximity.radiusBlocks",250.0)-120.0)<0.0001){
            getConfig().set("playerProximity.radiusBlocks",250);
            saveConfig();
            getLogger().info("Upgraded proximity detection radius from 120 to 250 blocks");
        }
        // R30u shipped with 'closest' as the default in saved config.yml.
        // Update that legacy server default once; do not override a player's
        // explicit /proximity choice in player-proximity.yml. An admin can
        // still choose a different global default after this migration.
        if(!getConfig().getBoolean("playerProximity.r30vDefaultMigrated",false)){
            if("closest".equalsIgnoreCase(getConfig().getString("playerProximity.mode","individual"))){
                getConfig().set("playerProximity.mode","individual");
                getLogger().info("Changed default proximity HUD from closest to individual");
            }
            getConfig().set("playerProximity.r30vDefaultMigrated",true);
            saveConfig();
        }
        if (!getDataFolder().isDirectory() && !getDataFolder().mkdirs()) {
            getLogger().severe("Could not create plugin data directory");
        }
        if (getConfig().getBoolean("resourcePacks.mtvehicles.enabled", true)) {
            mtvPackSender = new MTVPackSender(this);
            mtvPackSender.start();
        }
        if (getConfig().getBoolean("vehicles.enabled", true)) {
            try {vehicleModule=new VehicleModule(this);}
            catch(Exception | LinkageError ex){getLogger().severe("Vehicle module could not start: "+ex);vehicleModule=null;}
        }
        if(getCommand("lostvehicle")!=null)getCommand("lostvehicle").setExecutor((sender,cmd,label,args) -> {
            if(vehicleModule==null){sender.sendMessage("Vehicle module is disabled.");return true;}
            return vehicleModule.command(sender,args);
        });
        lootEnabled = getConfig().getBoolean("modules.loot", true);
        if (lootEnabled) registerLoot();
        if (getConfig().getBoolean("modules.los", true)) {
            try {
                los = new LOSModule(this);
                los.enable();
            } catch (Exception | LinkageError ex) {
                getLogger().severe("LOS module failed to start; loot remains enabled: " + ex);
                los = null;
            }
        }
        if(getConfig().getBoolean("playerProximity.disableVanillaLocatorBar",true)){
            for(World world:Bukkit.getWorlds())disableLocatorBar(world);
            Bukkit.getPluginManager().registerEvents(this,this);
        }
        if(getConfig().getBoolean("party.enabled",true)){
            try{parties=new PartyModule(this);}
            catch(Exception ex){getLogger().severe("Party module failed: "+ex);parties=null;}
        }
        if(getCommand("party")!=null)getCommand("party").setExecutor((sender,cmd,label,args)->{
            if(parties==null){sender.sendMessage("Party module is disabled.");return true;}
            return parties.command(sender,args);
        });
        if (getConfig().getBoolean("modules.cityNames",true)) {
            try { cityLimits=new CityLimitsModule(this,parties);cityLimits.enable(); }
            catch(Exception ex) {getLogger().severe("City name module failed: "+ex);cityLimits=null;}
        }
        if (getCommand("proximity") != null) {
            getCommand("proximity").setExecutor((sender,cmd,label,args)->{
                if(cityLimits==null){sender.sendMessage("Proximity HUD is disabled.");return true;}
                return cityLimits.proximityCommand(sender,args);
            });
            getCommand("proximity").setTabCompleter((sender,cmd,label,args)->{
                if(args.length!=1)return java.util.List.of();
                return java.util.List.of("closest","combined","individual","status").stream()
                    .filter(x->x.startsWith(args[0].toLowerCase(java.util.Locale.ROOT))).toList();
            });
        }
        if (getCommand("cityname") != null) getCommand("cityname").setExecutor((sender,cmd,label,args) -> {
            if(cityLimits==null){sender.sendMessage("City names are not enabled.");return true;}
            return cityLimits.command(sender,args);
        });
        if (getCommand("lost") != null) getCommand("lost").setExecutor((sender, cmd, label, args) -> {
            if (los == null) { sender.sendMessage("LOS module is disabled or failed to initialize."); return true; }
            return los.onCommand(sender, cmd, label, args);
        });
        getLogger().info("LOSTLootz enabled: loot=" + lootEnabled + ", LOS=" + (los != null));
    }

    private void disableLocatorBar(World world) {
        // Vanilla locator bar replaces/overlays the XP area; do not modify actual XP.
        if(!Boolean.FALSE.equals(world.getGameRuleValue(GameRules.LOCATOR_BAR)))
            world.setGameRule(GameRules.LOCATOR_BAR,Boolean.FALSE);
    }
    @EventHandler public void worldLoaded(WorldLoadEvent event){
        if(getConfig().getBoolean("playerProximity.disableVanillaLocatorBar",true))disableLocatorBar(event.getWorld());
    }

    private void registerLoot() {
        LootConfig config = LootConfig.load(getDataFolder(), getLogger());
        lootTables = config;
        if (config.chestTypes.isEmpty() || config.pools.isEmpty()) {
            getLogger().severe("Loot module cannot start with empty tables. Data preserved; check types.yml and itemz/.");
            listener = null; return;
        }
        listener = new ChestListener(this, config, vehicleModule);
        getServer().getPluginManager().registerEvents(listener, this);
    }

    /** Public optional integration used by DeadStreets crawler death loot. Returns one authentic LOSTLootz vehicle salvage item, or null when vehicle loot is disabled. */
    public org.bukkit.inventory.ItemStack createCrawlerSalvageDrop() {
        if (vehicleModule == null || !vehicleModule.isEnabled()) return null;
        return vehicleModule.crawlerSalvageDrop();
    }

    @Override
    public void onDisable() {
        if (mtvPackSender != null) { mtvPackSender.stop(); mtvPackSender = null; }
        if (cityLimits != null) {cityLimits.disable();cityLimits=null;}
        if (parties != null) {parties.disable();parties=null;}
        if (los != null) { los.disable(); los = null; }
        if (listener != null) { HandlerList.unregisterAll(listener); listener = null; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("lostlootz") && !command.getName().equalsIgnoreCase("chestloot")) return false;
        if (!sender.hasPermission("chestloot.admin")) {
            sender.sendMessage("You do not have permission to use this command."); return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("packstatus")) {
            sender.sendMessage("MTVehicles server pack: " + (mtvPackSender==null ? "disabled" : mtvPackSender.status()));
            if (mtvPackSender != null && sender instanceof org.bukkit.entity.Player player) sender.sendMessage(mtvPackSender.playerStatus(player));
            sender.sendMessage("QualityArmory installed: " + (Bukkit.getPluginManager().isPluginEnabled("QualityArmory") ? "yes (install the matching additive-pack JAR)" : "no"));
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("debug")) {
            ArmoryDiagnostics.run(this,sender,lootTables,args);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!lootEnabled) { sender.sendMessage("LOSTLootz loot module is disabled in config.yml."); return true; }
            if (listener != null) { HandlerList.unregisterAll(listener); listener = null; }
            registerLoot();
            sender.sendMessage("LOSTLootz loot tables reloaded.");
            return true;
        }
        sender.sendMessage("Usage: /lostlootz <reload|packstatus|debug armory|debug chest [type] [rolls]>");
        return true;
    }
}
