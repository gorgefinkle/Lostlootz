package net.chestloot.plugin.cities;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Logger;

/** Persistent per-city one-player-one-vote ledger. City IDs depend on world UUID and Metropolis site coordinates, never names. */
public final class CityVotes {
    public record CityId(UUID world, int a, int b) {
        public String key(){return world+"_"+a+"_"+b;}
        public static CityId parse(String key) {
            String[] part=key.split("_",-1);
            if(part.length!=3)throw new IllegalArgumentException("Bad city key: "+key);
            return new CityId(UUID.fromString(part[0]),Integer.parseInt(part[1]),Integer.parseInt(part[2]));
        }
    }
    private static final class Ballot {
        String incumbent;
        final Map<UUID,String> votes=new LinkedHashMap<>();
    }
    public record VoteResult(boolean changed, boolean renamed, String winner, Map<String,Integer> counts) {}
    private final Map<CityId,Ballot> cities=new HashMap<>();
    private final File file;
    private final Logger log;
    public CityVotes(File file, Logger log) {this.file=file;this.log=log; load();}

    public String name(CityId id,String original) {
        Ballot b=cities.get(id);
        return b==null || b.incumbent==null || b.incumbent.isBlank()?original:b.incumbent;
    }
    public Map<String,Integer> counts(CityId id,String original){
        Ballot b=cities.get(id);
        Map<String,Integer> count=new LinkedHashMap<>();
        count.put(name(id,original),0);
        count.putIfAbsent(original,0);
        if(b!=null)for(String vote:b.votes.values())count.merge(vote,1,Integer::sum);
        return Map.copyOf(count);
    }
    public int totalVotes(CityId id){Ballot b=cities.get(id);return b==null?0:b.votes.size();}
    public VoteResult vote(CityId id,String original,UUID player,String suggestion) {
        String proposal=suggestion.trim().replaceAll("\\s+"," ");
        if(!validName(proposal))throw new IllegalArgumentException("Use 2–32 letters/numbers, spaces, apostrophes or hyphens; no formatting codes.");
        Ballot b=cities.computeIfAbsent(id,k->new Ballot());
        if(b.incumbent==null)b.incumbent=original;
        // Preserve original spelling or first proposed spelling for case-insensitive duplicates.
        if(original.equalsIgnoreCase(proposal))proposal=original;
        else if(b.incumbent.equalsIgnoreCase(proposal))proposal=b.incumbent;
        else for(String old:b.votes.values())if(old.equalsIgnoreCase(proposal)){proposal=old;break;}
        String previousName=b.incumbent;
        String old=b.votes.put(player,proposal);
        boolean changed=!proposal.equals(old);
        if(!changed)return new VoteResult(false,false,b.incumbent,counts(id,original));
        Map<String,Integer> tally=counts(id,original);
        int incumbentVotes=tally.getOrDefault(b.incumbent,0);
        String winning=b.incumbent;
        int highest=incumbentVotes;
        for(var entry:tally.entrySet())if(entry.getValue()>highest){highest=entry.getValue();winning=entry.getKey();}
        boolean renamed=!winning.equals(b.incumbent);
        b.incumbent=winning;
        if(!save()){
            if(old==null)b.votes.remove(player);else b.votes.put(player,old);
            b.incumbent=previousName;
            throw new IllegalStateException("Could not save the city vote database. Your vote was NOT recorded.");
        }
        return new VoteResult(true,renamed,winning,counts(id,original));
    }
    public static boolean validName(String name){
        return name!=null && name.length()>=2 && name.length()<=32 &&
                name.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} '\\-]*") &&
                !name.contains("§") && !name.contains("&");
    }
    private void load(){
        if(!file.isFile())return;
        try {
            YamlConfiguration y=YamlConfiguration.loadConfiguration(file);
            ConfigurationSection root=y.getConfigurationSection("cities");
            if(root==null)return;
            for(String key:root.getKeys(false)){
                try {
                    CityId id=CityId.parse(key);
                    ConfigurationSection section=root.getConfigurationSection(key);if(section==null)continue;
                    Ballot b=new Ballot();b.incumbent=section.getString("current");
                    ConfigurationSection votes=section.getConfigurationSection("votes");
                    if(votes!=null)for(String voter:votes.getKeys(false)){
                        String value=votes.getString(voter);
                        if(validName(value))b.votes.put(UUID.fromString(voter),value);
                    }
                    cities.put(id,b);
                }catch(Exception ex){log.warning("Skipping invalid city vote record "+key+": "+ex.getMessage());}
            }
        }catch(Exception ex){log.warning("Could not read existing city vote database: "+ex);}
    }
    private boolean save(){
        try {
            YamlConfiguration y=new YamlConfiguration();
            y.set("version",1);
            for(var entry:cities.entrySet()){
                String base="cities."+entry.getKey().key();
                Ballot b=entry.getValue();
                y.set(base+".current",b.incumbent);
                for(var vote:b.votes.entrySet())y.set(base+".votes."+vote.getKey(),vote.getValue());
            }
            Files.createDirectories(file.toPath().getParent());
            Path tmp=file.toPath().resolveSibling(file.getName()+".tmp");
            Files.writeString(tmp,y.saveToString(),StandardCharsets.UTF_8);
            try{Files.move(tmp,file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}
            return true;
        }catch(Exception ex){log.severe("Unable to persist city votes: "+ex);return false;}
    }
}
