package net.chestloot.plugin.vehicles;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;
import org.joml.Quaternionf;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ArmorStand;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.World;
import org.bukkit.Chunk;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.block.Block;
import java.util.HashMap;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.Plugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.SplittableRandom;
import java.util.logging.Level;

/** LOSTLootz vehicle crafting, renewable loot, and placed salvage sites.
 * MTVehicles receives direct vehicle-spawn requests only after a successful rebuild.
 * An incomplete/absent MTVehicles installation can never destroy crafted materials.
 */
public final class VehicleModule implements Listener {
    private final JavaPlugin plugin;
    private final NamespacedKey itemKey, wreckKind, wreckUntil, wreckVisual, wreckVisualVersion, wreckFacing, wreckHealth, wreckMaxHealth, wreckExactModel, wreckRepairCost;
    private final Map<UUID, Long> recentWreckHits = new HashMap<>();
    private boolean loggedMissingHelicopterRotor;
    // Optional subsystems are deliberately isolated: a scanner or MTVehicles API
    // incompatibility must not disable crafting, repairs, manual wrecks, or loot.
    private MTVehicleLifecycle vehicleLifecycle;
    private VehicleWreckSpawner wreckSpawner;
    private MTVehiclesFuelBridge fuelBridge;
    private static final String[] MODEL_KINDS={"sedan","pickup","van","sport","helicopter"};
    private static final String[] REPAIR_PART_ORDER={"engine","wheels","battery","chassis"};
    private static final int[][] CAR_REPAIR_PROFILES={
        {1,1,1,0}, {1,2,1,0}, {2,1,1,0}, {1,1,2,0},
        {1,2,1,1}, {2,2,1,1}, {1,1,1,2}
    };
    private static final int[][] HELICOPTER_REPAIR_PROFILES={
        {1,0,1,1}, {2,0,1,1}, {1,0,2,1}, {1,0,1,2}
    };

    public VehicleModule(JavaPlugin plugin) {
        this.plugin=plugin;
        itemKey=new NamespacedKey(plugin,"vehicle_component");
        wreckKind=new NamespacedKey(plugin,"derelict_kind");
        wreckUntil=new NamespacedKey(plugin,"derelict_cooldown_ms");
        wreckVisual=new NamespacedKey(plugin,"derelict_visual_link");
        wreckVisualVersion=new NamespacedKey(plugin,"derelict_visual_revision");
        wreckFacing=new NamespacedKey(plugin,"derelict_facing_yaw");
        wreckHealth=new NamespacedKey(plugin,"derelict_health");
        wreckMaxHealth=new NamespacedKey(plugin,"derelict_max_health");
        wreckExactModel=new NamespacedKey(plugin,"derelict_mtv_exact_model");
        wreckRepairCost=new NamespacedKey(plugin,"derelict_repair_cost");
        if(!plugin.getConfig().getBoolean("vehicles.enabled",true)){
            wreckSpawner=null;
            vehicleLifecycle=null;
            fuelBridge=null;
            plugin.getLogger().info("Vehicle module disabled by vehicles.enabled=false.");
            return;
        }
        // MTVehicles uses a full-sized ArmorStand helmet at the parking surface.
        // Do not migrate legacy ItemDisplay modelYOffset to another guessed value:
        // those values apply to a DIFFERENT renderer and are intentionally ignored.
        if (plugin.getConfig().getDouble("vehicles.wreckDisplay.modelYOffset", 0) != 0) {
            plugin.getLogger().info("Vehicle skins now use native MTVehicles armor-stand rendering at the marked ground surface; legacy modelYOffset is ignored. Optional fine-tuning: /lostvehicle visuals height <delta> (default 0).");
        }

        // Core vehicle behavior is initialized first. Neither the R6 helipad scanner
        // nor the optional MTVehicles reflection bridge is allowed to abort it.
        registerRecipes();
        plugin.getServer().getPluginManager().registerEvents(this,plugin);

        try {
            wreckSpawner=new VehicleWreckSpawner(plugin,this);
            plugin.getLogger().info("Vehicle wreck scanner initialized.");
        } catch (Exception | LinkageError ex) {
            wreckSpawner=null;
            plugin.getLogger().log(Level.SEVERE,
                "Vehicle wreck scanner failed to initialize; crafting, repairs, manual wrecks, and vehicle loot remain enabled.", ex);
        }

        try {
            vehicleLifecycle=new MTVehicleLifecycle(plugin,this);
        } catch (Exception | LinkageError ex) {
            vehicleLifecycle=null;
            plugin.getLogger().log(Level.SEVERE,
                "MTVehicles destruction bridge failed to initialize; LOSTLootz vehicle crafting, wrecks, and repairs remain enabled.", ex);
        }

        try {
            fuelBridge=new MTVehiclesFuelBridge(plugin);
            if(!fuelBridge.available())plugin.getLogger().warning("Ordinary furnace-fuel integration unavailable; repairs and wreck scanning remain enabled.");
        } catch (Exception | LinkageError ex) {
            fuelBridge=null;
            plugin.getLogger().log(Level.WARNING,
                "Ordinary furnace-fuel integration failed to initialize; vehicle repairs and wreck scanning remain enabled.", ex);
        }

        // Previously scanned chunks are never visited by the natural scanner again;
        // migrate their EXISTING visuals independently, without new wreck generation.
        Bukkit.getScheduler().runTaskLater(plugin, this::scheduleLoadedVisualMigration, 80L);
        plugin.getLogger().info("Vehicle crafting/loot enabled. scanner=" + (wreckSpawner!=null)
            + ", MTVehicles=" + (mtvReady()?"found":"not loaded: recipes and loot still available")
            + ", destruction bridge=" + (vehicleLifecycle!=null));
    }

    public boolean isEnabled(){return plugin.getConfig().getBoolean("vehicles.enabled",true);}
    NamespacedKey wreckKey(){return wreckKind;}
    private boolean mtvReady(){return plugin.getServer().getPluginManager().isPluginEnabled("MTVehicles");}

    public ItemStack component(String id){
        Material material=switch(id){
            case "chassis"->Material.MINECART;
            case "engine"->Material.PISTON;
            case "wheels"->Material.BLACK_WOOL;
            case "battery"->Material.REDSTONE_BLOCK;
            case "kit_sedan"->Material.PAPER;
            case "kit_pickup"->Material.PAPER;
            case "kit_van"->Material.PAPER;
            case "kit_sport"->Material.PAPER;
            default->throw new IllegalArgumentException(id);
        };
        ItemStack stack=new ItemStack(material);
        ItemMeta meta=stack.getItemMeta();
        meta.getPersistentDataContainer().set(itemKey,PersistentDataType.STRING,id);
        String label=switch(id){
            case "chassis"->"Salvaged Chassis";
            case "engine"->"Rebuilt Engine";
            case "wheels"->"Set of Car Wheels";
            case "battery"->"Car Battery";
            default->"Vehicle Kit: " + id.substring(4).toUpperCase(Locale.ROOT);
        };
        meta.displayName(Component.text(label));
        meta.lore(switch(id){
            case "chassis" -> List.of(
                Component.text("VEHICLE REPAIR PART"),
                Component.text("Use to assemble vehicle kits or repair a broken helicopter's airframe.")
            );
            case "engine" -> List.of(
                Component.text("VEHICLE REPAIR PART"),
                Component.text("Use this part to repair the engine of a broken vehicle.")
            );
            case "wheels" -> List.of(
                Component.text("VEHICLE REPAIR PART"),
                Component.text("Use these wheel sets to repair a broken car's wheel assemblies.")
            );
            case "battery" -> List.of(
                Component.text("VEHICLE REPAIR PART"),
                Component.text("Use this battery to repair a broken vehicle's electrical system.")
            );
            default -> List.of(
                Component.text("MTVEHICLES REDEMPTION KIT"),
                Component.text("Right-click to redeem this kit for a working vehicle.")
            );
        });
        stack.setItemMeta(meta);
        return stack;
    }

    private String id(ItemStack stack){
        if(stack==null || stack.getType().isAir() || !stack.hasItemMeta())return null;
        return stack.getItemMeta().getPersistentDataContainer().get(itemKey,PersistentDataType.STRING);
    }
    private NamespacedKey key(String id){return new NamespacedKey(plugin,"car_"+id);}
    private RecipeChoice exact(String id){return new RecipeChoice.ExactChoice(component(id));}

    private void registerRecipes(){
        ShapedRecipe chassis=new ShapedRecipe(key("chassis"),component("chassis")).shape("III","P P","III");
        chassis.setIngredient('I',Material.IRON_INGOT);chassis.setIngredient('P',Material.OAK_PLANKS);
        Bukkit.addRecipe(chassis);
        ShapedRecipe engine=new ShapedRecipe(key("engine"),component("engine")).shape(" I ","IRI"," C ");
        engine.setIngredient('I',Material.IRON_INGOT);engine.setIngredient('R',Material.REDSTONE);engine.setIngredient('C',Material.COPPER_INGOT);
        Bukkit.addRecipe(engine);
        ShapedRecipe wheels=new ShapedRecipe(key("wheels"),component("wheels")).shape("WWW","WIW","WWW");
        wheels.setIngredient('W',Material.BLACK_WOOL);wheels.setIngredient('I',Material.IRON_INGOT);
        Bukkit.addRecipe(wheels);
        ShapedRecipe battery=new ShapedRecipe(key("battery"),component("battery")).shape(" R ","CIC"," R ");
        battery.setIngredient('R',Material.REDSTONE);battery.setIngredient('C',Material.COPPER_INGOT);battery.setIngredient('I',Material.IRON_INGOT);
        Bukkit.addRecipe(battery);
        ShapedRecipe kit=new ShapedRecipe(key("sedan"),component("kit_sedan")).shape(" E ","WCW"," B ");
        kit.setIngredient('E',exact("engine"));kit.setIngredient('W',exact("wheels"));
        kit.setIngredient('C',exact("chassis"));kit.setIngredient('B',exact("battery"));
        Bukkit.addRecipe(kit);
        // Distinct vehicle classes keep the basic sedan kit as an accessible foundation.
        registerUpgrade("pickup",Material.IRON_BLOCK,Material.CHEST);
        registerUpgrade("van",Material.GLASS,Material.CHEST);
        registerUpgrade("sport",Material.DIAMOND,Material.REDSTONE_BLOCK);
    }
    private void registerUpgrade(String kind,Material one,Material two){
        ShapelessRecipe upgrade=new ShapelessRecipe(key(kind),component("kit_"+kind));
        upgrade.addIngredient(exact("kit_sedan"));upgrade.addIngredient(one);upgrade.addIngredient(two);
        Bukkit.addRecipe(upgrade);
    }

    /** Called from the existing first-opening LOSTLootz roll; never independently rerolls a chest. */
    public void addChestLoot(String chestType,List<ItemStack> rolled,int maxAllowed){
        if(!isEnabled() || rolled.size()>=Math.min(maxAllowed,27))return;
        int p=chestType.lastIndexOf('_');
        String context=(p<0?chestType:chestType.substring(0,p)).toLowerCase(Locale.ROOT);
        int level=p<0?1:parseInt(chestType.substring(p+1),1);
        double chance=switch(context){
            case "salvage","automotive"->0.22;
            case "industrial","constructions","construction","transport"->0.15;
            case "maritime","commercial","office"->0.08;
            case "residential"->0.035;
            default->0.015;
        };
        chance=Math.min(0.35,chance*(0.75+Math.min(5,level)*0.10));
        if(ThreadLocalRandom.current().nextDouble()>=chance)return;
        String picked;
        int n=ThreadLocalRandom.current().nextInt(100);
        if(n<3 && level>=3 && (context.equals("salvage") || context.equals("transport") || context.equals("industrial")))picked="kit_sedan";
        else if(n<25)picked="wheels";
        else if(n<50)picked="battery";
        else if(n<75)picked="engine";
        else picked="chassis";
        rolled.add(component(picked));
    }
    private static int parseInt(String s,int fallback){try{return Integer.parseInt(s);}catch(NumberFormatException ex){return fallback;}}

    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
    public void onKitUse(PlayerInteractEvent event){
        if(event.getHand()!=org.bukkit.inventory.EquipmentSlot.HAND)return;
        if(event.getAction()!=Action.RIGHT_CLICK_AIR && event.getAction()!=Action.RIGHT_CLICK_BLOCK)return;
        String what=id(event.getPlayer().getInventory().getItemInMainHand());
        if(what==null || !what.startsWith("kit_"))return;
        event.setCancelled(true);
        Player player=event.getPlayer();
        String target=what.substring(4);
        if(issueVehicle(player,target,null,vehicleSpawnLocation(player))){
            consumeMainHand(player);
            player.sendMessage("Vehicle assembled and delivered nearby.");
        }
    }

    /** Directly spawns the working MTVehicle instead of creating an inventory token. */
    private boolean issueVehicle(Player player,String kind,String originalModel,Location spawnLocation){
        if(!mtvReady()){
            player.sendMessage("MTVehicles isn't installed or enabled. Your repair materials were preserved.");return false;
        }
        String model=originalModel!=null&&!originalModel.isBlank()?originalModel:modelFor(kind);
        if(model.isEmpty()){
            player.sendMessage("No valid MTVehicles model found for "+kind+". Set one using /lostvehicle model "+kind+" <full model name>.");return false;
        }
        if(model.contains("\n")||model.contains("\r")||model.contains(";") || model.length()>100){
            player.sendMessage("Vehicle model configuration is invalid.");return false;
        }
        if(spawnLocation==null||spawnLocation.getWorld()==null){
            player.sendMessage("There is no safe vehicle spawn location here. Your repair materials were preserved.");return false;
        }

        Plugin mtv=plugin.getServer().getPluginManager().getPlugin("MTVehicles");
        final java.lang.reflect.Method createVehicleItem, getLicensePlate, spawnVehicle, deleteVehicle;
        try{
            ClassLoader loader=mtv.getClass().getClassLoader();
            Class<?> utils=Class.forName("nl.mtvehicles.core.infrastructure.vehicle.VehicleUtils",false,loader);
            createVehicleItem=utils.getMethod("createAndGetItemByUUID",org.bukkit.OfflinePlayer.class,String.class);
            getLicensePlate=utils.getMethod("getLicensePlate",ItemStack.class);
            spawnVehicle=utils.getMethod("spawnVehicle",String.class,Location.class);
            deleteVehicle=utils.getMethod("deleteVehicle",String[].class);
        }catch(ReflectiveOperationException | LinkageError ex){
            plugin.getLogger().log(Level.WARNING,"Could not bind MTVehicles 2.5.9 direct vehicle-spawn API.",ex);
            player.sendMessage("MTVehicles direct world-spawn API is unavailable; your repair materials were preserved.");
            return false;
        }

        String vehicleUuid=findMtvVehicleUuid(kind,model);
        if(vehicleUuid==null){
            player.sendMessage("The MTVehicles vehicle catalog has no "+kind+" entry named '"+model+"'. Your repair materials were preserved.");
            plugin.getLogger().warning("No MTVehicles catalog UUID for kind="+kind+", model="+model);
            return false;
        }

        String licensePlate=null;
        boolean spawned=false;
        try{
            // Creates and persists MTVehicles' vehicle record and constructs its
            // item in memory only. The ItemStack is never put in any inventory.
            Object itemResult=createVehicleItem.invoke(null,player,vehicleUuid);
            if(!(itemResult instanceof ItemStack vehicleItem)){
                player.sendMessage("MTVehicles could not create the vehicle record. Your repair materials were preserved.");
                return false;
            }
            Object plateResult=getLicensePlate.invoke(null,vehicleItem);
            if(!(plateResult instanceof String plate)||plate.isBlank()){
                player.sendMessage("MTVehicles created no valid vehicle license plate. Your repair materials were preserved.");
                return false;
            }
            licensePlate=plate;

            Location exactSpawn=spawnLocation.clone();
            exactSpawn.setPitch(0f);
            // Same public API and location convention as MTVehicles' own
            // VehiclePlaceListener after a player places a vehicle item.
            spawnVehicle.invoke(null,licensePlate,exactSpawn);
            spawned=hasSpawnedMtvVehicle(exactSpawn,licensePlate);
            if(!spawned){
                player.sendMessage("MTVehicles created the vehicle record but its world entities did not appear. The record was rolled back; your repair materials were preserved.");
                return false;
            }
            return true;
        }catch(ReflectiveOperationException | RuntimeException | LinkageError ex){
            plugin.getLogger().log(Level.WARNING,"MTVehicles direct world vehicle spawn failed for "+model+".",ex);
            player.sendMessage("MTVehicles could not spawn the repaired vehicle in the world. Your repair materials were preserved.");
            return false;
        }finally{
            if(licensePlate!=null&&!spawned){
                try{
                    // Roll back partial armor-stand creation and the saved record.
                    deleteVehicle.invoke(null,(Object)new String[]{licensePlate});
                }catch(ReflectiveOperationException | RuntimeException | LinkageError cleanup){
                    plugin.getLogger().log(Level.SEVERE,"Could not roll back failed MTVehicles vehicle record "+licensePlate+".",cleanup);
                }
            }
        }
    }

    private String findMtvVehicleUuid(String kind,String model){
        Plugin mtv=plugin.getServer().getPluginManager().getPlugin("MTVehicles");
        if(mtv==null||!mtv.isEnabled())return null;
        File file=new File(mtv.getDataFolder(),"vehicles.yml");
        if(!file.isFile())return null;
        YamlConfiguration catalog=YamlConfiguration.loadConfiguration(file);
        String expectedType=kind.equals("helicopter")?"HELICOPTER":"CAR";
        for(Map<?,?> family:catalog.getMapList("voertuigen")){
            if(!expectedType.equalsIgnoreCase(String.valueOf(family.get("vehicleType"))))continue;
            Object rawCars=family.get("cars");
            if(!(rawCars instanceof List<?> cars))continue;
            for(Object value:cars){
                if(!(value instanceof Map<?,?> skin))continue;
                Object rawName=skin.get("name");
                Object rawUuid=skin.get("uuid");
                if(rawName!=null&&rawUuid!=null
                        && model.equalsIgnoreCase(String.valueOf(rawName).trim())){
                    String uuid=String.valueOf(rawUuid).trim();
                    return uuid.isEmpty()?null:uuid;
                }
            }
        }
        return null;
    }

    private boolean hasSpawnedMtvVehicle(Location location,String licensePlate){
        if(location==null||location.getWorld()==null||licensePlate==null)return false;
        String expected="MTVEHICLES_MAIN_"+licensePlate;
        for(Entity entity:location.getWorld().getEntities()){
            if(expected.equals(entity.getCustomName())
                    && entity.getLocation().distanceSquared(location)<=16.0)return true;
        }
        return false;
    }

    private record ModelCandidate(String name,String family,int seats,double speed) {}

    /** Candidate variants are read from MTVehicles itself; names/skins are never invented. */
    private List<ModelCandidate> modelCandidates(String kind){
        Plugin mtv=plugin.getServer().getPluginManager().getPlugin("MTVehicles");
        if(mtv==null || !mtv.isEnabled())return List.of();
        File file=new File(mtv.getDataFolder(),"vehicles.yml");
        if(!file.isFile())return List.of();
        YamlConfiguration models=YamlConfiguration.loadConfiguration(file);
        boolean helicopter=kind.equals("helicopter");
        String expectedType=helicopter?"HELICOPTER":"CAR";
        List<ModelCandidate> matches=new ArrayList<>();
        for(Map<?,?> type:models.getMapList("voertuigen")){
            if(!expectedType.equalsIgnoreCase(String.valueOf(type.get("vehicleType"))))continue;
            String family=String.valueOf(type.containsKey("name")?type.get("name"):"");
            int seats=type.get("seats") instanceof List<?> l?l.size():1;
            if(!helicopter && seats<2)continue;
            double speed=type.get("maxSpeed") instanceof Number n?n.doubleValue():0;
            if(!(type.get("cars") instanceof List<?> cars))continue;
            for(Object object:cars){
                if(!(object instanceof Map<?,?> car))continue;
                Object name=car.get("name");
                if(name==null||String.valueOf(name).isBlank())continue;
                String combined=(family+" "+name).toLowerCase(Locale.ROOT);
                if(!helicopter && combined.matches(".*(oxboard|fiets|bicycle|bike|scooter|moped|golf|raket|ufo|segway|motorcycle|skate).*"))continue;
                matches.add(new ModelCandidate(String.valueOf(name),family,seats,speed));
            }
        }
        if(matches.isEmpty())return List.of();
        String hints=switch(kind){
            case "pickup" -> "pickup|truck|jeep|hummer|land rover|landrover|suv";
            case "van" -> "van|bus|transport|ambulance|minibus";
            case "sport" -> "sport|race|ferrari|lamborghini|porsche|supercar|hotrod";
            case "helicopter" -> "apache|helicopter|heli";
            default -> "sedan|opel|audi|volkswagen|toyota|bmw|volvo";
        };
        List<ModelCandidate> preferred=matches.stream()
            .filter(c->(c.family+" "+c.name).toLowerCase(Locale.ROOT).matches(".*("+hints+").*"))
            .toList();
        if(!preferred.isEmpty())return preferred;
        // MTVehicles currently has no dedicated VAN family. A real SUV/Jeep is a
        // much closer utility vehicle than silently choosing a bicycle or a race car.
        if(kind.equals("van")){
            preferred=matches.stream().filter(c->(c.family+" "+c.name).toLowerCase(Locale.ROOT).matches(".*(suv|jeep|land rover|hummer).*" )).toList();
            if(!preferred.isEmpty())return preferred;
        }
        if(kind.equals("sport")){
            double best=matches.stream().mapToDouble(ModelCandidate::speed).max().orElse(0);
            return matches.stream().filter(c->c.speed>=best*0.85).toList();
        }
        return matches;
    }

    /** Best-effort configured or first catalog model for commands/status. */
    private String modelFor(String kind){
        String chosen=plugin.getConfig().getString("vehicles.models."+kind,"").trim();
        if(!chosen.isEmpty())return chosen;
        List<ModelCandidate> candidates=modelCandidates(kind);
        return candidates.isEmpty()?"":candidates.getFirst().name;
    }

    /** Natural wrecks pick a real colour/model variant, then persist its exact name for repair. */
    String randomModelFor(String kind,SplittableRandom random){
        String configured=plugin.getConfig().getString("vehicles.models."+kind,"").trim();
        if(!configured.isEmpty())return configured;
        List<ModelCandidate> candidates=modelCandidates(kind);
        if(candidates.isEmpty())return "";
        return candidates.get(random.nextInt(candidates.size())).name;
    }

    /** The catalog stores real item durability identifiers, NOT Bukkit custom-model-data IDs.
     * MTVehicles' pack maps these damaged, unbreakable item skins to 3D models.
     */
    private ItemStack realCarModel(String kind, String exactModel) {
        String chosen=exactModel!=null&&!exactModel.isBlank()?exactModel:modelFor(kind);
        Plugin mtv=plugin.getServer().getPluginManager().getPlugin("MTVehicles");
        if(mtv==null || !mtv.isEnabled() || chosen.isEmpty())return null;
        File file=new File(mtv.getDataFolder(),"vehicles.yml");
        if(!file.isFile())return null;
        YamlConfiguration yml=YamlConfiguration.loadConfiguration(file);
        String expectedType=kind.equals("helicopter")?"HELICOPTER":"CAR";
        for(Map<?,?> family:yml.getMapList("voertuigen")){
            if(!expectedType.equalsIgnoreCase(String.valueOf(family.get("vehicleType"))))continue;
            Object entries=family.get("cars");
            if(!(entries instanceof List<?> cars))continue;
            for(Object object:cars){
                if(!(object instanceof Map<?,?> car))continue;
                if(!chosen.equalsIgnoreCase(String.valueOf(car.get("name"))))continue;
                Object type=car.containsKey("SkinItem")?car.get("SkinItem"):car.get("skinItem");
                if(type==null)type=family.get("skinItem");
                if(type==null)return null;
                Material material=Material.matchMaterial(String.valueOf(type));
                if(material==null || material.getMaxDurability()<=0)return null;
                Object rawDamage=car.containsKey("itemDamage")?car.get("itemDamage"):family.get("itemDamage");
                int damage=rawDamage instanceof Number n?n.intValue():parseInt(String.valueOf(rawDamage),-1);
                if(damage<0 || damage>=material.getMaxDurability())return null;
                ItemStack item=new ItemStack(material);
                ItemMeta meta=item.getItemMeta();
                if(!(meta instanceof Damageable d))return null;
                // Do NOT set CustomModelData. MTVehicles 2.5.x's official pack
                // uses durability for vehicle geometry, and CMD is unrelated.
                d.setDamage(damage);
                d.setUnbreakable(true);
                item.setItemMeta(d);
                return item;
            }
        }
        return null;
    }

    private record RotorModel(ItemStack item,double offsetX,double offsetY,double offsetZ) {}

    /** MTVehicles renders helicopter blades on a second armor stand, separate from the Apache body. */
    private RotorModel realHelicopterRotor(String exactModel){
        if(exactModel==null||exactModel.isBlank())return null;
        Plugin mtv=plugin.getServer().getPluginManager().getPlugin("MTVehicles");
        if(mtv==null||!mtv.isEnabled())return null;
        File file=new File(mtv.getDataFolder(),"vehicles.yml");
        if(!file.isFile())return null;
        YamlConfiguration yml=YamlConfiguration.loadConfiguration(file);
        for(Map<?,?> family:yml.getMapList("voertuigen")){
            if(!"HELICOPTER".equalsIgnoreCase(String.valueOf(family.get("vehicleType"))))continue;
            Object entries=family.get("cars");
            if(!(entries instanceof List<?> cars))continue;
            boolean found=false;
            for(Object object:cars){
                if(object instanceof Map<?,?> car && exactModel.equalsIgnoreCase(String.valueOf(car.get("name")))){found=true;break;}
            }
            if(!found)continue;
            Object blades=family.get("wiekens");
            if(!(blades instanceof List<?> list)||list.isEmpty()||!(list.getFirst() instanceof Map<?,?> blade))return null;
            Object rawItem=blade.get("item");
            ItemStack rotor=null;
            if(rawItem instanceof ItemStack item)rotor=item.clone();
            else if(rawItem instanceof Map<?,?> map){
                Map<String,Object> serialized=new HashMap<>();
                map.forEach((key,value)->serialized.put(String.valueOf(key),value));
                try{rotor=ItemStack.deserialize(serialized);}catch(RuntimeException ignored){return null;}
            }
            if(rotor==null||rotor.getType().isAir())return null;
            // Match VehicleUtils.spawnVehicle's coordinate order: location + (z, y, x).
            return new RotorModel(rotor,number(blade.get("z")),number(blade.get("y")),number(blade.get("x")));
        }
        return null;
    }
    private static double number(Object value){return value instanceof Number n?n.doubleValue():0.0;}

    private void spawnHelicopterRotor(Location base,float yaw,RotorModel rotor,String link){
        Location rotorLocation=base.clone().add(rotor.offsetX(),rotor.offsetY(),rotor.offsetZ());
        rotorLocation.setYaw(yaw);rotorLocation.setPitch(0f);
        ArmorStand stand=(ArmorStand)rotorLocation.getWorld().spawnEntity(rotorLocation,EntityType.ARMOR_STAND);
        stand.setVisible(false);stand.setGravity(false);stand.setBasePlate(false);stand.setArms(false);
        stand.setSmall(false);stand.setMarker(true);stand.setCollidable(false);stand.setPersistent(true);
        stand.setInvulnerable(true);stand.setSilent(true);stand.setRotation(yaw,0f);
        stand.getEquipment().setHelmet(rotor.item().clone());
        stand.getPersistentDataContainer().set(wreckVisual,PersistentDataType.STRING,link);
    }

    private String visualMode(){
        return plugin.getConfig().getString("vehicles.wreckDisplay.mode","MTV_MODEL").toUpperCase(Locale.ROOT);
    }

    private ItemStack fallbackVisual(){
        Material type=Material.matchMaterial(plugin.getConfig().getString("vehicles.wreckDisplay.material","MINECART"));
        int custom=plugin.getConfig().getInt("vehicles.wreckDisplay.customModelData",0);
        if(custom<=0)return null; // Use a recognisable vanilla fallback car, not a hovering minecart.
        ItemStack item=new ItemStack(type==null?Material.MINECART:type);
        ItemMeta meta=item.getItemMeta();meta.setCustomModelData(custom);item.setItemMeta(meta);
        return item;
    }

    private static void consumeMainHand(Player player){
        ItemStack item=player.getInventory().getItemInMainHand();
        if(item.getAmount()<=1)player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
        else item.setAmount(item.getAmount()-1);
    }

    private Map<String,Integer> repairCost(Interaction wreck,String kind){
        String stored=wreck.getPersistentDataContainer().get(wreckRepairCost,PersistentDataType.STRING);
        Map<String,Integer> parsed=parseRepairCost(stored);
        if(!parsed.isEmpty())return parsed;
        int[][] profiles=kind.equals("helicopter")?HELICOPTER_REPAIR_PROFILES:CAR_REPAIR_PROFILES;
        int[] selected=profiles[ThreadLocalRandom.current().nextInt(profiles.length)];
        Map<String,Integer> generated=new java.util.LinkedHashMap<>();
        for(int i=0;i<REPAIR_PART_ORDER.length;i++)if(selected[i]>0)generated.put(REPAIR_PART_ORDER[i],selected[i]);
        wreck.getPersistentDataContainer().set(wreckRepairCost,PersistentDataType.STRING,encodeRepairCost(generated));
        return generated;
    }
    private Map<String,Integer> parseRepairCost(String encoded){
        Map<String,Integer> parsed=new java.util.LinkedHashMap<>();
        if(encoded==null||encoded.isBlank())return parsed;
        for(String entry:encoded.split(",")){
            String[] pair=entry.split("=",2);
            if(pair.length!=2||!Arrays.asList(REPAIR_PART_ORDER).contains(pair[0]))return new java.util.LinkedHashMap<>();
            int amount=parseInt(pair[1],0);
            if(amount<1||amount>16)return new java.util.LinkedHashMap<>();
            parsed.put(pair[0],amount);
        }
        return parsed;
    }
    private String encodeRepairCost(Map<String,Integer> cost){
        List<String> encoded=new ArrayList<>();
        for(String part:REPAIR_PART_ORDER){Integer amount=cost.get(part);if(amount!=null&&amount>0)encoded.add(part+"="+amount);}
        return String.join(",",encoded);
    }
    private String describeRepairCost(Map<String,Integer> cost){
        Map<String,String> labels=Map.of("engine","Rebuilt Engine","wheels","Wheel Sets","battery","Car Battery","chassis","Salvaged Chassis");
        List<String> parts=new ArrayList<>();
        for(String part:REPAIR_PART_ORDER){Integer amount=cost.get(part);if(amount!=null&&amount>0)parts.add(labels.get(part)+" ×"+amount);}
        return String.join(", ",parts);
    }
    private boolean hasParts(Player player,Map<String,Integer> cost){
        Map<String,Integer> available=new java.util.HashMap<>();
        for(ItemStack stack:player.getInventory().getStorageContents()){
            String part=id(stack);if(part!=null&&Arrays.asList(REPAIR_PART_ORDER).contains(part))
                available.merge(part,stack.getAmount(),Integer::sum);
        }
        for(Map.Entry<String,Integer> required:cost.entrySet())
            if(available.getOrDefault(required.getKey(),0)<required.getValue())return false;
        return true;
    }
    private void takeParts(Player player,Map<String,Integer> cost){
        for(Map.Entry<String,Integer> required:cost.entrySet())removePart(player,required.getKey(),required.getValue());
    }
    private void removePart(Player player,String wanted,int amount){
        PlayerInventory inv=player.getInventory();
        ItemStack[] contents=inv.getStorageContents();
        for(int i=0;i<contents.length&&amount>0;i++){
            ItemStack stack=contents[i];if(!wanted.equals(id(stack)))continue;
            int n=Math.min(amount,stack.getAmount());amount-=n;
            if(n==stack.getAmount())contents[i]=null;
            else {ItemStack copy=stack.clone();copy.setAmount(copy.getAmount()-n);contents[i]=copy;}
        }
        inv.setStorageContents(contents);
    }

    @EventHandler(ignoreCancelled=true)
    public void onWreckClick(PlayerInteractEntityEvent event){
        if(event.getHand()!=org.bukkit.inventory.EquipmentSlot.HAND)return;
        if(!(event.getRightClicked() instanceof Interaction wreck))return;
        String kind=wreck.getPersistentDataContainer().get(wreckKind,PersistentDataType.STRING);
        if(kind==null)return;
        event.setCancelled(true);
        Player player=event.getPlayer();
        long until=wreck.getPersistentDataContainer().getOrDefault(wreckUntil,PersistentDataType.LONG,0L);
        if(until>System.currentTimeMillis()){
            player.sendMessage("This wreck was already stripped. Return after it replenishes.");return;
        }
        Map<String,Integer> cost=repairCost(wreck,kind);
        if(!hasParts(player,cost)){
            player.sendMessage("Repair this "+kind+" requires: "+describeRepairCost(cost)+".");
            return;
        }
        String exact=wreck.getPersistentDataContainer().get(wreckExactModel,PersistentDataType.STRING);
        if(!issueVehicle(player,kind,exact,wreck.getLocation()))return;
        takeParts(player,cost);
        removeWreck(wreck);
        player.sendMessage("You rebuilt the "+kind+"! The working vehicle was delivered nearby.");
    }

    /** Wrecks have their own damage state; visuals are always protected from orphaning. */
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=false)
    public void onWreckHit(EntityDamageByEntityEvent event){
        Interaction hit=findWreckByEntity(event.getEntity());
        if(hit==null)return;
        event.setCancelled(true);
        if(event.getDamager() instanceof Player || event.getDamager() instanceof org.bukkit.entity.Projectile
                || event.getDamager() instanceof org.bukkit.entity.TNTPrimed)
            damageWreck(hit,1);
    }
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=false)
    public void protectWreck(EntityDamageEvent event){
        if(findWreckByEntity(event.getEntity())!=null)event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void wreckSwing(PlayerAnimationEvent event){
        Player player=event.getPlayer();
        RayTraceResult result=player.getWorld().rayTraceEntities(player.getEyeLocation(),
            player.getEyeLocation().getDirection(),5.0,0.2,
            e -> e instanceof Interaction && e.getPersistentDataContainer().has(wreckKind,PersistentDataType.STRING));
        if(result==null || !(result.getHitEntity() instanceof Interaction hit))return;
        // Do not allow swinging through walls to strip wrecks.
        var block=player.getWorld().rayTraceBlocks(player.getEyeLocation(),
            player.getEyeLocation().getDirection(),5.0);
        if(block!=null && block.getHitPosition().distanceSquared(player.getEyeLocation().toVector())
                < result.getHitPosition().distanceSquared(player.getEyeLocation().toVector())-0.01)return;
        damageWreck(hit,1);
    }
    @EventHandler(ignoreCancelled=true)
    public void blastWrecks(EntityExplodeEvent event){
        damageWrecksInRadius(event.getLocation(), Math.max(2,plugin.getConfig().getDouble("vehicles.destruction.explosionRadius",4.5)));
    }
    @EventHandler(ignoreCancelled=true)
    public void blastWrecks(BlockExplodeEvent event){
        damageWrecksInRadius(event.getBlock().getLocation().add(.5,.5,.5),
                Math.max(2,plugin.getConfig().getDouble("vehicles.destruction.explosionRadius",4.5)));
    }
    private void damageWrecksInRadius(Location center,double radius){
        for(Entity e:center.getWorld().getNearbyEntities(center,radius,radius,radius)){
            if(e instanceof Interaction hit && hit.getPersistentDataContainer().has(wreckKind,PersistentDataType.STRING)){
                if(hit.getLocation().distanceSquared(center)<=radius*radius)
                    damageWreck(hit,Math.max(1,plugin.getConfig().getInt("vehicles.destruction.explosionDamage",3)));
            }
        }
    }
    private Interaction findWreckByEntity(Entity entity){
        if(entity instanceof Interaction hit && hit.getPersistentDataContainer().has(wreckKind,PersistentDataType.STRING))return hit;
        String link=entity.getPersistentDataContainer().get(wreckVisual,PersistentDataType.STRING);
        if(link==null)return null;
        for(Entity near:entity.getNearbyEntities(4,5,4))
            if(near instanceof Interaction hit && hit.getUniqueId().toString().equals(link))return hit;
        return null;
    }
    private void damageWreck(Interaction wreck,int hits){
        if(!plugin.getConfig().getBoolean("vehicles.destruction.enabled",true))return;
        // Some clients fire EntityDamage and arm-swing callbacks for the same attack.
        long now=System.currentTimeMillis();
        Long last=recentWreckHits.get(wreck.getUniqueId());
        if(last!=null && now-last<90)return;
        recentWreckHits.put(wreck.getUniqueId(),now);
        int health=wreck.getPersistentDataContainer().getOrDefault(wreckHealth,PersistentDataType.INTEGER,
                Math.max(1,plugin.getConfig().getInt("vehicles.destruction.wreckHits",5)));
        health-=hits;
        if(health>0){wreck.getPersistentDataContainer().set(wreckHealth,PersistentDataType.INTEGER,health);return;}
        String kind=wreck.getPersistentDataContainer().get(wreckKind,PersistentDataType.STRING);
        Location origin=wreck.getLocation();
        removeWreck(wreck);
        if(kind!=null){
            // Salvage varies by wreck type and never returns a complete repair recipe.
            if(kind.equals("helicopter")){
                if(ThreadLocalRandom.current().nextBoolean())origin.getWorld().dropItemNaturally(origin,component("engine"));
                if(ThreadLocalRandom.current().nextBoolean())origin.getWorld().dropItemNaturally(origin,component("chassis"));
                if(ThreadLocalRandom.current().nextInt(3)==0)origin.getWorld().dropItemNaturally(origin,component("battery"));
            }else{
                origin.getWorld().dropItemNaturally(origin,component("wheels"));
                if(ThreadLocalRandom.current().nextInt(3)==0)origin.getWorld().dropItemNaturally(origin,component("battery"));
            }
        }
    }
    private void removeWreck(Interaction hit){
        recentWreckHits.remove(hit.getUniqueId());
        clearWreckVisual(hit);
        hit.remove();
    }

    /** Persistent salvage site; the static visual is independent of the saved hitbox/loot state. */
    void createWreck(Location base, String kind, boolean natural){createWreck(base,kind,natural,null,randomWreckHits(kind));}
    void createWreck(Location base, String kind, boolean natural,String exactModel){createWreck(base,kind,natural,exactModel,randomWreckHits(kind));}
    void createWreck(Location base, String kind, boolean natural,String exactModel,int initialHits){
        Location l=base.clone();
        Interaction hit=(Interaction)l.getWorld().spawnEntity(l,EntityType.INTERACTION);
        hit.setInteractionWidth(kind.equals("helicopter")?6.0f:2.9f);
        hit.setInteractionHeight(kind.equals("helicopter")?3.2f:1.85f);
        hit.setResponsive(true);
        hit.setPersistent(true);hit.setInvulnerable(false);
        hit.getPersistentDataContainer().set(wreckKind,PersistentDataType.STRING,kind);
        if(exactModel!=null && !exactModel.isBlank())hit.getPersistentDataContainer().set(wreckExactModel,PersistentDataType.STRING,exactModel);
        repairCost(hit,kind);
        int health=Math.max(1,Math.min(20,initialHits));
        hit.getPersistentDataContainer().set(wreckHealth,PersistentDataType.INTEGER,health);
        hit.getPersistentDataContainer().set(wreckMaxHealth,PersistentDataType.INTEGER,health);
        createWreckVisual(hit,kind);
    }
    private int randomWreckHits(String kind){
        boolean helicopter=kind.equals("helicopter");
        int min=plugin.getConfig().getInt(helicopter?"vehicles.destruction.helicopterWreckHitsMin":"vehicles.destruction.wreckHitsMin",helicopter?4:3);
        int max=plugin.getConfig().getInt(helicopter?"vehicles.destruction.helicopterWreckHitsMax":"vehicles.destruction.wreckHitsMax",helicopter?8:7);
        min=Math.max(1,Math.min(20,min));max=Math.max(min,Math.min(20,max));
        return ThreadLocalRandom.current().nextInt(min,max+1);
    }
    private String conditionLabel(Interaction hit){
        int hits=hit.getPersistentDataContainer().getOrDefault(wreckMaxHealth,PersistentDataType.INTEGER,
            plugin.getConfig().getInt("vehicles.destruction.wreckHits",5));
        if(hits<=4)return "severely damaged";
        if(hits<=6)return "heavily damaged";
        return "weathered";
    }

    /** An exact vehicle skin is never guessed. In absence of a model, use the safe fallback. */
    private boolean createWreckVisual(Interaction hit,String kind){
        Location location=hit.getLocation();
        String mode=visualMode();
        ItemStack model=switch(mode){
            case "MTV_MODEL" -> realCarModel(kind,hit.getPersistentDataContainer().get(wreckExactModel,PersistentDataType.STRING));
            case "CUSTOM_ITEM" -> fallbackVisual();
            default -> null;
        };
        float siteYaw=resolveFacing(hit);
        Location facingLocation=location.clone();
        facingLocation.setYaw(siteYaw);
        boolean usedModel=model!=null;
        if(usedModel){
            // R5S4: use the SAME entity/model rendering method as MTVehicles:
            // a full-size, invisible ArmorStand wearing the item's actual skin.
            // MTVehicles' VehiclePlaceListener places the skin stand at the clicked
            // full block +1. Our scanner's saved interaction marker is already at
            // that surface elevation. No arbitrary +3.22 ItemDisplay adjustment.
            double delta = plugin.getConfig().getDouble("vehicles.wreckDisplay.standHeightByKind."+kind,
                plugin.getConfig().getDouble("vehicles.wreckDisplay.standYOffset",0));
            delta = Math.max(-2,Math.min(2,Double.isFinite(delta)?delta:0));
            float yaw=VehicleDisplayGeometry.normalizeYaw(siteYaw
                + (float)plugin.getConfig().getDouble("vehicles.wreckDisplay.modelYawOffsetDegrees",0));
            Location skinOrigin=location.clone().add(0,delta,0);
            skinOrigin.setYaw(yaw);
            skinOrigin.setPitch(0f);
            ArmorStand skin=(ArmorStand)location.getWorld().spawnEntity(skinOrigin,EntityType.ARMOR_STAND);
            skin.setVisible(false);
            skin.setGravity(false);
            skin.setBasePlate(false);
            skin.setArms(false);
            skin.setSmall(false);
            skin.setMarker(true); // Keep our Interaction entity as the sole repair hitbox.
            skin.setCollidable(false);
            skin.setPersistent(true);
            skin.setInvulnerable(true);
            skin.setSilent(true);
            skin.getEquipment().setHelmet(model);
            skin.setCustomNameVisible(false); // The raised, separate label anchor below owns the nametag.
            skin.getPersistentDataContainer().set(wreckVisual,PersistentDataType.STRING,hit.getUniqueId().toString());
            if(kind.equals("helicopter")){
                String exact=hit.getPersistentDataContainer().get(wreckExactModel,PersistentDataType.STRING);
                if(exact==null||exact.isBlank())exact=modelFor("helicopter");
                RotorModel rotor=realHelicopterRotor(exact);
                if(rotor!=null)spawnHelicopterRotor(skinOrigin,yaw,rotor,hit.getUniqueId().toString());
                else if(!loggedMissingHelicopterRotor){
                    loggedMissingHelicopterRotor=true;
                    plugin.getLogger().warning("MTVehicles helicopter wreck body resolved, but its vehicles.yml 'wiekens' blade item could not be loaded; the wreck rotor will be absent.");
                }
            }
        }else{
            spawnBlockWreck(facingLocation,kind,hit.getUniqueId().toString());
        }
        spawnWreckNameTag(location,kind,hit.getUniqueId().toString(),conditionLabel(hit));
        hit.getPersistentDataContainer().set(wreckVisualVersion,PersistentDataType.INTEGER,7);
        return usedModel;
    }

    private void spawnWreckNameTag(Location origin,String kind,String link,String condition){
        if(!plugin.getConfig().getBoolean("vehicles.wreckDisplay.showLabel",true))return;
        double offset=plugin.getConfig().getDouble("vehicles.wreckDisplay.nameTagYOffset",1.5);
        offset=Math.max(0.5,Math.min(4.0,Double.isFinite(offset)?offset:1.5));
        Location labelLocation=origin.clone().add(0,offset,0);
        ArmorStand label=(ArmorStand)origin.getWorld().spawnEntity(labelLocation,EntityType.ARMOR_STAND);
        label.setVisible(false);label.setGravity(false);label.setBasePlate(false);label.setArms(false);
        label.setSmall(false);label.setMarker(true);label.setCollidable(false);label.setPersistent(true);
        label.setInvulnerable(true);label.setSilent(true);
        label.customName(Component.text("Abandoned "+kind.toUpperCase(Locale.ROOT)+" - "+condition+" - repairable"));
        label.setCustomNameVisible(true);
        label.getPersistentDataContainer().set(wreckVisual,PersistentDataType.STRING,link);
    }

    /** A salvaged site's facing is persisted separately from its position/cooldown.
     *  Existing R3/R5 wrecks are reoriented once, on upgrade or chunk load.
     */
    private float resolveFacing(Interaction hit){
        Float stored=hit.getPersistentDataContainer().get(wreckFacing,PersistentDataType.FLOAT);
        if(stored!=null)return VehicleDisplayGeometry.normalizeYaw(stored);
        Location loc=hit.getLocation();
        int axis=parkingAxisAt(loc);
        float base=axis>=0?axis:VehicleDisplayGeometry.snapCardinal(loc.getYaw());
        float yaw=VehicleDisplayGeometry.chooseTwoWay(base,
            loc.getWorld().getSeed(),loc.getBlockX(),loc.getBlockZ());
        hit.getPersistentDataContainer().set(wreckFacing,PersistentDataType.FLOAT,yaw);
        hit.setRotation(yaw,0f);
        return yaw;
    }

    /** Return 90 for 4-long X-oriented marked bays, 0 for Z-oriented bays;
     *  -1 for general pavement, where the scanner's saved axis is retained.
     */
    private int parkingAxisAt(Location loc){
        World world=loc.getWorld();
        int y=loc.getBlockY()-1;
        for(boolean alongX:new boolean[]{true,false}){
            for(int x=loc.getBlockX()-4;x<=loc.getBlockX()+1;x++)
                for(int z=loc.getBlockZ()-4;z<=loc.getBlockZ()+1;z++){
                    double cx=x+(alongX?2.0:1.5);
                    double cz=z+(alongX?1.5:2.0);
                    if(Math.abs(cx-loc.getX())>0.55 || Math.abs(cz-loc.getZ())>0.55)continue;
                    int minX=alongX?x:x-1,maxX=alongX?x+3:x+3;
                    int minZ=alongX?z-1:z,maxZ=alongX?z+3:z+3;
                    boolean loaded=true;
                    for(int ix=minX>>4;ix<=maxX>>4;ix++)
                        for(int iz=minZ>>4;iz<=maxZ>>4;iz++)
                            if(!world.isChunkLoaded(ix,iz))loaded=false;
                    if(!loaded)continue;
                    if(VehicleWreckSpawner.markedParkingAt((bx,bz)->world.getBlockAt(bx,y,bz).getType(),x,z,alongX))
                        return alongX?90:0;
                }
        }
        return -1;
    }

    /** One-time upgrade is bounded per tick to avoid a world-load spike. */
    private void scheduleLoadedVisualMigration(){
        List<Chunk> loaded=new ArrayList<>();
        for(World world:Bukkit.getWorlds())loaded.addAll(Arrays.asList(world.getLoadedChunks()));
        new BukkitRunnable(){
            int cursor=0, updated=0;
            @Override public void run(){
                for(int i=0;i<16 && cursor<loaded.size();i++){
                    Chunk chunk=loaded.get(cursor++);
                    if(!chunk.getWorld().isChunkLoaded(chunk.getX(),chunk.getZ()))continue;
                    for(Entity entity:chunk.getEntities())
                        if(entity instanceof Interaction hit && refreshWreckVisual(hit))updated++;
                }
                if(cursor>=loaded.size()){
                    if(updated>0)plugin.getLogger().info("Vehicle R5S4: updated native MTV renderer for "+updated+" existing wrecks without resetting salvage state.");
                    cancel();
                }
            }
        }.runTaskTimer(plugin,1L,1L);
    }

    @EventHandler
    public void onWreckChunkLoaded(ChunkLoadEvent event){
        // Skip ordinary city chunk loads; don't schedule thousands of tasks as
        // Metropolis streams its districts. Only old wreck markers need migration.
        if(event.isNewChunk())return;
        boolean oldWreck=false;
        for(Entity entity:event.getChunk().getEntities()){
            if(entity instanceof Interaction hit &&
               hit.getPersistentDataContainer().has(wreckKind,PersistentDataType.STRING) &&
               hit.getPersistentDataContainer().getOrDefault(wreckVisualVersion,PersistentDataType.INTEGER,0)<7){
                oldWreck=true;break;
            }
        }
        if(!oldWreck)return;
        // Defer: visuals and clickboxes must be fully attached to their chunk.
        Bukkit.getScheduler().runTaskLater(plugin,()->{
            if(!event.getWorld().isChunkLoaded(event.getChunk().getX(),event.getChunk().getZ()))return;
            for(Entity entity:event.getChunk().getEntities())
                if(entity instanceof Interaction hit)refreshWreckVisual(hit);
        },2L);
    }

    private void clearWreckVisual(Interaction hit){
        String link=hit.getUniqueId().toString();
        for(Entity entity:hit.getNearbyEntities(6,5,6)){
            if(link.equals(entity.getPersistentDataContainer().get(wreckVisual,PersistentDataType.STRING)))entity.remove();
        }
    }

    /** Upgrade existing R2/R3 visuals without losing persistent repair progress or spawning more sites. */
    boolean refreshWreckVisual(Interaction hit) {
        if(hit.getPersistentDataContainer().getOrDefault(wreckVisualVersion,PersistentDataType.INTEGER,0)>=7)return false;
        String kind=hit.getPersistentDataContainer().get(wreckKind,PersistentDataType.STRING);
        if(kind==null)return false;
        clearWreckVisual(hit);
        createWreckVisual(hit,kind);
        return true;
    }

    /** Live mode switch only touches already loaded wreck visuals, never planning markers. */
    private int rebuildLoadedWreckVisuals(){
        int rebuilt=0;
        for(World world:Bukkit.getWorlds())for(Chunk chunk:world.getLoadedChunks()){
            for(Entity entity:chunk.getEntities()){
                if(!(entity instanceof Interaction hit))continue;
                String kind=hit.getPersistentDataContainer().get(wreckKind,PersistentDataType.STRING);
                if(kind==null)continue;
                clearWreckVisual(hit);
                createWreckVisual(hit,kind);
                rebuilt++;
            }
        }
        return rebuilt;
    }

    /** Resource-pack-free fallback, used only when no MTVehicle model can be resolved. */
    private void spawnBlockWreck(Location origin, String kind, String link){
        Material body=switch(kind){
            case "pickup" -> Material.BROWN_TERRACOTTA;
            case "van" -> Material.LIGHT_GRAY_CONCRETE;
            case "sport" -> Material.RED_CONCRETE;
            default -> Material.GRAY_CONCRETE;
        };
        wreckBlock(origin,link,body,-.93f,.31f,-1.57f,1.86f,.54f,3.14f);
        wreckBlock(origin,link,Material.BLACK_STAINED_GLASS,-.68f,.80f,-.90f,1.36f,.54f,1.80f);
        wreckBlock(origin,link,body,-.7f,1.29f,-.92f,1.40f,.14f,1.85f);
        for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2)
            wreckBlock(origin,link,Material.BLACK_CONCRETE,x<0?-.99f:.72f,.06f,z<0?-1.22f:.91f,.28f,.57f,.43f);
        // Bumpers, headlights and rusty bonnet; no loose Minecraft tools.
        wreckBlock(origin,link,Material.POLISHED_ANDESITE,-.78f,.35f,-1.65f,1.56f,.16f,.12f);
        wreckBlock(origin,link,Material.POLISHED_ANDESITE,-.78f,.35f,1.53f,1.56f,.16f,.12f);
        wreckBlock(origin,link,Material.YELLOW_CONCRETE,-.69f,.48f,-1.62f,.23f,.15f,.08f);
        wreckBlock(origin,link,Material.YELLOW_CONCRETE,.48f,.48f,-1.62f,.23f,.15f,.08f);
        wreckBlock(origin,link,Material.BROWN_TERRACOTTA,-.36f,.59f,-1.31f,.72f,.03f,.5f);
    }
    private void wreckBlock(Location origin,String link,Material material,float x,float y,float z,float sx,float sy,float sz){
        BlockDisplay display=(BlockDisplay)origin.getWorld().spawnEntity(origin,EntityType.BLOCK_DISPLAY);
        display.setPersistent(true);display.setInvulnerable(true);
        display.setBlock(material.createBlockData());
        display.setRotation(origin.getYaw(),0);
        display.setTransformation(new Transformation(new Vector3f(x,y,z),new Quaternionf(),new Vector3f(sx,sy,sz),new Quaternionf()));
        display.getPersistentDataContainer().set(wreckVisual,PersistentDataType.STRING,link);
    }

    private Interaction nearestWreck(Player player,double radius){
        Interaction found=null;double d2=radius*radius;
        for(Entity entity:player.getNearbyEntities(radius,radius,radius)){
            if(!(entity instanceof Interaction hit))continue;
            if(!hit.getPersistentDataContainer().has(wreckKind,PersistentDataType.STRING))continue;
            double d=player.getLocation().distanceSquared(hit.getLocation());
            if(d<d2){d2=d;found=hit;}
        }
        return found;
    }

    private Location vehicleSpawnLocation(Player player){
        Location location=player.getLocation().getBlock().getLocation().add(0.5,0,0.5);
        location.setYaw(VehicleDisplayGeometry.snapCardinal(player.getLocation().getYaw()));
        return location;
    }

    private void placeWreck(Player p,String kind){
        Location l=p.getLocation().getBlock().getLocation().add(.5,0,.5);
        l.setYaw(VehicleDisplayGeometry.snapCardinal(p.getLocation().getYaw()));
        createWreck(l,kind,false);
        p.sendMessage("Placed an abandoned "+kind+". Display: "+visualMode()+" (switch via /lostvehicle visuals mtv|blocks).");
    }

    public boolean command(CommandSender sender,String[] args){
        if(args.length==0){
            sender.sendMessage("/lostvehicle status | /lostvehicle recipes | /lostvehicle models | /lostvehicle visuals | /lostvehicle refuel | /lostvehicle redeem");
            if(sender.hasPermission("chestloot.admin"))sender.sendMessage("Admin: /lostvehicle give <player> <chassis|engine|wheels|battery|fuel|kit_sedan|kit_pickup|kit_van|kit_sport> [count], /lostvehicle model <kind> <full MTVehicles name> (including helicopter), /lostvehicle wreck <kind|remove> | /lostvehicle scan, /lostvehicle wreck face <north|east|south|west|look>");
            return true;
        }
        String action=args[0].toLowerCase(Locale.ROOT);
        if(action.equals("status")){
            sender.sendMessage("MTVehicles="+(mtvReady()?"ENABLED":"MISSING OR DISABLED")+"; model bindings:");
            for(String kind:MODEL_KINDS)sender.sendMessage("  "+kind+" -> "+(modelFor(kind).isBlank()?"NOT FOUND (configure /lostvehicle model)":modelFor(kind)));
            sender.sendMessage("Wreck visuals="+visualMode()+"; resource pack is required for actual MTVehicles skins.");
            sender.sendMessage("Auto wreck scanner=" + (wreckSpawner==null?"UNAVAILABLE":"READY"));
            if(sender instanceof Player p && wreckSpawner!=null)sender.sendMessage(wreckSpawner.status(p.getWorld()));
            sender.sendMessage("MTVehicles destruction bridge=" + (vehicleLifecycle==null?"UNAVAILABLE":"READY"));
            if(vehicleLifecycle!=null)sender.sendMessage(vehicleLifecycle.status());
            return true;
        }
        if(action.equals("recipes")){
            sender.sendMessage("Vehicle parts: chassis (iron/planks), engine (iron/redstone/copper), wheels (black wool/iron), battery (redstone/copper/iron), and fuel (charcoal/bucket). Car wrecks repair with 1 engine, 2 wheel sets and 1 battery. Helicopter wrecks repair with 1 engine, 1 chassis and 1 battery. Assemble an engine, two wheel sets, chassis and battery in a crafting table for a sedan kit. Upgrade with iron block+chest (pickup), glass+chest (van), or diamond+redstone block (sport).");return true;
        }
        if(action.equals("visuals")){
            if(args.length==1){
                sender.sendMessage("Wreck visuals: "+visualMode()+". Real car/helicopter models require MTVehicles' matching client resource pack.");
                sender.sendMessage("MTV renderer=ARMOR_STAND_HELMET; fine-tune delta="+plugin.getConfig().getDouble("vehicles.wreckDisplay.standYOffset",0.0)
                    +", yaw correction="+plugin.getConfig().getDouble("vehicles.wreckDisplay.modelYawOffsetDegrees",0)+" degrees.");
                if(sender.hasPermission("chestloot.admin"))sender.sendMessage("/lostvehicle visuals <mtv|blocks|refresh|height N|yaw N>");
                return true;
            }
            if(!sender.hasPermission("chestloot.admin")){sender.sendMessage("Permission denied.");return true;}
            String requested=args[1].toLowerCase(Locale.ROOT);
            if(requested.equals("refresh")){
                int refreshed=rebuildLoadedWreckVisuals();
                sender.sendMessage("Refreshed "+refreshed+" existing wreck models without moving hitboxes or resetting repairs.");
                return true;
            }
            if(requested.equals("height")||requested.equals("yaw")){
                if(args.length!=3){sender.sendMessage("Usage: /lostvehicle visuals "+requested+" <number>");return true;}
                double number;
                try{number=Double.parseDouble(args[2]);}catch(NumberFormatException ex){sender.sendMessage("Enter a number.");return true;}
                if(!Double.isFinite(number) || (requested.equals("height") && (number < -2 || number > 2))
                    || (requested.equals("yaw") && (number < -360 || number > 360))){
                    sender.sendMessage("Fine-tune height must be -2..2 blocks (0=authentic MTVVehicles stand); yaw adjustment must be -360..360 degrees.");return true;
                }
                String path=requested.equals("height")?"vehicles.wreckDisplay.standYOffset":"vehicles.wreckDisplay.modelYawOffsetDegrees";
                plugin.getConfig().set(path,number);plugin.saveConfig();
                int refreshed=rebuildLoadedWreckVisuals();
                sender.sendMessage("Saved "+requested+"="+number+"; refreshed "+refreshed+" loaded car displays.");
                return true;
            }
            if(!requested.equals("mtv")&&!requested.equals("blocks")){
                sender.sendMessage("Use /lostvehicle visuals mtv | blocks | refresh | height <number> | yaw <degrees>.");return true;
            }
            if(requested.equals("mtv") && !mtvReady()){
                sender.sendMessage("MTVehicles is not enabled; visual mode unchanged.");return true;
            }
            String mode=requested.equals("mtv")?"MTV_MODEL":"BLOCKS";
            plugin.getConfig().set("vehicles.wreckDisplay.mode",mode);
            plugin.saveConfig();
            int refreshed=rebuildLoadedWreckVisuals();
            sender.sendMessage("Wreck display="+mode+"; rebuilt "+refreshed+" loaded sites without resetting repairs or respawning vehicles.");
            if(requested.equals("mtv"))sender.sendMessage("The official MTVehicles resource pack must be active on clients; without it the vehicles will render as hoes. Missing catalog entries fall back to block displays.");
            return true;
        }
        if(action.equals("refuel") && sender instanceof Player player){
            if(fuelBridge==null || !fuelBridge.available()){
                player.sendMessage("Ordinary furnace-fuel integration is unavailable. Check MTVehicles and the server log.");return true;
            }
            return fuelBridge.refuel(player);
        }
        if(action.equals("models")){
            for(String kind:MODEL_KINDS)sender.sendMessage(kind+" -> "+(modelFor(kind).isEmpty()?"NOT SET":modelFor(kind)));
            return true;
        }
        if(action.equals("redeem") && sender instanceof Player player){
            ItemStack hand=player.getInventory().getItemInMainHand();String heldId=id(hand);
            if(heldId==null||!heldId.startsWith("kit_"))player.sendMessage("Hold a LOSTLootz vehicle kit.");
            else if(issueVehicle(player,heldId.substring(4),null,vehicleSpawnLocation(player)))consumeMainHand(player);
            return true;
        }
        if(!sender.hasPermission("chestloot.admin")){sender.sendMessage("Permission denied.");return true;}
        if(action.equals("give") && args.length>=3){
            Player target=Bukkit.getPlayerExact(args[1]);
            if(target==null){sender.sendMessage("Player not online.");return true;}
            if(args[2].equalsIgnoreCase("fuel")){sender.sendMessage("Special fuel items are no longer issued. Use any furnace-fuel item with /lostvehicle refuel.");return true;}
            int count=args.length>=4?Math.max(1,Math.min(32,parseInt(args[3],1))):1;
            try{
                for(int i=0;i<count;i++)target.getInventory().addItem(component(args[2].toLowerCase(Locale.ROOT)));
                sender.sendMessage("Granted "+count+" "+args[2]+" to "+target.getName()+".");
            }catch(IllegalArgumentException ex){sender.sendMessage("Unknown vehicle component.");}
            return true;
        }
        if(action.equals("model") && args.length>=3){
            String kind=args[1].toLowerCase(Locale.ROOT);
            if(!Arrays.asList(MODEL_KINDS).contains(kind)){sender.sendMessage("Known kinds: sedan, pickup, van, sport, helicopter.");return true;}
            String model=String.join(" ",Arrays.copyOfRange(args,2,args.length)).trim();
            if(model.length()>100 || model.contains(";")){sender.sendMessage("Invalid model name.");return true;}
            plugin.getConfig().set("vehicles.models."+kind,model);
            plugin.saveConfig();sender.sendMessage("Configured "+kind+" -> "+model);return true;
        }
        if(action.equals("scan")&&sender instanceof Player p){
            if(wreckSpawner==null){sender.sendMessage("Vehicle wreck scanner disabled.");return true;}
            int placed=wreckSpawner.scanAround(p,true,90);
            if(placed==-2)sender.sendMessage("This world isn't generated by Metropolis; auto wrecks intentionally do not spawn here.");
            else if(placed<0)sender.sendMessage("Auto wreck scanner disabled in config.yml.");
            else sender.sendMessage("Scanned loaded parcels; placed "+placed+" safe wreck(s). "+wreckSpawner.status(p.getWorld()));
            return true;
        }
        if(action.equals("wreck")&&sender instanceof Player p && args.length>=2){
            if(args[1].equalsIgnoreCase("face") || args[1].equalsIgnoreCase("facing")){
                if(args.length<3){p.sendMessage("Usage: /lostvehicle wreck face <north|east|south|west|look>");return true;}
                String face=args[2].toLowerCase(Locale.ROOT);
                float angle;
                switch(face){
                    case "north" -> angle=180f; // use Minecraft standard angles below
                    case "east" -> angle=270f;
                    case "south" -> angle=0f;
                    case "west" -> angle=90f;
                    case "look" -> angle=VehicleDisplayGeometry.snapCardinal(p.getLocation().getYaw());
                    default -> {p.sendMessage("Use north, east, south, west, or look.");return true;}
                }
                Interaction near=nearestWreck(p,8);
                if(near==null){p.sendMessage("No wreck within 8 blocks.");return true;}
                near.getPersistentDataContainer().set(wreckFacing,PersistentDataType.FLOAT,angle);
                near.setRotation(angle,0f);
                clearWreckVisual(near);
                createWreckVisual(near,near.getPersistentDataContainer().get(wreckKind,PersistentDataType.STRING));
                p.sendMessage("Aligned nearest wreck to "+face+" ("+angle+" degrees); repair progress preserved.");
                return true;
            }
            if(args[1].equalsIgnoreCase("remove")){
                Entity nearest=null;double distance=Double.MAX_VALUE;
                for(Entity e:p.getNearbyEntities(6,4,6)){
                    if(!(e instanceof Interaction) || !e.getPersistentDataContainer().has(wreckKind,PersistentDataType.STRING))continue;
                    double d=e.getLocation().distanceSquared(p.getLocation());if(d<distance){distance=d;nearest=e;}
                }
                if(nearest==null){p.sendMessage("No nearby wreck marker.");return true;}
                String uuid=nearest.getUniqueId().toString();
                for(Entity e:nearest.getNearbyEntities(4,4,4))if(uuid.equals(e.getPersistentDataContainer().get(wreckVisual,PersistentDataType.STRING)))e.remove();
                removeWreck((Interaction)nearest);p.sendMessage("Wreck marker removed.");return true;
            }
            String kind=args[1].toLowerCase(Locale.ROOT);
            if(!Arrays.asList(MODEL_KINDS).contains(kind)){p.sendMessage("Known wreck types: sedan, pickup, van, sport, helicopter.");return true;}
            placeWreck(p,kind);return true;
        }
        sender.sendMessage("Unknown /lostvehicle subcommand.");return true;
    }
}
