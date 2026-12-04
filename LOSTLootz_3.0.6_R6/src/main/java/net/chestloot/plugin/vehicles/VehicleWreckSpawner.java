package net.chestloot.plugin.vehicles;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.SplittableRandom;
import java.util.logging.Level;

/**
 * Low-overhead, block-preserving exploration spawner for car salvage sites.
 * An authentic two-line parking bay is tried only once per city chunk; saved chunk PDC prevents
 * duplicates when players revisit or when the server restarts. Cars do NOT
 * occupy roads/bridges or alter Metropolis's planned/pasted map.
 */
final class VehicleWreckSpawner {
    private static final String[] KINDS = {"sedan", "sedan", "sedan", "pickup", "van", "sport"};
    // Resolve block names at runtime instead of linking the scanner class against
    // every newly-added Paper Material enum constant. A missing optional material
    // is simply omitted; it cannot prevent the pre-existing car scanner loading.
    private static final List<Material> HELIPAD_MARKS = materialList(
        "WHITE_CONCRETE", "WHITE_TERRACOTTA", "WHITE_WOOL",
        "WHITE_GLAZED_TERRACOTTA", "SMOOTH_QUARTZ", "QUARTZ_BLOCK",
        "CHISELED_QUARTZ_BLOCK", "QUARTZ_PILLAR", "IRON_BLOCK",
        "YELLOW_CONCRETE", "YELLOW_TERRACOTTA", "YELLOW_WOOL");
    private static final List<Material> HELIPAD_SURFACE_BASE = materialList(
        "STONE", "SMOOTH_STONE", "STONE_BRICKS", "ANDESITE",
        "POLISHED_ANDESITE", "COBBLESTONE", "GRAY_CONCRETE",
        "LIGHT_GRAY_CONCRETE", "BLACK_CONCRETE", "WHITE_CONCRETE",
        "WHITE_TERRACOTTA", "YELLOW_CONCRETE", "YELLOW_TERRACOTTA",
        "DEEPSLATE_TILES", "POLISHED_DEEPSLATE", "TUFF_BRICKS",
        "POLISHED_BLACKSTONE", "POLISHED_BLACKSTONE_BRICKS",
        "QUARTZ_BLOCK", "SMOOTH_QUARTZ", "IRON_BLOCK",
        "WHITE_WOOL", "YELLOW_WOOL");
    private static final List<Material> PAVED = materialList(
        "STONE", "SMOOTH_STONE", "STONE_BRICKS", "ANDESITE",
        "POLISHED_ANDESITE", "COBBLESTONE", "GRAVEL", "GRAY_CONCRETE",
        "LIGHT_GRAY_CONCRETE", "BLACK_CONCRETE", "WHITE_CONCRETE",
        "TUFF", "POLISHED_TUFF", "TUFF_BRICKS", "DEEPSLATE_TILES",
        "POLISHED_DEEPSLATE", "BRICKS", "DIRT_PATH");

    private static List<Material> materialList(String... names) {
        List<Material> resolved = new ArrayList<>(names.length);
        for (String name : names) {
            Material material = Material.matchMaterial(name);
            if (material != null) resolved.add(material);
        }
        return List.copyOf(resolved);
    }

    private final JavaPlugin plugin;
    private final VehicleModule vehicles;
    private final NamespacedKey processed;
    // A failed physical parking check must never permanently poison a developing parcel.
    // Throttle retries instead of writing a chunk PDC marker on no-parking/no-paste.
    private record ChunkId(UUID world, int x, int z) {}
    private final Map<ChunkId, Long> retryAfterMs = new HashMap<>();
    private long naturalPasses, naturalChecked, naturalPlaced, manualPlaced, lastNaturalPassMs;
    private long naturalNoParking, naturalSkippedByChance, deferredRetries;
    private int turn, checked, eligible, placed, noParking, awaitingPopulation, noGrid;
    private int raritySkipped, noGround, obstructed, occupied, migratedVisuals;
    private int markedParkingSeen, markedParkingPlaced;
    private int helipadsSeen, helicoptersPlaced, helipadNoModel;
    private boolean loggedMissingHelicopterModel;
    private boolean helipadDetectionDisabled;
    private boolean loggedHelipadFailure;
    private boolean lastSiteMarked;
    private boolean parcelNotReady;
    private boolean loggedReflection;

    VehicleWreckSpawner(JavaPlugin plugin, VehicleModule vehicles) {
        this.plugin = plugin;
        this.vehicles = vehicles;
        processed = new NamespacedKey(plugin, "auto_wreck_scan_r6");
        long period = Math.max(40, plugin.getConfig().getLong("vehicles.autoWrecks.scanIntervalTicks", 100));
        Bukkit.getScheduler().runTaskTimer(plugin, this::scanOnePlayer, 200L, period);
    }

    boolean enabled() { return plugin.getConfig().getBoolean("vehicles.autoWrecks.enabled", true); }

    private void scanOnePlayer() {
        if (!enabled()) return;
        List<? extends Player> players = Bukkit.getOnlinePlayers().stream().filter(Player::isOnline).toList();
        if (players.isEmpty()) return;
        Player player = players.get(Math.floorMod(turn++, players.size()));
        if (!worldAllowed(player.getWorld())) return;
        naturalPasses++;
        lastNaturalPassMs = System.currentTimeMillis();
        int result = scanAround(player, false, Math.max(2, Math.min(24, plugin.getConfig().getInt("vehicles.autoWrecks.chunksPerPass", 14))));
        if (result > 0) plugin.getLogger().info("Natural vehicle placement: " + result + " new wreck(s) near " + player.getName());
    }

    private boolean worldAllowed(World world) {
        if (!plugin.getConfig().getBoolean("vehicles.autoWrecks.metropolisOnly", true)) return true;
        return world.getGenerator() != null && world.getGenerator().getClass().getName().toLowerCase(Locale.ROOT).contains("metropolis");
    }

    /** Number of newly placed wrecks; command uses the same site safety as automatic scans. */
    int scanAround(Player player, boolean force, int budget) {
        if (!enabled()) return -1;
        World world = player.getWorld();
        if (!worldAllowed(world)) return -2;
        int cx = player.getLocation().getBlockX() >> 4, cz = player.getLocation().getBlockZ() >> 4;
        // The start rotates each pass; test all loaded chunks within a 5-chunk radius over time.
        int origin = Math.floorMod(turn++ * 31, 121);
        int count = 0, total = 0;
        for (int i = 0; i < 121 && total < budget; i++) {
            int slot = (origin + i) % 121;
            int dx = slot % 11 - 5, dz = slot / 11 - 5;
            if (!world.isChunkLoaded(cx + dx, cz + dz)) continue;
            Chunk chunk = world.getChunkAt(cx + dx, cz + dz); // checked loaded; NEVER generate here
            // Count only actually new unprocessed chunks toward scan budget.
            if (!force && chunk.getPersistentDataContainer().has(processed, PersistentDataType.BYTE)) continue;
            ChunkId chunkId = new ChunkId(world.getUID(), chunk.getX(), chunk.getZ());
            if (!force && retryAfterMs.getOrDefault(chunkId, 0L) > System.currentTimeMillis()) { deferredRetries++; continue; }
            total++;
            if (tryChunk(chunk, force)) {count++; if (force)break;}
        }
        return count;
    }

    private boolean tryChunk(Chunk chunk, boolean force) {
        if (!force && chunk.getPersistentDataContainer().has(processed, PersistentDataType.BYTE)) return false;
        // Never duplicate a site in the same chunk, even on admin force-scans.
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Interaction hit && hit.getPersistentDataContainer().has(vehicles.wreckKey(),PersistentDataType.STRING)) {
                if (vehicles.refreshWreckVisual(hit)) migratedVisuals++;
                chunk.getPersistentDataContainer().set(processed, PersistentDataType.BYTE, (byte) 1);
                return false;
            }
        }
        checked++;
        if (!force) naturalChecked++;
        parcelNotReady=false;
        Boolean allowed = eligibleParcel(chunk); // strict car eligibility; LANDMARK remains excluded
        if (parcelNotReady) { defer(chunk); return false; }
        boolean carEligible=Boolean.TRUE.equals(allowed);
        boolean helipadEligible=carEligible;
        if(Boolean.FALSE.equals(allowed)){
            // Rooftop pads on designated LANDMARK buildings are valid helicopter
            // sites, but they never become car parking sites.
            Boolean heliAllowed=eligibleHelipadParcel(chunk);
            if(parcelNotReady){defer(chunk);return false;}
            helipadEligible=Boolean.TRUE.equals(heliAllowed);
            if(!helipadEligible){
                chunk.getPersistentDataContainer().set(processed,PersistentDataType.BYTE,(byte)1);
                return false;
            }
        }
        if (allowed == null) {
            noGrid++;
            if (!hasBuiltFootprint(chunk)) {
                // Do not permanently mark an area that may still be receiving pasted schematics.
                defer(chunk);
                return false;
            }
            // Unknown ownership may use the existing strict physical fallback.
            helipadEligible=true;
            carEligible=true;
        }
        eligible++;
        // First check that the chunk REALLY has a viable car space. R2/R3 rolled
        // rarity before the parking search, consuming permanent chances on parcels
        // that never had parking. Apply the stable rarity roll only to actual pads.
        SplittableRandom random = new SplittableRandom(chunk.getWorld().getSeed()
           ^ (0x9e3779b97f4a7c15L * chunk.getX()) ^ (0xbf58476d1ce4e5b9L * chunk.getZ()));
        // Helipads are a separate, explicit landing-mark detector. It requires a
        // full, flat pad with a block-built H and rotor clearance; roofs with a
        // lone stripe or ordinary painted parking lines cannot qualify.
        Location helicopterSite=null;
        String helicopterModel="";
        boolean helicopterSitesEnabled=!helipadDetectionDisabled
            && plugin.getConfig().getBoolean("vehicles.autoWrecks.helicopters.enabled",true);
        if (helicopterSitesEnabled && helipadEligible) {
            try {
                helicopterSite=findHelipadSite(chunk,random);
                if (helicopterSite!=null) helicopterModel=vehicles.randomModelFor("helicopter",random);
            } catch (RuntimeException | LinkageError ex) {
                helipadDetectionDisabled=true;
                if(!loggedHelipadFailure){
                    loggedHelipadFailure=true;
                    plugin.getLogger().log(Level.SEVERE,
                        "R6 helipad detection failed and has been disabled for this server session; the existing car wreck scanner will continue.", ex);
                }
                helicopterSite=null;
                helicopterModel="";
            }
        }
        if(helicopterSite!=null){
            if(helicopterModel.isBlank()){
                helipadNoModel++;
                if(!loggedMissingHelicopterModel){
                    loggedMissingHelicopterModel=true;
                    plugin.getLogger().warning("A Metropolis helipad was detected, but no MTVehicles HELICOPTER model was found in vehicles.yml. Helicopter placement will retry after the chunk cooldown.");
                }
            }else{
                double heliChance=Math.max(0,Math.min(1,plugin.getConfig().getDouble("vehicles.autoWrecks.helicopters.chancePerHelipad",1.0)));
                if(force || random.nextDouble()<heliChance){
                    try {
                        vehicles.createWreck(helicopterSite,"helicopter",true,helicopterModel,randomWreckHits("helicopter",random));
                        placed++;helicoptersPlaced++;
                        if(force)manualPlaced++;else naturalPlaced++;
                        retryAfterMs.remove(new ChunkId(chunk.getWorld().getUID(),chunk.getX(),chunk.getZ()));
                        chunk.getPersistentDataContainer().set(processed,PersistentDataType.BYTE,(byte)1);
                        return true;
                    } catch (RuntimeException | LinkageError ex) {
                        helipadDetectionDisabled=true;
                        if(!loggedHelipadFailure){
                            loggedHelipadFailure=true;
                            plugin.getLogger().log(Level.SEVERE,
                                "R6 helicopter wreck creation failed; helipad spawning is disabled for this server session and car scanning will continue.", ex);
                        }
                    }
                }
            }
        }

        // Cars still require the exact full-STONE 3x4 pad and both four-block
        // markings. A helipad never relaxes or substitutes for this rule.
        lastSiteMarked=false;
        Location candidate = carEligible?findSite(chunk, random, allowed == null):null;
        if (candidate == null) {
            if(!carEligible){
                if(helicopterSite!=null && helicopterModel.isBlank()){
                    defer(chunk);
                    return false;
                }
                chunk.getPersistentDataContainer().set(processed,PersistentDataType.BYTE,(byte)1);
                return false;
            }
            if(helicopterSite!=null && !helicopterModel.isBlank()){
                // We found and evaluated a real helipad but its optional rarity roll
                // failed. Do not keep retrying the same completed schematic forever.
                chunk.getPersistentDataContainer().set(processed,PersistentDataType.BYTE,(byte)1);
                return false;
            }
            // A BUILD/FILLER footprint can arrive later when its schematic paste ends.
            // No persistent PDC marker on an absence of parking: retry after cooldown.
            defer(chunk);
            noParking++;
            if (!force) naturalNoParking++;
            return false;
        }
        // Once a safe bay exists, make a deterministic one-time rarity decision.
        // Force-scans bypass chance only; they keep identical site-safety checks.
        double rate = Math.max(0, Math.min(0.5, plugin.getConfig().getDouble("vehicles.autoWrecks.chancePerEligibleChunk", 0.25)));
        if (!force && random.nextDouble() >= rate) {
            raritySkipped++;
            naturalSkippedByChance++;
            chunk.getPersistentDataContainer().set(processed, PersistentDataType.BYTE, (byte) 1);
            return false;
        }
        // Model variant, starting condition and salvage outcome vary by site.
        String kind = KINDS[random.nextInt(KINDS.length)];
        String exactModel=vehicles.randomModelFor(kind,random);
        vehicles.createWreck(candidate, kind, true, exactModel, randomWreckHits(kind,random));
        placed++;
        markedParkingPlaced++;
        if (force) manualPlaced++; else naturalPlaced++;
        retryAfterMs.remove(new ChunkId(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ()));
        chunk.getPersistentDataContainer().set(processed, PersistentDataType.BYTE, (byte) 1);
        return true;
    }

    private void defer(Chunk chunk) {
        if (retryAfterMs.size() >= 8192) retryAfterMs.clear(); // bounded memory
        long cooldown = Math.max(30, Math.min(900, plugin.getConfig().getLong("vehicles.autoWrecks.retryNoParkingSeconds", 180)));
        retryAfterMs.put(new ChunkId(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ()),
            System.currentTimeMillis() + cooldown * 1000L);
    }

    /**
     * If Metropolis has a cached plan, use its exact parcel ownership, NOT a road/river surface guess.
     * Do not invoke getGrid() from here: creating a city plan during a tick could block the main thread.
     * null means unknown and forces a substantially stricter, physical building footprint check.
     */
    private Boolean eligibleParcel(Chunk chunk) {
        Object generator = chunk.getWorld().getGenerator();
        if (generator == null || !generator.getClass().getName().contains("MetropolisGenerator")) return null;
        try {
            Object provider = generator.getClass().getMethod("getGridProvider").invoke(generator);
            Object grid = provider.getClass().getMethod("peekGrid", int.class, int.class)
                .invoke(provider, chunk.getX(), chunk.getZ());
            if (grid == null) return null;
            Method method = grid.getClass().getMethod("peekParcel", int.class, int.class);
            Object parcel = method.invoke(grid, chunk.getX(), chunk.getZ());
            if (parcel == null) return false;
            Object type = parcel.getClass().getMethod("getSchematicType").invoke(parcel);
            String schematic = String.valueOf(type);
            if (!schematic.equals("BUILD") && !schematic.equals("FILLER")) return false;
            Object context = parcel.getClass().getMethod("getContextType").invoke(parcel);
            String zone = String.valueOf(context);
            if (zone.equals("FARM") || zone.equals("FOREST") || zone.equals("PARK") || zone.equals("LANDMARK")) return false;
            Object populated = parcel.getClass().getMethod("isPopulated").invoke(parcel);
            if (Boolean.FALSE.equals(populated)) {
                awaitingPopulation++;
                parcelNotReady=true;
                return null; // Try after the clipboard completes, without a persistent skip marker.
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError err) {
            if (!loggedReflection) {
                loggedReflection = true;
                plugin.getLogger().warning("Metropolis parcel ownership lookup unavailable; limiting auto wrecks to physically verified built-up paving: " + err);
            }
            return null;
        }
    }

    /** Helicopter pads may sit on LANDMARK roofs; all other parcel restrictions remain. */
    private Boolean eligibleHelipadParcel(Chunk chunk){
        Object generator=chunk.getWorld().getGenerator();
        if(generator==null||!generator.getClass().getName().contains("MetropolisGenerator"))return null;
        try{
            Object provider=generator.getClass().getMethod("getGridProvider").invoke(generator);
            Object grid=provider.getClass().getMethod("peekGrid",int.class,int.class).invoke(provider,chunk.getX(),chunk.getZ());
            if(grid==null)return null;
            Object parcel=grid.getClass().getMethod("peekParcel",int.class,int.class).invoke(grid,chunk.getX(),chunk.getZ());
            if(parcel==null)return false;
            String schematic=String.valueOf(parcel.getClass().getMethod("getSchematicType").invoke(parcel));
            if(!schematic.equals("BUILD")&&!schematic.equals("FILLER"))return false;
            String zone=String.valueOf(parcel.getClass().getMethod("getContextType").invoke(parcel));
            if(zone.equals("FARM")||zone.equals("FOREST")||zone.equals("PARK"))return false;
            Object populated=parcel.getClass().getMethod("isPopulated").invoke(parcel);
            if(Boolean.FALSE.equals(populated)){
                awaitingPopulation++;parcelNotReady=true;return null;
            }
            return true;
        }catch(ReflectiveOperationException|LinkageError err){
            if(!loggedReflection){
                loggedReflection=true;
                plugin.getLogger().warning("Metropolis helipad ownership lookup unavailable; requiring the strict physical building-footprint fallback: "+err);
            }
            return null;
        }
    }

    /**
     * Only use physical fallback when a real multi-block building can be observed.
     * Fixed-Y solid-block sampling previously treated flat paved roads as buildings.
     * With a cached Metropolis plan, we instead trust the authoritative BUILD/FILLER owner.
     */
    private boolean hasBuiltFootprint(Chunk chunk) {
        // A flat road atop three solid underground layers is not a building.
        // Require a substantial mix of elevated roofs and outdoor paving.
        int[] tops=new int[25];int n=0,min=Integer.MAX_VALUE;
        for(int x=3;x<=12;x+=2)for(int z=3;z<=12;z+=2){
            int wx=(chunk.getX()<<4)+x,wz=(chunk.getZ()<<4)+z;
            int top=chunk.getWorld().getHighestBlockYAt(wx,wz);
            tops[n++]=top;
            if(top<min)min=top;
        }
        int roofs=0,open=0;
        for(int y:tops){if(y>=min+4)roofs++;if(y<=min+1)open++;}
        return roofs>=8 && open>=4;
    }

    /**
     * First recognize Metropolis's actual 3x4 full STONE parking pads with 4-block
     * colored CONCRETE / stained TERRACOTTA / QUARTZ boundary strips running
     * alongside the long sides. It is NOT a slab-block parking lot: a "slab" here
     * means a flat rectangular area made of solid Minecraft STONE blocks.
     *
     * Fallback: ground-verified 2x4 parking search. A 5x3 rectangle and the
     * three-block wall rule of R2 excluded nearly every real city parcel. BUILD/FILLER
     * ownership already excludes roads, highways, river and park parcels.
     * We test both common heightmap conventions instead of blindly subtracting one.
     */
    /** ONLY the 3x4 full-STONE bay with TWO complete four-block painted lines.
     * No generic paved-lot, single-wall, nearby-building, or smoothstone-roof fallback.
     * A stripe shared by neighboring bays counts on both sides.
     */
    private Location findSite(Chunk chunk, SplittableRandom random, boolean physicalFallback) {
        World world=chunk.getWorld();
        int bx=chunk.getX()<<4, bz=chunk.getZ()<<4;
        int offset=random.nextInt(512);
        boolean foundPad=false, sawClear=false, sawOccupied=false;
        for(int i=0;i<512;i++){
            int slot=(offset+i*97)%512; // 97 is coprime to 512
            boolean alongX=slot>=256;
            int x=slot%16, z=(slot/16)%16;
            int wx=bx+x, wz=bz+z;
            int dx=alongX?4:3, dz=alongX?3:4;
            int minX=alongX?wx:wx-1, maxX=wx+3;
            int minZ=alongX?wz-1:wz, maxZ=wz+3;
            if(!allChunksLoaded(world,minX,minZ,maxX,maxZ))continue;
            int top=world.getHighestBlockYAt(wx,wz);
            for(int y=top;y>=top-9;y--){
                if(y<Math.max(49,world.getMinHeight()+2) || y>Math.min(160,world.getMaxHeight()-5))continue;
                if(world.getBlockAt(wx,y,wz).getType()!=Material.STONE)continue;
                final int py=y;
                if(!markedParkingAt((px,pz)->world.getBlockAt(px,py,pz).getType(),wx,wz,alongX))continue;
                if(!sameDevelopedOwnership(chunk,minX,minZ,maxX,maxZ))continue;
                markedParkingSeen++;
                foundPad=true;
                if(!headroom(world,wx,y,wz,dx,dz))continue;
                sawClear=true;
                Location center=new Location(world,wx+dx/2.0,y+1,wz+dz/2.0,alongX?90f:0f,0f);
                boolean taken=false;
                for(Entity near:world.getNearbyEntities(center,3,2,3)){
                    if(near instanceof Player || near instanceof Interaction || near instanceof org.bukkit.entity.ArmorStand
                            || near instanceof org.bukkit.entity.Display || near instanceof org.bukkit.entity.Vehicle
                            || near.isInsideVehicle() || near.getPersistentDataContainer().has(vehicles.wreckKey(),PersistentDataType.STRING)){
                        taken=true;break;
                    }
                }
                if(taken){sawOccupied=true;continue;}
                lastSiteMarked=true;
                return center;
            }
        }
        if(!foundPad)noGround++;
        else if(!sawClear)obstructed++;
        else if(sawOccupied)occupied++;
        return null;
    }

    private int randomWreckHits(String kind,SplittableRandom random){
        boolean helicopter=kind.equals("helicopter");
        int min=plugin.getConfig().getInt(helicopter?"vehicles.destruction.helicopterWreckHitsMin":"vehicles.destruction.wreckHitsMin",helicopter?4:3);
        int max=plugin.getConfig().getInt(helicopter?"vehicles.destruction.helicopterWreckHitsMax":"vehicles.destruction.wreckHitsMax",helicopter?8:7);
        min=Math.max(1,Math.min(20,min));max=Math.max(min,Math.min(20,max));
        return random.nextInt(min,max+1);
    }

    /** Find a real rooftop/ground helipad. Scans only the current loaded chunk. */
    private Location findHelipadSite(Chunk chunk,SplittableRandom random){
        World world=chunk.getWorld();
        int bx=chunk.getX()<<4,bz=chunk.getZ()<<4;
        int offset=random.nextInt(256);
        for(int i=0;i<256;i++){
            int slot=(offset+i*73)%256; // 73 is coprime to 256
            int x=bx+(slot&15),z=bz+(slot>>4);
            int y=world.getHighestBlockYAt(x,z);
            if(y<Math.max(49,world.getMinHeight()+2)||y>Math.min(240,world.getMaxHeight()-8))continue;
            if(!allChunksLoaded(world,x-3,z-3,x+3,z+3))continue;
            if(!markedHelipadAt((px,pz)->world.getBlockAt(px,y,pz).getType(),x,z))continue;
            if(!flatHelipadSurface(world,x,z,y))continue;
            if(!sameDevelopedOwnership(chunk,x-3,z-3,x+3,z+3,true))continue;
            if(!helipadHeadroom(world,x,z,y))continue;
            float yaw=random.nextBoolean()?0f:90f;
            Location center=new Location(world,x+.5,y+1,z+.5,yaw,0f);
            boolean taken=false;
            for(Entity near:world.getNearbyEntities(center,4.5,4,4.5)){
                if(near instanceof Player || near instanceof Interaction || near instanceof org.bukkit.entity.ArmorStand
                        || near instanceof org.bukkit.entity.Display || near instanceof org.bukkit.entity.Vehicle
                        || near.isInsideVehicle() || near.getPersistentDataContainer().has(vehicles.wreckKey(),PersistentDataType.STRING)){
                    taken=true;break;
                }
            }
            if(taken)continue;
            helipadsSeen++;
            return center;
        }
        return null;
    }

    private boolean flatHelipadSurface(World world,int cx,int cz,int y){
        for(int x=cx-3;x<=cx+3;x++)for(int z=cz-3;z<=cz+3;z++){
            if(world.getHighestBlockYAt(x,z)!=y)return false;
            Material material=world.getBlockAt(x,y,z).getType();
            if(!isHelipadSurface(material))return false;
        }
        return true;
    }

    private boolean helipadHeadroom(World world,int cx,int cz,int y){
        int clearance=Math.max(4,Math.min(8,plugin.getConfig().getInt("vehicles.autoWrecks.helicopters.clearanceBlocks",6)));
        for(int x=cx-3;x<=cx+3;x++)for(int z=cz-3;z<=cz+3;z++)
            for(int up=1;up<=clearance;up++)
                if(!world.getBlockAt(x,y+up,z).isPassable())return false;
        return true;
    }

    private static boolean isHelipadSurface(Material material){
        if(HELIPAD_SURFACE_BASE.contains(material))return true;
        String name=material.name();
        return material.isSolid() && (name.endsWith("_CONCRETE")||name.endsWith("_TERRACOTTA"));
    }

    private static boolean isHelipadMark(Material material){return HELIPAD_MARKS.contains(material);}

    @FunctionalInterface interface HelipadMaterialAt { Material get(int x,int z); }

    /**
     * Recognizes a centered, block-built capital H (3x3, 5x5, or 7x7) in
     * white/yellow/quartz/iron markings. Surface and rotor-clearance checks are
     * deliberately separate, so this pure matcher is easy to regression-test.
     */
    static boolean markedHelipadAt(HelipadMaterialAt blocks,int centerX,int centerZ){
        for(int size:new int[]{3,5,7}){
            int half=size/2,mid=half;
            boolean matches=true;
            for(int row=0;row<size&&matches;row++)for(int col=0;col<size;col++){
                boolean required=col==0||col==size-1||row==mid;
                if(required&&!isHelipadMark(blocks.get(centerX+col-half,centerZ+row-half))){matches=false;break;}
            }
            if(matches)return true;
        }
        return false;
    }

    @FunctionalInterface interface ParkingMaterialAt { Material get(int x,int z); }

    /**
     * Pure 3x4 full STONE pad + two four-block colored markings matcher.
     * The stripe's blocks are solid, full blocks; both individual strips are
     * uniform but may have different colors/materials. Flipping 90° is supported.
     */
    static boolean markedParkingAt(ParkingMaterialAt blocks,int x,int z,boolean alongX){
        for(int length=0;length<4;length++)for(int width=0;width<3;width++){
            int px=alongX?x+length:x+width;
            int pz=alongX?z+width:z+length;
            if(blocks.get(px,pz)!=Material.STONE)return false;
        }
        Material left=null,right=null;
        for(int length=0;length<4;length++){
            int lx=alongX?x+length:x-1;
            int lz=alongX?z-1:z+length;
            int rx=alongX?x+length:x+3;
            int rz=alongX?z+3:z+length;
            Material l=blocks.get(lx,lz),r=blocks.get(rx,rz);
            if(!parkingStripe(l)||!parkingStripe(r))return false;
            if(length==0){left=l;right=r;}
            else if(left!=l || right!=r)return false;
        }
        return true;
    }

    private static boolean parkingStripe(Material material){
        String s=material.name();
        return s.endsWith("_CONCRETE") || s.endsWith("_TERRACOTTA")
            || s.equals("QUARTZ_BLOCK") || s.equals("SMOOTH_QUARTZ")
            || s.equals("QUARTZ_BRICKS") || s.equals("CHISELED_QUARTZ_BLOCK")
            || s.equals("QUARTZ_PILLAR");
    }

    private static boolean allChunksLoaded(World world,int minX,int minZ,int maxX,int maxZ){
        for(int cx=minX>>4;cx<=maxX>>4;cx++)for(int cz=minZ>>4;cz<=maxZ>>4;cz++)
            if(!world.isChunkLoaded(cx,cz))return false;
        return true;
    }

    private boolean sameDevelopedOwnership(Chunk source,int minX,int minZ,int maxX,int maxZ){
        return sameDevelopedOwnership(source,minX,minZ,maxX,maxZ,false);
    }
    private boolean sameDevelopedOwnership(Chunk source,int minX,int minZ,int maxX,int maxZ,boolean allowLandmark){
        // If the footprint crosses into another chunk, the adjacent owner must
        // also be an already populated BUILD/FILLER parcel. Cars exclude LANDMARK;
        // helicopters may cross a contiguous LANDMARK roof footprint.
        for(int cx=minX>>4;cx<=maxX>>4;cx++)for(int cz=minZ>>4;cz<=maxZ>>4;cz++){
            if(cx==source.getX() && cz==source.getZ())continue;
            Chunk neighbor=source.getWorld().getChunkAt(cx,cz); // verified loaded above
            Boolean owner=allowLandmark?eligibleHelipadParcel(neighbor):eligibleParcel(neighbor);
            if(!Boolean.TRUE.equals(owner))return false;
        }
        return true;
    }

    /** Returns number of paved/supporting tiles or -1 if the entire pad isn't level. */
    private int groundFootprint(World world,int x,int y,int z,int dx,int dz) {
        int paved = 0;
        for(int a=0; a<dx; a++) for(int b=0; b<dz; b++) {
            Material type = world.getBlockAt(x+a,y,z+b).getType();
            if (PAVED.contains(type)) paved++;
            else if (type != Material.GRASS_BLOCK && type != Material.COARSE_DIRT
                    && type != Material.DIRT && type != Material.GRAVEL
                    && type != Material.MOSS_BLOCK) return -1;
        }
        return paved;
    }

    private boolean headroom(World world,int x,int y,int z,int dx,int dz) {
        for(int a=0; a<dx; a++) for(int b=0; b<dz; b++)
            for(int up=1; up<=3; up++) {
                Material m=world.getBlockAt(x+a,y+up,z+b).getType();
                if (!m.isAir() && m!=Material.SHORT_GRASS && m!=Material.TALL_GRASS
                        && m!=Material.DEAD_BUSH && m!=Material.FERN && m!=Material.SNOW) return false;
            }
        return true;
    }

    private boolean nearBuildingWall(World world,int x,int y,int z,int dx,int dz) {
        // Optional proximity preference for grass yards; strict for uncached planning.
        for(int gap=1;gap<=4;gap++) for(int side=0;side<4;side++) {
            int hits=0, n=(side<2?dx:dz);
            for(int i=0;i<n;i++) {
                int wx=side==0?x+i:side==1?x+i:side==2?x-gap:x+dx-1+gap;
                int wz=side==0?z-gap:side==1?z+dz-1+gap:side==2?z+i:z+i;
                if ((wx>>4)!=(x>>4)||(wz>>4)!=(z>>4)) continue;
                if(world.getBlockAt(wx,y+2,wz).getType().isOccluding())hits++;
            }
            if(hits>=2) return true;
        }
        return false;
    }

    String status(World world) {
        String last = naturalPasses == 0 ? "never" : (Math.max(0,System.currentTimeMillis() - lastNaturalPassMs) / 1000) + "s ago";
        return "Auto wrecks=" + (enabled()?"ON":"OFF") + ", helipad detection=" + (helipadDetectionDisabled?"FAILED/OFF":"available")
            + ", world=" + (worldAllowed(world)?"eligible":"excluded")
           + ", natural passes=" + naturalPasses + ", last natural=" + last
           + ", natural chunks tested=" + naturalChecked + ", NATURALLY PLACED=" + naturalPlaced
           + ", scan-command placed=" + manualPlaced
           + ", natural rarity skipped=" + naturalSkippedByChance
           + ", natural no parking=" + naturalNoParking + ", retry throttled=" + deferredRetries
           + ", attempts=" + checked + ", eligible=" + eligible + ", all placed=" + placed
           + ", no parking=" + noParking
           + " (no ground=" + noGround + ", obstructed=" + obstructed + ", occupied=" + occupied + ")"
           + ", exact marked pads=" + markedParkingSeen + ", marked wrecks=" + markedParkingPlaced
           + ", helipads=" + helipadsSeen + ", helicopter wrecks=" + helicoptersPlaced + ", helipads without MTV model=" + helipadNoModel
           + ", other pavement wrecks=0 (disabled)"
           + ", restored visuals=" + migratedVisuals
           + ", plan cache absent=" + noGrid + ", awaiting paste=" + awaitingPopulation;
    }
}
