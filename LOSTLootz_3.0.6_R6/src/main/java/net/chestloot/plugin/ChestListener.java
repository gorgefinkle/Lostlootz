package net.chestloot.plugin;

import net.chestloot.plugin.config.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.regex.Pattern;

/** Compatible with Metropolis colored labels, legacy roll markers and double chests. */
public final class ChestListener implements Listener {
    private static final Pattern NAME=Pattern.compile("^[a-z][a-z0-9_]*_[1-5]$");
    private final JavaPlugin plugin;
    private final LootConfig cfg;
    private final ChestRoller roller;
    // Respect the configured per-tier item limit even when an optional vehicle part is rolled.
    private final int[] maxItemsByLevel;
    private final net.chestloot.plugin.vehicles.VehicleModule vehicles;
    private final NamespacedKey mark;
    private final List<NamespacedKey> historic;

    public ChestListener(JavaPlugin plugin,LootConfig cfg,net.chestloot.plugin.vehicles.VehicleModule vehicles){
        this.vehicles=vehicles;
        this.plugin=plugin;this.cfg=cfg;
        int[] min={0,1,2,2,3,3},max={0,3,4,5,6,8};
        List<Integer> lows=plugin.getConfig().getIntegerList("loot.minItemsByLevel");
        List<Integer> highs=plugin.getConfig().getIntegerList("loot.maxItemsByLevel");
        for(int i=1;i<=5;i++){
            if(lows.size()>i)min[i]=Math.max(0,Math.min(27,lows.get(i)));
            if(highs.size()>i)max[i]=Math.max(min[i],Math.min(27,highs.get(i)));
        }
        this.maxItemsByLevel=max.clone();
        this.roller=new ChestRoller(cfg,plugin.getLogger(),min,max,plugin.getConfig().getBoolean("qualityArmory.enabled",true));
        mark=new NamespacedKey(plugin,"rolled");
        historic=List.of(new NamespacedKey("chestloot","rolled"),
                new NamespacedKey("chestlootz","rolled"),new NamespacedKey("chestlootunified","rolled"));
    }
    /**
     * Prepare placeholder chests BEFORE vanilla creates the inventory window.
     * The title in an InventoryOpenEvent has already been snapshotted, so tile-name
     * changes in that event alone are only visible on the next opening.
     */
    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void onInteract(PlayerInteractEvent event){
        if(event.getAction()!=Action.RIGHT_CLICK_BLOCK || event.useInteractedBlock()==Event.Result.DENY)return;
        Block clicked=event.getClickedBlock();
        if(clicked==null || !(clicked.getState() instanceof Chest chest))return;
        Inventory inventory=chest.getInventory(); // includes both halves of a double chest
        process(event.getPlayer(), inventory, collectChests(inventory.getHolder(),chest), null);
    }

    /** Fallback for chests opened by commands or other plugins, without a block-click. */
    @EventHandler(ignoreCancelled=true)
    public void onOpen(InventoryOpenEvent event){
        if(!(event.getPlayer() instanceof Player player))return;
        Inventory inv=event.getInventory();
        process(player,inv,collectChests(inv.getHolder(),null),event.getView());
    }

    private static List<Chest> collectChests(InventoryHolder holder,Chest fallback){
        List<Chest> halves=new ArrayList<>();
        if(holder instanceof DoubleChest dbl){
            if(dbl.getLeftSide() instanceof Chest left)halves.add(left);
            if(dbl.getRightSide() instanceof Chest right)halves.add(right);
        }else if(holder instanceof Chest chest)halves.add(chest);
        if(halves.isEmpty() && fallback!=null)halves.add(fallback);
        return halves;
    }

    private void process(Player player,Inventory inv,List<Chest> halves,InventoryView view){
        if(halves.isEmpty())return;
        Chest labeled=null;String typeName=null;
        for(Chest chest:halves){
            String name=name(chest);
            if(name!=null && NAME.matcher(name).matches() && cfg.chestTypes.containsKey(name)){
                labeled=chest;typeName=name;break;
            }
        }
        if(labeled==null)return;
        // A marker on EITHER half is authoritative (prevents re-rolls across plugins).
        for(Chest chest:halves)if(isRolled(chest)){
            // Old markers remain authoritative; convert obsolete procedural label
            // without rerolling or awarding XP.
            if(plugin.getConfig().getBoolean("loot.renameAfterRoll",true)){
                renameOldLabel(labeled,typeName);
                updateOpenTitle(view,typeName);
            }
            return;
        }
        handle(player,typeName,inv,halves);
        // If another plugin opened the inventory without a block click, update
        // the already-created view in the same opening, not just the tile state.
        if(plugin.getConfig().getBoolean("loot.renameAfterRoll",true))updateOpenTitle(view,typeName);
    }

    private void updateOpenTitle(InventoryView view,String typeName){
        if(view==null)return;
        String readable=readableTitle(typeName);
        if(readable.equals(view.getTitle()))return;
        try{view.setTitle(readable);}
        catch(IllegalArgumentException | IllegalStateException | UnsupportedOperationException ex){
            plugin.getLogger().warning("Could not update first-open chest title for "+typeName+": "+ex.getMessage());
        }
    }
    private boolean isRolled(Chest chest){
        if(Boolean.TRUE.equals(chest.getPersistentDataContainer().get(mark,PersistentDataType.BOOLEAN)))return true;
        for(NamespacedKey key:historic){
            if(Boolean.TRUE.equals(chest.getPersistentDataContainer().get(key,PersistentDataType.BOOLEAN)))return true;
            // Older plugins also used BYTE or INTEGER roll flags.
            Byte b=chest.getPersistentDataContainer().get(key,PersistentDataType.BYTE);
            Integer n=chest.getPersistentDataContainer().get(key,PersistentDataType.INTEGER);
            if((b!=null && b!=0)||(n!=null && n!=0))return true;
        }
        return false;
    }
    private void renameOldLabel(Chest chest,String typeName){
        if(chest==null || !typeName.equals(name(chest)))return;
        chest.customName(Component.text(readableTitle(typeName)));
        chest.update(true,false);
    }
    private static String readableTitle(String typeName){
        String[] words=typeName.split("_");
        String title=words[0].substring(0,1).toUpperCase(Locale.ROOT)+words[0].substring(1);
        return title+" Supplies";
    }
    private void handle(Player player,String typeName,Inventory inventory,List<Chest> chests){
        ChestTypeDef type=cfg.chestTypes.get(typeName);if(type==null)return;
        // Existing contents take priority: never erase a player's inventory/chest.
        boolean occupied=false;
        for(ItemStack stack:inventory.getContents())if(stack!=null && !stack.getType().isAir()){occupied=true;break;}
        if(occupied && plugin.getConfig().getBoolean("loot.preserveExistingItems",true)){
            plugin.getLogger().warning("Found pre-populated placeholder " + typeName + "; preserving contents without a new roll.");
            persist(chests,typeName);return;
        }
        ChestRoller.RollResult result=roller.roll(type);
        if(!persist(chests,typeName))return;
        // TileState#update may restore a captured chest inventory snapshot. Only modify
        // the original live Inventory AFTER persisting state, not a recreated block.
        List<ItemStack> rolledItems=new ArrayList<>(result.items());
        if(vehicles!=null){
            int level=typeName.charAt(typeName.length()-1)-'0'; // validated level 1..5
            vehicles.addChestLoot(typeName,rolledItems,Math.min(inventory.getSize(),maxItemsByLevel[level]));
        }
        ItemStack[] contents=new ItemStack[inventory.getSize()];
        List<Integer> slots=new ArrayList<>();for(int i=0;i<contents.length;i++)slots.add(i);
        Collections.shuffle(slots);
        int i=0;for(ItemStack stack:rolledItems)if(i<slots.size())contents[slots.get(i++)]=stack;
        inventory.setContents(contents);
        if(result.xpAmount()>0)player.giveExp(result.xpAmount());
        for(String raw:type.otherCommands){
            String command=raw.trim().replace("{invoker}",player.getName()).replace("{player}",player.getName());
            if(command.startsWith("/"))command=command.substring(1);
            if(command.isBlank())continue;
            try{if(!Bukkit.dispatchCommand(Bukkit.getConsoleSender(),command))plugin.getLogger().warning("Unknown action for "+typeName+": "+raw);}
            catch(Exception ex){plugin.getLogger().warning("Action failed for "+typeName+": "+ex);}
        }
    }
    private boolean persist(List<Chest> chests,String typeName){
        boolean renamed=plugin.getConfig().getBoolean("loot.renameAfterRoll",true);
        for(Chest chest:chests){
            chest.getPersistentDataContainer().set(mark,PersistentDataType.BOOLEAN,true);
            // Convert the raw procedural key into a readable, durable chest title.
            // If another half was already custom-named by a builder, preserve that name.
            if(renamed && (name(chest)==null || name(chest).equals(typeName))){
                chest.customName(Component.text(readableTitle(typeName)));
            }
            if(!chest.update(true,false)){
                plugin.getLogger().warning("Cannot persist rolled state at "+chest.getLocation()+"; no loot generated.");
                return false;
            }
        }
        return true;
    }
    private static String name(Chest chest){
        if(chest.customName()==null)return null;
        String plain=PlainTextComponentSerializer.plainText().serialize(chest.customName());
        String clean=ChatColor.stripColor(plain);
        return clean==null?null:clean.trim().toLowerCase(Locale.ROOT);
    }
}
