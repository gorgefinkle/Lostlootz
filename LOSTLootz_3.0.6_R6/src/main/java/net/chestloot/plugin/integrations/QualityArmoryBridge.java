package net.chestloot.plugin.integrations;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.Method;
import java.util.*;
import java.util.logging.Logger;

/** Optional API-only integration; uses real QualityArmory registered items (not fake model-data mimics). */
public final class QualityArmoryBridge {
    private static final Set<String> warned=new HashSet<>();
    private QualityArmoryBridge(){}
    public static boolean refersToQualityArmory(String type){return type!=null&&type.toUpperCase(Locale.ROOT).matches("^(QA|QUALITYARMORY):.*");}
    public static boolean isGun(String type){return refersToQualityArmory(type)&&type.toLowerCase(Locale.ROOT).contains("gun/");}
    public static ItemStack item(String type,int amount,Logger log){
        Plugin qa=Bukkit.getPluginManager().getPlugin("QualityArmory");
        if(qa==null||!qa.isEnabled()){warn(log,"missing","QualityArmory is absent/disabled; optional gun and ammo loot is skipped.");return null;}
        String id=type.substring(type.indexOf(':')+1).trim();
        try{
            Class<?> api=Class.forName("me.zombie_striker.qg.api.QualityArmory",true,qa.getClass().getClassLoader());
            if(id.regionMatches(true,0,"gun/",0,4)||id.regionMatches(true,0,"ammo/",0,5)){
                boolean guns=id.regionMatches(true,0,"gun/",0,4);
                String filter=id.substring(id.indexOf('/')+1).toLowerCase(Locale.ROOT);
                if(filter.equals("any")||filter.equals("pistol")||filter.equals("rifle")||filter.equals("shotgun")||filter.equals("starter")){
                    Iterator<?> registered=(Iterator<?>)api.getMethod(guns?"getGuns":"getAmmo").invoke(null);
                    List<String> matches=new ArrayList<>();
                    while(registered.hasNext()){
                        Object obj=registered.next();String name=String.valueOf(obj.getClass().getMethod("getName").invoke(obj));
                        if((filter.equals("starter") && guns && name.toLowerCase(Locale.ROOT).matches(".*(glock|m1911|1911|cz.?75|beretta|9mm.pistol).*")) ||
                            (filter.equals("any")) || (filter.equals("pistol") && name.toLowerCase(Locale.ROOT).contains(filter)) ||
                            (filter.equals("pistol")&&name.toLowerCase(Locale.ROOT).matches(".*(glock|colt|m1911|revolver|magnum|cz\\.?75).*")) ||
                            (filter.equals("rifle")&&name.toLowerCase(Locale.ROOT).matches(".*(ak47|ak-47|m4|famas|sks|aug|scar).*")) ||
                            (filter.equals("shotgun")&&name.toLowerCase(Locale.ROOT).matches(".*(remington|spas|mossberg|aa12|sawed.off).*")))matches.add(name);
                    }
                    if(matches.isEmpty()){
                        warn(log,"no-match:"+id,"No QualityArmory registered "+filter+" entries. Edit QA item IDs in the loot config.");return null;
                    }
                    id=matches.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(matches.size()));
                }else id=id.substring(id.indexOf('/')+1);
            }
            Method factory=api.getMethod("getCustomItemAsItemStack",String.class);
            Object result=factory.invoke(null,id);
            if(!(result instanceof ItemStack stack)||stack.getType().isAir()){
                warn(log,"id:"+id,"QualityArmory item not registered: "+id);return null;
            }
            ItemStack copy=stack.clone();copy.setAmount(Math.max(1,Math.min(copy.getMaxStackSize(),amount)));
            return copy;
        }catch(ReflectiveOperationException|LinkageError ex){
            warn(log,"api","QualityArmory API unavailable/incompatible: "+ex);return null;
        }
    }
    private static void warn(Logger log,String code,String message){if(warned.add(code))log.warning("[LOSTLootz] "+message);}
}
