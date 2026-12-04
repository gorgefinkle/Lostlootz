package net.chestloot.plugin;

import net.chestloot.plugin.config.ChestTypeDef;
import net.chestloot.plugin.config.LootConfig;
import net.chestloot.plugin.integrations.QualityArmoryBridge;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import java.lang.reflect.Method;
import java.util.*;

/** Read-only admin diagnostics: probes the real QualityArmory API and live LOSTLootz rolls.
 * No chests, player inventories, or rolled markers are modified. */
public final class ArmoryDiagnostics {
    private ArmoryDiagnostics() {}
    public static void run(JavaPlugin plugin, CommandSender who, LootConfig cfg, String[] args) {
        if(args.length < 2) { msg(plugin,who,"Usage: /lostlootz debug <armory|chest [type] [rolls]>"); return; }
        if(args[1].equalsIgnoreCase("armory")) { armory(plugin,who); return; }
        if(args[1].equalsIgnoreCase("chest")) {
            String type=args.length>=3?args[2].toLowerCase(Locale.ROOT):"industrial_3";
            int rolls=30;
            if(args.length>=4)try{rolls=Integer.parseInt(args[3]);}catch(NumberFormatException ex){msg(plugin,who,"Invalid count: "+args[3]);return;}
            rolls=Math.min(200,Math.max(1,rolls));
            chest(plugin,who,cfg,type,rolls);
            return;
        }
        msg(plugin,who,"Usage: /lostlootz debug <armory|chest [type] [rolls]>");
    }
    private static void armory(JavaPlugin plugin,CommandSender who) {
        boolean enabled=plugin.getConfig().getBoolean("qualityArmory.enabled",true);
        Plugin qa=Bukkit.getPluginManager().getPlugin("QualityArmory");
        msg(plugin,who,"QA config="+enabled+" plugin="+(qa==null?"MISSING":qa.getDescription().getVersion()+" enabled="+qa.isEnabled()));
        if(!enabled || qa==null || !qa.isEnabled()) {msg(plugin,who,"FAIL: QA loot is unavailable. No actual QA items can be awarded.");return;}
        try {
            Class<?> api=Class.forName("me.zombie_striker.qg.api.QualityArmory",true,qa.getClass().getClassLoader());
            for(String kind:new String[]{"getGuns","getAmmo"}){
                Iterator<?> it=(Iterator<?>)api.getMethod(kind).invoke(null);
                int count=0;List<String> sample=new ArrayList<>();
                while(it.hasNext()){
                    Object obj=it.next();String name=String.valueOf(obj.getClass().getMethod("getName").invoke(obj));
                    if(sample.size()<12)sample.add(name);
                    count++;
                }
                msg(plugin,who,kind+" registered="+count+" examples="+sample);
                if(count==0)msg(plugin,who,"FAIL: No QA entries registered for "+kind);
            }
            Method isGun=api.getMethod("isGun",ItemStack.class),isAmmo=api.getMethod("isAmmo",ItemStack.class);
            for(String id:new String[]{"QA:ammo/any","QA:gun/starter","QA:gun/pistol","QA:gun/shotgun","QA:gun/rifle"}){
                ItemStack stack=QualityArmoryBridge.item(id,1,plugin.getLogger());
                boolean gun=stack!=null&&Boolean.TRUE.equals(isGun.invoke(null,stack));
                boolean ammo=stack!=null&&Boolean.TRUE.equals(isAmmo.invoke(null,stack));
                boolean correct=id.contains("ammo/")?ammo:gun;
                msg(plugin,who,(correct?"PASS ":"FAIL ")+id+" -> "+(stack==null?"NULL":stack.getType()+" x"+stack.getAmount())+" isGun="+gun+" isAmmo="+ammo);
            }
        }catch(Exception|LinkageError ex){msg(plugin,who,"FAIL: QA runtime API probe: "+ex);}
    }
    private static void chest(JavaPlugin plugin,CommandSender who,LootConfig cfg,String type,int rolls) {
        if(cfg==null){msg(plugin,who,"FAIL: Loot tables not loaded");return;}
        ChestTypeDef def=cfg.chestTypes.get(type);
        if(def==null){msg(plugin,who,"FAIL: Unknown chest type "+type);return;}
        Plugin qa=Bukkit.getPluginManager().getPlugin("QualityArmory");
        if(qa==null || !qa.isEnabled())msg(plugin,who,"QA is unavailable: QA rolls will be absent in this sample.");
        boolean enabled=plugin.getConfig().getBoolean("qualityArmory.enabled",true);
        int[] min={0,1,2,2,3,3},max={0,3,4,5,6,8};
        List<Integer> lows=plugin.getConfig().getIntegerList("loot.minItemsByLevel");
        List<Integer> highs=plugin.getConfig().getIntegerList("loot.maxItemsByLevel");
        for(int level=1;level<=5;level++){
            if(lows.size()>level)min[level]=Math.max(0,Math.min(27,lows.get(level)));
            if(highs.size()>level)max[level]=Math.max(min[level],Math.min(27,highs.get(level)));
        }
        ChestRoller roller=new ChestRoller(cfg,plugin.getLogger(),min,max,enabled);
        Method isGun=null,isAmmo=null;
        if(qa!=null&&qa.isEnabled())try{
            Class<?> api=Class.forName("me.zombie_striker.qg.api.QualityArmory",true,qa.getClass().getClassLoader());
            isGun=api.getMethod("isGun",ItemStack.class);isAmmo=api.getMethod("isAmmo",ItemStack.class);
        }catch(ReflectiveOperationException|LinkageError ex){msg(plugin,who,"QA item verification unavailable: "+ex);}
        int gunCount=0,ammoCount=0,total=0,empty=0,failed=0;
        for(int i=0;i<rolls;i++)try{
            List<ItemStack> items=roller.roll(def).items();total+=items.size();if(items.isEmpty())empty++;
            for(ItemStack item:items){
                if(isGun!=null&&Boolean.TRUE.equals(isGun.invoke(null,item)))gunCount++;
                if(isAmmo!=null&&Boolean.TRUE.equals(isAmmo.invoke(null,item)))ammoCount++;
            }
        }catch(Exception|LinkageError ex){failed++;if(failed==1)msg(plugin,who,"FAIL: Roll threw exception: "+ex);}
        msg(plugin,who,"Chest "+type+" rolls="+rolls+" failed="+failed+" avgItems="+String.format(Locale.ROOT,"%.2f",total/(double)rolls)+" empty="+empty+" genuineQA guns="+gunCount+" ammo="+ammoCount);
        msg(plugin,who,"QA configured pools="+def.poolChances.entrySet().stream().filter(e->e.getKey().startsWith("qa_")).toList());
        msg(plugin,who,"Read-only simulation, not a first-open chest test. Low QA drop chances may yield zero in a small sample.");
    }
    private static void msg(JavaPlugin plugin,CommandSender who,String message){
        String full="[LOSTLootz Debug] "+message;
        who.sendMessage(full);
        if(!(who instanceof org.bukkit.command.ConsoleCommandSender))plugin.getLogger().info(full);
    }
}
