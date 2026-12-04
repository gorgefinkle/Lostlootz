import net.chestloot.plugin.config.*;
import net.chestloot.plugin.legacy.*;
import net.chestloot.plugin.ChestRoller;
import org.bukkit.Material;
import java.io.*;
import java.util.*;
import java.util.logging.*;
public class ModernizationAudit {
  public static void main(String[] args){
    Logger log=Logger.getLogger("ModernizationAudit");log.setLevel(Level.OFF);
    LootConfig cfg=LootConfig.load(new File(args[0]),log);
    System.out.println("Loaded chests="+cfg.chestTypes.size()+" pools="+cfg.pools.size());
    Map<String,Integer> misses=new TreeMap<>();int total=0,matched=0,books=0,stored=0,fireworks=0,leather=0;
    for(ItemPool pool:cfg.pools.values())for(PoolItem item:pool.items){
      if(item.legacyType.toLowerCase().startsWith("qa:"))continue;
      Material m=LegacyMaterials.resolve(item.legacyType,item.damage,item.key,log);total++;
      if(m!=null){matched++;if(item.bookPages.size()>0)books++;if(!item.storedEnchants.isEmpty())stored++;if(!item.fireworkEffects.isEmpty())fireworks++;if(!item.leatherColor.isEmpty())leather++;}
      else misses.merge(item.legacyType+" ("+item.key+")",1,Integer::sum);
    }
    System.out.println("Materials="+matched+"/"+total+"; books="+books+" storedEnchant="+stored+" fireworks="+fireworks+" leather="+leather);
    System.out.println("Missing materials="+misses);
    System.out.println("Level1 eligible (strict grade gate): " + ChestRoller.eligiblePool("armor_1",1)+" "+ChestRoller.eligiblePool("armor_4",1)+" "+ChestRoller.eligiblePool("legendary",1));
    if(cfg.chestTypes.size()<35||cfg.pools.size()<60)System.exit(2);
  }
}
