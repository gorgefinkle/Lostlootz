import net.chestloot.plugin.ChestRoller;
import net.chestloot.plugin.config.*;
import java.io.File;
import java.util.*;
import java.util.logging.*;
/** Headless regression: progression, single-level pool and starter weapon eligibility. */
public class ArmoryTierAudit {
 private static int checks=0;
 private static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 private static PoolItem item(String type){return new PoolItem("test",Map.of("chance",100,"min",1,"max",1,"iteminfo",Map.of("type",type)));}
 public static void main(String[] args){
  Logger log=Logger.getAnonymousLogger();log.setLevel(Level.OFF);
  LootConfig cfg=LootConfig.load(new File(args[0]),log);
  PoolItem low=item("QA:gun/starter"),strong=item("QA:gun/rifle"),ammo=item("QA:ammo/any");
  check(!ChestRoller.eligibleItem(low,1,"qa_guns_2"),"starter denied at L1");
  check(ChestRoller.eligibleItem(low,2,"qa_guns_2"),"starter allowed L2");
  check(!ChestRoller.eligibleItem(strong,3,"qa_guns_4"),"high power denied L3");
  check(ChestRoller.eligibleItem(strong,4,"qa_guns_4"),"high power allowed L4");
  check(ChestRoller.eligibleItem(ammo,1,"qa_ammo_1"),"ammo allowed at L1");
  for(int level=1;level<=5;level++){
   String pool="qa_ammo_"+level;
   check(cfg.pools.containsKey(pool),"missing "+pool);
   check(cfg.pools.get(pool).items.size()==1,"one ammo choice in "+pool);
   PoolItem p=cfg.pools.get(pool).items.get(0);
   check(p.min>=1 && p.max<=(level==1?3:level==2?5:level==3?8:level==4?12:18),"ammo cap "+pool);
   for(var ent:cfg.chestTypes.entrySet()){
    if(!ent.getKey().endsWith("_"+level))continue;
    check(ent.getValue().poolChances.containsKey(pool),"ammo missing in "+ent.getKey());
    check(ent.getValue().poolChances.keySet().stream().filter(s->s.startsWith("qa_ammo_")).count()==1,"multiple ammo pools in "+ent.getKey());
    if(level==1)check(ent.getValue().poolChances.keySet().stream().noneMatch(s->s.startsWith("qa_guns_")),"level1 firearm "+ent.getKey());
   }
  }
  System.out.println("PASS "+checks+" Armory tier and ammo-budget assertions");
 }
}
