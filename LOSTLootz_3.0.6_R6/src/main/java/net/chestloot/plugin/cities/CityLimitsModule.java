package net.chestloot.plugin.cities;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import net.chestloot.plugin.party.PartyModule;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.*;
import org.bukkit.boss.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.IOException;
import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.zip.InflaterInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.logging.Level;

/** Read-only Metropolis boundary importer, persistent location banner and player city votes. */
public final class CityLimitsModule implements Listener {
    /** Three visible rings; rank follows increasing urban density. */
    private enum Zone {
        WILDERNESS(""), OUTER_CITY_LIMITS("Outer City Limits"),
        INNER_CITY("Inner City"), DOWNTOWN("Downtown");
        final String label;Zone(String label){this.label=label;}
    }
    private static int fromLegacyZone(int rank) {
        if(rank>=1 && rank<=6)return 1;
        if(rank>=7 && rank<=9)return 2;
        if(rank>=10 && rank<=12)return 3;
        return 0;
    }
    private static final class City {
        final CityVotes.CityId id;final String original;final int x,z,w,h;
        final Map<Integer,Byte> zones;final CityFootprint footprint;
        City(CityVotes.CityId id,String original,int x,int z,int w,int h,
             Map<Integer,Byte> zones,CityFootprint footprint){
            this.id=id;this.original=original;this.x=x;this.z=z;this.w=w;this.h=h;
            this.zones=zones;this.footprint=footprint;
        }
        Zone zone(int cx,int cz){
            int ix=cx-x,iz=cz-z;
            if(ix<0||iz<0||ix>=w||iz>=h)return Zone.WILDERNESS;
            int at=iz*w+ix;
            if(footprint!=null){
                // Explicit zero in V6 means the exporter observed real ocean.
                // Missing entries are NOT wilderness: river/creek/forest and
                // ungenerated chunks use the geometric city membership.
                Byte observed=zones.get(at);
                if(observed!=null && observed==0)return Zone.WILDERNESS;
                return Zone.values()[footprint.band(cx,cz,id.a(),id.b())];
            }
            return Zone.values()[zones.getOrDefault(at,(byte)0)];
        }
    }
    private static final class CityWorld {long modified=Long.MIN_VALUE,size=-1;List<City> cities=List.of();}
    private record Place(City city,Zone zone,String name) {}
    private enum ProximityMode { CLOSEST, COMBINED, INDIVIDUAL;
        static ProximityMode parse(String name, ProximityMode fallback) {
            if(name!=null) for(ProximityMode mode:values()) if(mode.name().equalsIgnoreCase(name))return mode;
            return fallback;
        }
        String label(){return name().toLowerCase(Locale.ROOT);}
    }
    private record PlayerRange(Player target, double squaredDistance) {}
    private static final BarColor[] CONTACT_COLORS={
        BarColor.BLUE,BarColor.GREEN,BarColor.YELLOW,BarColor.PURPLE,BarColor.RED,BarColor.PINK
    };
    private static final class PlayerState {
        Place place;BossBar bar;int nearbyCount=-1;ProximityMode mode;
        final Map<UUID,BossBar> individualBars=new LinkedHashMap<>();
        final ContactPalette contactPalette=new ContactPalette();
    }
    private final JavaPlugin plugin;
    private final CityVotes votes;
    private final PartyModule party;
    private final double detectionRadius;
    private final ProximityMode defaultMode;
    private final int maxIndividualBars;
    private final File preferenceFile;
    private final YamlConfiguration preferences;
    private final boolean showNearbyCount;
    private final Map<UUID,CityWorld> worlds=new HashMap<>();
    private final Map<UUID,PlayerState> players=new HashMap<>();
    private BukkitTask task;private int cycles;
    private final int refreshCycles;
    public CityLimitsModule(JavaPlugin plugin, PartyModule party){
        this.plugin=plugin;this.party=party;
        double configured=plugin.getConfig().getDouble("playerProximity.radiusBlocks",250.0);
        this.detectionRadius=Double.isFinite(configured) && configured>=8.0?Math.min(1024.0,configured):250.0;
        this.defaultMode=ProximityMode.parse(plugin.getConfig().getString("playerProximity.mode","individual"),ProximityMode.INDIVIDUAL);
        this.maxIndividualBars=Math.max(1,Math.min(6,plugin.getConfig().getInt("playerProximity.maxIndividualBars",4)));
        this.preferenceFile=new File(plugin.getDataFolder(),"player-proximity.yml");
        this.preferences=YamlConfiguration.loadConfiguration(preferenceFile);
        this.showNearbyCount=plugin.getConfig().getBoolean("playerProximity.showNearbyCount",true);
        this.votes=new CityVotes(new File(plugin.getDataFolder(),"city-votes.yml"),plugin.getLogger());
        this.refreshCycles=Math.min(4,Math.max(1,plugin.getConfig().getInt("cityNames.reloadSeconds",30)*2));
    }
    public void enable(){
        for(World w:Bukkit.getWorlds())load(w);
        Bukkit.getPluginManager().registerEvents(this,plugin);
        task=Bukkit.getScheduler().runTaskTimer(plugin,this::poll,1L,10L);
        for(Player p:Bukkit.getOnlinePlayers())refresh(p);
    }
    public void disable(){
        if(task!=null)task.cancel();
        for(PlayerState p:players.values()) {
            removeIndividualBars(p);
            if(p.bar!=null)p.bar.removeAll();
        }
        players.clear();worlds.clear();HandlerList.unregisterAll(this);
    }
    private void load(World world){
        CityWorld state=worlds.computeIfAbsent(world.getUID(), k->new CityWorld());
        File file=new File(world.getWorldFolder(),"metropolis-cities.tsv");
        long modified=file.isFile()?file.lastModified():-1;
        long size=file.isFile()?file.length():-1;
        if(state.modified==modified&&state.size==size)return;
        if(!file.isFile()){state.cities=List.of();state.modified=modified;state.size=size;return;}
        try{
            List<String> lines=Files.readAllLines(file.toPath(),StandardCharsets.UTF_8);
            boolean legacy=!lines.isEmpty() && lines.getFirst().startsWith("METROPOLIS_CITIES_V4\t"+world.getSeed()+"\t");
            boolean current=!lines.isEmpty() && lines.getFirst().startsWith("METROPOLIS_CITIES_V5\t"+world.getSeed()+"\t");
            boolean geographic=!lines.isEmpty() && lines.getFirst().startsWith("METROPOLIS_CITIES_V6\t"+world.getSeed()+"\t");
            if (!legacy && !current && !geographic)
                throw new IllegalArgumentException("unsupported registry header or mismatched seed");
            CityFootprint footprint=null;
            if(geographic){
                String[] header=lines.getFirst().split("\t",-1);
                if(header.length!=9)throw new IllegalArgumentException("invalid geographic city header");
                footprint=new CityFootprint(world.getSeed(),Integer.parseInt(header[3]),Integer.parseInt(header[4]),
                        Double.parseDouble(header[5]),Double.parseDouble(header[6]),
                        Double.parseDouble(header[7]),Double.parseDouble(header[8]));
            }
            List<City> parsed=new ArrayList<>();
            for(String line:lines){
                if(!line.startsWith("CITY\t"))continue;
                String[] f=line.split("\t",-1);
                if(f.length!=11)throw new IllegalArgumentException("invalid city record");
                int a=Integer.parseInt(f[1]), b=Integer.parseInt(f[2]);
                String name=f[3].trim();int x=Integer.parseInt(f[6]),z=Integer.parseInt(f[7]);
                int w=Integer.parseInt(f[8]),h=Integer.parseInt(f[9]);
                if(name.isEmpty()||w<1||h<1||(long)w*h>8_000_000L)throw new IllegalArgumentException("invalid city dimensions");
                Map<Integer,Byte> zones=new HashMap<>();
                try(DataInputStream stream=new DataInputStream(new InflaterInputStream(
                        new ByteArrayInputStream(Base64.getDecoder().decode(f[10]))))) {
                    int count=stream.readInt();
                    if(count<0 || count>Math.min((long)w*h,8_000_000L))throw new IllegalArgumentException("invalid zone count");
                    for(int i=0;i<count;i++){
                        int at=stream.readInt(), rank=stream.readUnsignedByte();
                        if(at<0||at>=(long)w*h||(!geographic&&rank<1)||(legacy ? rank>12 : rank>3))throw new IllegalArgumentException("invalid zone rank");
                        zones.put(at,(byte)(legacy ? fromLegacyZone(rank) : rank));
                    }
                }
                parsed.add(new City(new CityVotes.CityId(world.getUID(),a,b),name,x,z,w,h,
                        Map.copyOf(zones),footprint));
            }
            state.cities=List.copyOf(parsed);state.modified=modified;state.size=size;
            plugin.getLogger().info("Loaded "+parsed.size()+" city boundaries for "+world.getName());
        }catch(Exception ex){plugin.getLogger().log(Level.WARNING,"Invalid city registry; preserving last valid data for "+world.getName(),ex);}
    }
    private Place lookup(Player player){return lookup(player,player.getLocation());}
    private Place lookup(Player player,Location location){
        World world=location.getWorld();
        if(world==null)return null;
        if(!worlds.containsKey(world.getUID()))load(world);
        CityWorld source=worlds.get(world.getUID());
        if(source==null)return null;
        int cx=location.getBlockX()>>4,cz=location.getBlockZ()>>4;
        City selected=null;Zone zone=Zone.WILDERNESS;
        for(City c:source.cities){Zone found=c.zone(cx,cz);if(found.ordinal()>zone.ordinal()){selected=c;zone=found;}}
        return selected==null?null:new Place(selected,zone,votes.name(selected.id,selected.original));
    }
    /** Nearest registered Metropolis city to an outside-city player.
     * Uses the distance to the exported city bounds, not the distance to
     * its centre: a large city's nearest edge can be much closer.
     */
    private String nearestCity(Location location){
        if(location.getWorld()==null)return null;
        CityWorld source=worlds.get(location.getWorld().getUID());
        if(source==null || source.cities.isEmpty())return null;
        int cx=location.getBlockX()>>4,cz=location.getBlockZ()>>4;
        City best=null;long bestDistance=Long.MAX_VALUE;
        for(City city:source.cities){
            long dx=cx<city.x?(long)city.x-cx:cx>=(long)city.x+city.w?(long)cx-((long)city.x+city.w-1):0L;
            long dz=cz<city.z?(long)city.z-cz:cz>=(long)city.z+city.h?(long)cz-((long)city.z+city.h-1):0L;
            long squared=dx*dx+dz*dz;
            if(squared<bestDistance){best=city;bestDistance=squared;}
        }
        return best==null?null:votes.name(best.id,best.original);
    }
    private static boolean same(Place a,Place b){
        if(a==null||b==null)return a==b;
        return a.city.id.equals(b.city.id) && a.zone==b.zone && a.name.equals(b.name);
    }
    private void refresh(Player player){refresh(player,player.getLocation());}
    private void refresh(Player player,Location location){
        if(!player.isOnline())return;
        PlayerState state=players.computeIfAbsent(player.getUniqueId(),k->new PlayerState());
        Place next=lookup(player,location);
        boolean changed=!same(state.place,next);
        state.place=next;
        if(state.mode==null)state.mode=modeFor(player);
        // Even a solitary player outside city limits retains the familiar
        // white HUD with a meaningful empty-state label and nearest city.
        double nearest=Double.POSITIVE_INFINITY;
        double combined=0.0;
        int count=0;
        double radiusSquared=detectionRadius*detectionRadius;
        List<PlayerRange> contacts=state.mode==ProximityMode.INDIVIDUAL?new ArrayList<>():null;
        for(Player target:Bukkit.getOnlinePlayers()){
            if(target.getUniqueId().equals(player.getUniqueId()) || !target.isOnline()
                    || target.isDead() || target.getGameMode()==GameMode.SPECTATOR
                    || !target.getWorld().equals(location.getWorld()) || !player.canSee(target))continue;
            if(party!=null && party.sameParty(player,target))continue;
            double squared=location.distanceSquared(target.getLocation());
            if(!(squared>=0.0) || squared>=radiusSquared)continue;
            count++;
            if(squared<nearest)nearest=squared;
            if(state.mode==ProximityMode.COMBINED)
                combined=ProximityLevel.combine(combined,ProximityLevel.value(squared,detectionRadius));
            if(contacts!=null)contacts.add(new PlayerRange(target,squared));
        }
        // Preserve the original city/zone appearance. Outside the city,
        // distinguish solitude from detected players and show the nearest city.
        // Recompute the title even when player count is unchanged: walking
        // through wilderness can change which city is closest.
        String displayTitle=title(next,count,next==null?nearestCity(location):null);
        if(changed || state.bar==null)show(player,state,displayTitle);
        if(state.bar!=null){
            if(contacts!=null){
                if(state.bar.getProgress()!=0.0)state.bar.setProgress(0.0);
                updateIndividualBars(player,state,contacts);
            }else{
                removeIndividualBars(state);
                double value=state.mode==ProximityMode.COMBINED?combined:ProximityLevel.value(nearest,detectionRadius);
                if(Math.abs(state.bar.getProgress()-value)>0.001)state.bar.setProgress(value);
            }
            if(!Objects.equals(state.bar.getTitle(),displayTitle))
                state.bar.setTitle(displayTitle);
        }else removeIndividualBars(state);
        state.nearbyCount=count;
    }
    private ProximityMode modeFor(Player player){
        return ProximityMode.parse(preferences.getString("players."+player.getUniqueId()+".mode"),defaultMode);
    }
    private static void removeIndividualBars(PlayerState state){
        for(BossBar bar:state.individualBars.values())bar.removeAll();
        state.individualBars.clear();state.contactPalette.clear();
    }
    private void updateIndividualBars(Player viewer,PlayerState state,List<PlayerRange> contacts){
        contacts.sort(Comparator.comparingDouble(PlayerRange::squaredDistance)
            .thenComparing(p->p.target().getUniqueId()));
        if(contacts.size()>maxIndividualBars)contacts=contacts.subList(0,maxIndividualBars);
        Set<UUID> chosen=new HashSet<>();
        List<ContactPalette.Group> colorGroups=new ArrayList<>(contacts.size());
        for(PlayerRange contact:contacts){
            Player target=contact.target();
            chosen.add(target.getUniqueId());
            UUID groupId=party==null?null:party.partyId(target);
            colorGroups.add(new ContactPalette.Group(
                groupId==null?target.getUniqueId():groupId,groupId!=null));
        }
        // Assign once per party, not per player. These assignments survive
        // distance ordering changes and adjust immediately when a party changes.
        Map<ContactPalette.Group,Integer> palette=state.contactPalette.assign(colorGroups,CONTACT_COLORS.length);
        Iterator<Map.Entry<UUID,BossBar>> current=state.individualBars.entrySet().iterator();
        while(current.hasNext()){
            Map.Entry<UUID,BossBar> entry=current.next();
            if(chosen.contains(entry.getKey()))continue;
            entry.getValue().removeAll();current.remove();
        }
        for(int i=0;i<contacts.size();i++){
            PlayerRange contact=contacts.get(i);
            Player target=contact.target();UUID id=target.getUniqueId();
            BarColor color=CONTACT_COLORS[palette.get(colorGroups.get(i))];
            BossBar bar=state.individualBars.get(id);
            if(bar==null){
                bar=Bukkit.createBossBar("",color,BarStyle.SOLID);
                bar.addPlayer(viewer);bar.setVisible(true);
                state.individualBars.put(id,bar);
            }else if(bar.getColor()!=color){
                bar.setColor(color); // Respond to live invites, leaving and disbanding.
            }
            int blocks=(int)Math.round(Math.sqrt(contact.squaredDistance()));
            bar.setTitle(ChatColor.AQUA+target.getName()+ChatColor.GRAY+"  ·  "+blocks+" blocks");
            double level=ProximityLevel.value(contact.squaredDistance(),detectionRadius);
            if(Math.abs(bar.getProgress()-level)>0.001)bar.setProgress(level);
        }
    }
    /** Public player command, independent of city membership and admin permissions. */
    public boolean proximityCommand(CommandSender sender,String[] args){
        if(!(sender instanceof Player player)){
            sender.sendMessage("Only players can change their proximity display.");return true;
        }
        PlayerState state=players.computeIfAbsent(player.getUniqueId(),id->new PlayerState());
        if(state.mode==null)state.mode=modeFor(player);
        if(args.length==0 || args[0].equalsIgnoreCase("status")){
            player.sendMessage(ChatColor.GOLD+"Proximity HUD: "+ChatColor.WHITE+state.mode.label()
                +ChatColor.GRAY+" ("+(int)detectionRadius+" block radius)");
            player.sendMessage(ChatColor.GRAY+"Switch with /proximity closest, combined, or individual."
                +" Individual shows up to "+maxIndividualBars+" colored contact bars.");
            return true;
        }
        ProximityMode requested=ProximityMode.parse(args[0],null);
        if(args.length!=1 || requested==null){
            player.sendMessage(ChatColor.YELLOW+"Usage: /proximity <closest|combined|individual|status>");return true;
        }
        if(state.mode!=requested){
            state.mode=requested;
            removeIndividualBars(state);
            preferences.set("players."+player.getUniqueId()+".mode",requested.label());
            try{preferences.save(preferenceFile);}
            catch(IOException ex){plugin.getLogger().log(Level.WARNING,"Could not save player proximity preference",ex);
                player.sendMessage(ChatColor.YELLOW+"Mode changed, but could not save it for next restart.");}
        }
        refresh(player);
        player.sendMessage(ChatColor.GREEN+"Proximity display: "+ChatColor.WHITE+requested.label());
        return true;
    }
    private String title(Place place,int count,String nearestCity){
        if(place==null)return outsideTitle(count,nearestCity,showNearbyCount);
        return insideTitle(place.name,place.zone.label,count,showNearbyCount);
    }
    /** Same empty-player state in city and wilderness, preserving the gold city/zone header. */
    static String insideTitle(String name,String zoneLabel,int count,boolean showCount){
        String base=ChatColor.GOLD+name+"  ·  "+zoneLabel;
        if(count==0)base+=ChatColor.GRAY+"  ·  No Nearby Players";
        else if(showCount)base+=ChatColor.GRAY+"  ·  "+count+" nearby";
        return base;
    }
    /** Reuses the existing gold/gray style and single white boss bar. */
    static String outsideTitle(int count,String nearestCity,boolean showCount){
        String base=ChatColor.GRAY+(count==0?"No Nearby Players":"Nearby Players");
        if(showCount && count>0)base+=ChatColor.GRAY+"  ·  "+count+" nearby";
        if(nearestCity!=null)base+=ChatColor.GRAY+"  ·  "+ChatColor.GOLD+"Nearest City: "+nearestCity;
        return base;
    }
    private void show(Player player,PlayerState state,String displayTitle){
        if(!plugin.getConfig().getBoolean("cityNames.showIndicator",true)){
            if(state.bar!=null){state.bar.removeAll();state.bar=null;}removeIndividualBars(state);return;
        }
        // Preserve the same white boss bar, no new HUD element or styling.
        if(state.bar==null){
            state.bar=Bukkit.createBossBar(displayTitle,BarColor.WHITE,BarStyle.SOLID);
            state.bar.setProgress(0.0);
        }
        else state.bar.setTitle(displayTitle);
        state.bar.addPlayer(player);state.bar.setVisible(true);
    }
    private void poll(){
        if(++cycles>=refreshCycles){cycles=0;for(World w:Bukkit.getWorlds())load(w);}
        for(Player player:Bukkit.getOnlinePlayers())refresh(player);
        players.keySet().removeIf(id->{Player p=Bukkit.getPlayer(id);if(p!=null&&p.isOnline())return false;
            PlayerState previous=players.get(id);removeIndividualBars(previous);
            if(previous.bar!=null)previous.bar.removeAll();return true;});
    }
    @EventHandler public void move(PlayerMoveEvent event){
        if(event.getTo()==null)return;
        if(event.getFrom().getWorld().equals(event.getTo().getWorld()) &&
                event.getFrom().getBlockX()==event.getTo().getBlockX() &&
                event.getFrom().getBlockZ()==event.getTo().getBlockZ())return;
        refresh(event.getPlayer(),event.getTo());
    }
    @EventHandler public void join(PlayerJoinEvent event){refresh(event.getPlayer());}
    @EventHandler public void worldChanged(PlayerChangedWorldEvent event){refresh(event.getPlayer());}
    @EventHandler public void quit(PlayerQuitEvent event){
        PlayerState state=players.remove(event.getPlayer().getUniqueId());
        if(state!=null){removeIndividualBars(state);if(state.bar!=null)state.bar.removeAll();}
    }
    public boolean command(CommandSender sender,String[] args){
        if(!(sender instanceof Player player)){sender.sendMessage("Only players standing in a city can vote.");return true;}
        Place place=lookup(player);
        if(place==null){player.sendMessage(ChatColor.RED+"Stand anywhere within a named city's boundaries.");return true;}
        City city=place.city;
        if(args.length==1&&args[0].equalsIgnoreCase("list")){
            player.sendMessage(ChatColor.GOLD+"City names for "+votes.name(city.id,city.original)+" ("+votes.totalVotes(city.id)+" votes)");
            votes.counts(city.id,city.original).entrySet().stream()
                .sorted(Comparator.<Map.Entry<String,Integer>>comparingInt(Map.Entry::getValue).reversed().thenComparing(Map.Entry::getKey))
                .forEach(e->player.sendMessage(ChatColor.GRAY+"  "+e.getKey()+": "+e.getValue()+
                        (e.getKey().equals(votes.name(city.id,city.original))?ChatColor.GREEN+" (current)":"")));
            return true;
        }
        if(args.length>=2&&args[0].equalsIgnoreCase("vote")){
            try{
                CityVotes.VoteResult result=votes.vote(city.id,city.original,player.getUniqueId(),String.join(" ",Arrays.copyOfRange(args,1,args.length)));
                if(!result.changed()){player.sendMessage(ChatColor.YELLOW+"You already voted for that name here.");return true;}
                player.sendMessage(ChatColor.GREEN+"Your vote was recorded. Current name: "+result.winner());
                if(result.renamed()){
                    Bukkit.broadcastMessage(ChatColor.GOLD+"The city "+place.name+" is now called "+result.winner()+"!");
                    for(Player p:Bukkit.getOnlinePlayers())refresh(p);
                }
            }catch(IllegalArgumentException|IllegalStateException ex){player.sendMessage(ChatColor.RED+ex.getMessage());}
            return true;
        }
        player.sendMessage(ChatColor.YELLOW+"Usage: /cityname vote <name> or /cityname list");return true;
    }
}
