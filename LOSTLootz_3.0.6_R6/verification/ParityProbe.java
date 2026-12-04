package test;

import net.chestloot.plugin.ChestRoller;
import net.chestloot.plugin.ChestListener;
import net.chestloot.plugin.config.*;
import net.chestloot.plugin.los.LOSModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Chest;
import org.bukkit.inventory.ItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryView;
import org.bukkit.event.inventory.InventoryOpenEvent;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.lang.reflect.Method;
import java.util.*;

public class ParityProbe extends JavaPlugin {
  private int passed=0, failed=0;
  private void check(String name, boolean ok) { if (ok) { passed++; getLogger().info("PARITY PASS " + name); } else { failed++; getLogger().severe("PARITY FAIL " + name); } }
  @Override public void onEnable() {
    try {
      LootConfig cfg=LootConfig.load(Bukkit.getPluginManager().getPlugin("ChestLoot").getDataFolder(),getLogger());
      check("original types.yml parsed",cfg.chestTypes.size()==2 && cfg.chestTypes.containsKey("residential_1") && cfg.chestTypes.containsKey("industrial_2"));
      check("original itemz YAML parsed",cfg.pools.size()==1 && cfg.pools.get("food_1").items.size()==1);
      ChestTypeDef t=cfg.chestTypes.get("residential_1");
      check("XP command amount",t.xpAmount==9);
      check("pool independent chance",t.poolChances.get("food_1")==1.0);
      var roll = new ChestRoller(cfg,getLogger()).roll(t);
      check("independent roll gives 2 apples",roll.items().size()==1 && roll.items().get(0).getType()==Material.APPLE && roll.items().get(0).getAmount()==2);
      check("rolled XP returned",roll.xpAmount()==9);
      check("legacy item display name",roll.items().get(0).getItemMeta().hasDisplayName());
      Method normalize=Class.forName("net.chestloot.plugin.ChestListener",true,Bukkit.getPluginManager().getPlugin("ChestLoot").getClass().getClassLoader()).getDeclaredMethod("normalizedName",Chest.class);
      normalize.setAccessible(true);
      World world=Bukkit.getWorlds().get(0);
      var b=world.getBlockAt(world.getSpawnLocation().getBlockX()+5,world.getSpawnLocation().getBlockY()+2,world.getSpawnLocation().getBlockZ()+5);
      b.setType(Material.CHEST);
      Chest c=(Chest)b.getState();
      c.customName(Component.text("§aindustrial_2"));c.update(true,false);
      check("literal §a prefix is normalized", "industrial_2".equals(normalize.invoke(null,b.getState())));
      c=(Chest)b.getState(); c.customName(Component.text("industrial_2", NamedTextColor.GREEN)); c.update(true,false);
      check("component §a prefix is normalized", "industrial_2".equals(normalize.invoke(null,b.getState())));
      NamespacedKey rolled=new NamespacedKey(Bukkit.getPluginManager().getPlugin("ChestLoot"),"rolled");
      c=(Chest)b.getState();c.getPersistentDataContainer().set(rolled,PersistentDataType.BOOLEAN,true);c.update(true,false);
      check("chest rolled marker persists",Boolean.TRUE.equals(((Chest)b.getState()).getPersistentDataContainer().get(rolled,PersistentDataType.BOOLEAN)));
      // Integration-level handler check: real Paper chest block + real InventoryOpenEvent,
      // with a lightweight Player proxy (no client connection needed).
      c=(Chest)b.getState();
      c.getPersistentDataContainer().remove(rolled);
      c.customName(Component.text("§aresidential_1"));
      c.update(true, false);
      Chest opening=(Chest)b.getState();
      opening.getBlockInventory().clear();
      AtomicInteger exp=new AtomicInteger(0);
      Player fake=(Player) Proxy.newProxyInstance(Player.class.getClassLoader(),new Class<?>[]{Player.class},(o,m,a)->{
        if (m.getName().equals("getName")) return "ProbePlayer";
        if (m.getName().equals("giveExp")) {exp.addAndGet((Integer)a[0]);return null;}
        if (m.getName().equals("getUniqueId")) return UUID.fromString("00000000-0000-0000-0000-000000001234");
        if (m.getName().equals("toString")) return "ProbePlayer";
        if (m.getReturnType()==boolean.class) return false;
        if (m.getReturnType()==int.class) return 0;
        if (m.getReturnType()==double.class) return 0.0;
        if (m.getReturnType()==long.class) return 0L;
        return null;
      });
      InventoryView view=(InventoryView)Proxy.newProxyInstance(InventoryView.class.getClassLoader(),new Class<?>[]{InventoryView.class},(o,m,a)->{
        if (m.getName().equals("getPlayer")) return fake;
        if (m.getName().equals("getTopInventory")) return opening.getBlockInventory();
        if (m.getName().equals("getType")) return org.bukkit.event.inventory.InventoryType.CHEST;
        if (m.getReturnType()==boolean.class) return false;
        if (m.getReturnType()==int.class) return 0;
        return null;
      });
      ChestListener listener=new ChestListener(Bukkit.getPluginManager().getPlugin("ChestLoot"),cfg);
      listener.onOpen(new InventoryOpenEvent(view));
      check("real chest first-open loot",opening.getBlockInventory().getItem(0)!=null && opening.getBlockInventory().getItem(0).getType()==Material.APPLE);
      check("real chest once-only XP",exp.get()==9);
      check("real chest rolled PDC persists",Boolean.TRUE.equals(((Chest)b.getState()).getPersistentDataContainer().get(rolled,PersistentDataType.BOOLEAN)));
      listener.onOpen(new InventoryOpenEvent(view));
      check("repeat open does not re-grant XP",exp.get()==9);
      check("repeat open does not reroll contents",opening.getBlockInventory().getItem(0)!=null && opening.getBlockInventory().getItem(0).getAmount()==2);
      // Create a physically joined 54-slot double chest; verify both halves are marked once.
      var leftBlock=world.getBlockAt(world.getSpawnLocation().getBlockX()+8,world.getSpawnLocation().getBlockY()+2,world.getSpawnLocation().getBlockZ()+8);
      var rightBlock=leftBlock.getRelative(1,0,0);
      leftBlock.setType(Material.CHEST);rightBlock.setType(Material.CHEST);
      var leftData=(org.bukkit.block.data.type.Chest)leftBlock.getBlockData();
      leftData.setFacing(org.bukkit.block.BlockFace.NORTH);
      leftData.setType(org.bukkit.block.data.type.Chest.Type.LEFT);
      var rightData=(org.bukkit.block.data.type.Chest)rightBlock.getBlockData();
      rightData.setFacing(org.bukkit.block.BlockFace.NORTH);
      rightData.setType(org.bukkit.block.data.type.Chest.Type.RIGHT);
      leftBlock.setBlockData(leftData,false);rightBlock.setBlockData(rightData,false);
      Chest leftChest=(Chest)leftBlock.getState();
      leftChest.getPersistentDataContainer().remove(rolled);
      leftChest.customName(Component.text("residential_1",NamedTextColor.GREEN));leftChest.update(true,false);
      Chest rightChest=(Chest)rightBlock.getState();
      rightChest.getPersistentDataContainer().remove(rolled);
      rightChest.update(true,false);
      var paired=((Chest)leftBlock.getState()).getInventory();
      paired.clear();
      check("double chest recognized 54 slots",paired.getSize()==54);
      if (paired.getSize()==54) {
        AtomicInteger doubleXp=new AtomicInteger(0);
        Player doublePlayer=(Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class<?>[]{Player.class},(o,m,a)->{
          if(m.getName().equals("getName"))return "DoubleTester";
          if(m.getName().equals("giveExp")){doubleXp.addAndGet((Integer)a[0]);return null;}
          if(m.getReturnType()==boolean.class)return false;
          if(m.getReturnType()==int.class)return 0;
          return null;
        });
        InventoryView dv=(InventoryView)Proxy.newProxyInstance(InventoryView.class.getClassLoader(),new Class<?>[]{InventoryView.class},(o,m,a)->{
          if(m.getName().equals("getPlayer"))return doublePlayer;
          if(m.getName().equals("getTopInventory"))return paired;
          if(m.getReturnType()==boolean.class)return false;
          if(m.getReturnType()==int.class)return 0;
          return null;
        });
        listener.onOpen(new InventoryOpenEvent(dv));
        check("double chest loot appears",paired.getItem(0)!=null && paired.getItem(0).getType()==Material.APPLE);
        check("double chest both halves marked",Boolean.TRUE.equals(((Chest)leftBlock.getState()).getPersistentDataContainer().get(rolled,PersistentDataType.BOOLEAN)) && Boolean.TRUE.equals(((Chest)rightBlock.getState()).getPersistentDataContainer().get(rolled,PersistentDataType.BOOLEAN)));
        check("double chest XP granted once",doubleXp.get()==9);
        listener.onOpen(new InventoryOpenEvent(dv));
        check("double chest no second XP",doubleXp.get()==9);
      }
      check("WOOD_SPADE legacy material", net.chestloot.plugin.legacy.LegacyMaterials.resolve("WOOD_SPADE",0,"",getLogger()) == Material.WOODEN_SHOVEL);
      check("GOLD_AXE legacy material", net.chestloot.plugin.legacy.LegacyMaterials.resolve("GOLD_AXE",0,"",getLogger()) == Material.GOLDEN_AXE);
      check("INK_SACK legacy damage color", net.chestloot.plugin.legacy.LegacyMaterials.resolve("INK_SACK",4,"",getLogger()) == Material.LAPIS_LAZULI);
      check("DAMAGE_ALL legacy enchant", net.chestloot.plugin.legacy.LegacyEnchants.resolve("DAMAGE_ALL",getLogger()) != null);
      check("potion splash flag", net.chestloot.plugin.legacy.PotionDecoder.decode(0x4001).splash());
      check("potion healing ID", "healing".equals(net.chestloot.plugin.legacy.PotionDecoder.decode(5).effect()));
      int cases=0;
      for(boolean same: new boolean[]{false,true}) for(boolean hide: new boolean[]{false,true}) for(boolean enabled: new boolean[]{false,true}) for(boolean los:new boolean[]{false,true}) for(boolean far:new boolean[]{false,true}) {
        Boolean actual=LOSModule.decision(same,far?200.0:50.0,100.0,hide,enabled,los);
        Boolean expected;
        if (!same) expected = enabled ? Boolean.FALSE : null;
        else if (far) expected = hide ? Boolean.FALSE : null;
        else expected = !enabled ? Boolean.TRUE : Boolean.valueOf(los);
        check("LOS decision case #"+(++cases),Objects.equals(actual,expected));
      }
      check("/lost debug status registered",Bukkit.dispatchCommand(Bukkit.getConsoleSender(),"lost debug status"));
      check("/lost debug los registered",Bukkit.dispatchCommand(Bukkit.getConsoleSender(),"lost debug los"));
      check("/lost debug scoreboard registered",Bukkit.dispatchCommand(Bukkit.getConsoleSender(),"lost debug scoreboard"));
      check("/lost debug off registered",Bukkit.dispatchCommand(Bukkit.getConsoleSender(),"lost debug off"));
      check("/chestloot reload registered",Bukkit.dispatchCommand(Bukkit.getConsoleSender(),"chestloot reload"));
      getLogger().info("PARITY SUMMARY passed="+passed+" failed="+failed);
      Bukkit.getScheduler().runTaskLater(this,() -> Bukkit.shutdown(),40);
    } catch(Throwable e) {getLogger().severe("PARITY EXCEPTION "+e);e.printStackTrace();Bukkit.getScheduler().runTaskLater(this,()->Bukkit.shutdown(),40);}
  }
}
