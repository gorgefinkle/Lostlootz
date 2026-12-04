package net.chestloot.plugin;

import net.chestloot.plugin.config.*;
import net.chestloot.plugin.legacy.*;
import net.chestloot.plugin.integrations.QualityArmoryBridge;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.ChatColor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.Repairable;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.FireworkMeta;

import java.util.*;
import java.util.logging.Logger;

/** Bounded, thematic, one-item-per-category rolls, without destroying original item definitions. */
public final class ChestRoller {
    private final LootConfig config;
    private final Logger log;
    private final int[] minimum, maximum;
    private final boolean qualityArmoryEnabled;

    public ChestRoller(LootConfig config, Logger log) {this(config,log,new int[]{0,1,2,2,3,3},new int[]{0,3,4,5,6,8},true);}
    public ChestRoller(LootConfig config, Logger log, int[] min, int[] max) {this(config,log,min,max,true);}
    public ChestRoller(LootConfig config, Logger log, int[] min, int[] max, boolean allowQA) {
        this.config=config;this.log=log;this.minimum=min.clone();this.maximum=max.clone();this.qualityArmoryEnabled=allowQA;
    }
    public record RollResult(List<ItemStack> items, int xpAmount) {}

    public RollResult roll(ChestTypeDef type) {
        Random random=java.util.concurrent.ThreadLocalRandom.current();
        int level=level(type.name);
        int floor=minimum[Math.min(level,minimum.length-1)];
        int ceiling=Math.min(27,maximum[Math.min(level,maximum.length-1)]);
        int target=Math.min(ceiling,Math.max(floor, floor+random.nextInt(Math.max(1,ceiling-floor+1))));
        List<Map.Entry<String,Double>> categories=new ArrayList<>(), armoryPools=new ArrayList<>();
        for(var entry:type.poolChances.entrySet()) if(eligiblePool(entry.getKey(),level)) {
            if(isArmoryPool(entry.getKey()))armoryPools.add(entry);
            else categories.add(entry);
        }
        // Weighted sampling WITHOUT replacement preserves both the original themed chances
        // and the possibility of rare pools, rather than firing every item in the pool.
        List<Map.Entry<String,Double>> hits=new ArrayList<>(), missed=new ArrayList<>();
        for(var e:categories) if(random.nextDouble()<Math.min(1.0,Math.max(0.0,e.getValue()))) hits.add(e); else missed.add(e);
        Collections.shuffle(hits,random);
        List<ItemStack> output=new ArrayList<>(); Set<String> kinds=new HashSet<>();Set<String> selected=new HashSet<>();
        int weapons=0, armor=0, tools=0, special=0;
        boolean goodReward=false;
        // Armory rates in types.yml are independent per-chest drop probabilities.
        // Rolling them before the common sampler avoids crowding out rare guns/ammo.
        // Never give more than one stack of ammunition, even when multiple QA pools match.
        if(qualityArmoryEnabled){
            Collections.shuffle(armoryPools,random);
            boolean ammoAdded=false;
            for(var entry:armoryPools){
                if(output.size()>=target)break;
                String poolName=slug(entry.getKey());
                boolean ammo=poolName.startsWith("qa_ammo_");
                boolean gun=poolName.startsWith("qa_guns_");
                if((ammo && ammoAdded)||(gun && weapons>=1))continue;
                if(random.nextDouble()>=Math.min(1.0,Math.max(0.0,entry.getValue())))continue;
                ItemPool pool=config.pools.get(poolName);
                if(pool==null)continue;
                List<PoolItem> eligible=new ArrayList<>();
                for(PoolItem i:pool.items)if(i.chancePercent>0 && eligibleItem(i,level,poolName))eligible.add(i);
                while(!eligible.isEmpty()){
                    PoolItem picked=weightedPick(eligible,random);
                    eligible.remove(picked);
                    ItemStack stack=build(picked);
                    if(stack==null)continue;
                    // A Level-1 chest must never deliver more than THREE rounds.
                    if(ammo && level==1)stack.setAmount(Math.min(3,stack.getAmount()));
                    if(ammo)ammoAdded=true;
                    if(gun)weapons++;
                    selected.add(poolName);kinds.add(picked.legacyType);
                    output.add(stack);
                    break;
                }
            }
        }
        for(int phase=0;phase<2 && output.size()<target;phase++){
            List<Map.Entry<String,Double>> choices=phase==0?hits:missed;
            while(!choices.isEmpty() && output.size()<target){
                int idx=phase==0?random.nextInt(choices.size()):weightedIndex(choices,random);
                var entry=choices.remove(idx);
                String poolName=slug(entry.getKey());
                if(!selected.add(poolName))continue;
                ItemPool pool=config.pools.get(poolName);
                if(pool==null)continue;
                List<PoolItem> allowed=new ArrayList<>();
                for(PoolItem item:pool.items) if(item.chancePercent>0 && eligibleItem(item,level,poolName)) allowed.add(item);
                if(allowed.isEmpty())continue;
                // Probability weights distinguish pool entries; do not treat 100% as
                // "give every item", the cause of seven identical weapons per chest.
                for(int attempts=0;attempts<Math.min(allowed.size(),8);attempts++){
                    PoolItem item=weightedPick(allowed,random);
                    if(item==null)break;
                    allowed.remove(item);
                    ItemStack stack=build(item);
                    if(stack==null)continue;
                    String kind=QualityArmoryBridge.isGun(item.legacyType)?"weapon":kind(stack.getType());
                    String signature=QualityArmoryBridge.refersToQualityArmory(item.legacyType)?item.legacyType:stack.getType().name();
                    if(kinds.contains(signature) && !kind.equals("supplies"))continue;
                    if(kind.equals("weapon") && weapons>=1)continue;
                    if(kind.equals("armor") && armor>=1)continue;
                    if(kind.equals("tool") && tools>=1)continue;
                    if((poolName.equals("legendary")||poolName.equals("rare")) && special>=1)continue;
                    if(kind.equals("weapon"))weapons++;
                    if(kind.equals("armor"))armor++;
                    if(kind.equals("tool"))tools++;
                    if(poolName.equals("legendary")||poolName.equals("rare"))special++;
                    kinds.add(signature);output.add(stack);
                    if(poolGrade(poolName)>=3 && !poolName.equals("lore"))goodReward=true;
                    break;
                }
            }
        }
        // A Level-5 chest always contains at least one genuine mid/high-tier reward,
        // WITHOUT guaranteeing a rare/legendary jackpot. This is a quality floor.
        if(level==5 && !goodReward){
            List<String> candidates=new ArrayList<>();
            for(var e:type.poolChances.entrySet()){
                String pool=slug(e.getKey());
                if(poolGrade(pool)>=3 && !pool.equals("legendary") && !pool.equals("rare")
                        && !pool.equals("lore") && config.pools.containsKey(pool))candidates.add(pool);
            }
            Collections.shuffle(candidates,random);
            for(String pname:candidates){
                List<PoolItem> items=new ArrayList<>();
                for(PoolItem i:config.pools.get(pname).items)if(i.chancePercent>0 && eligibleItem(i,5,pname))items.add(i);
                for(int attempt=0;attempt<Math.min(items.size(),12);attempt++){
                    PoolItem item=weightedPick(items,random);
                    if(item==null)break;
                    items.remove(item);
                    ItemStack stack=build(item);
                    if(stack==null || stack.getType().isAir())continue;
                    String classification=QualityArmoryBridge.isGun(item.legacyType)?"weapon":kind(stack.getType());
                    if(!classification.equals("supplies")){
                        if(classification.equals("weapon") && weapons>=1)continue;
                        if(classification.equals("armor") && armor>=1)continue;
                        if(classification.equals("tool") && tools>=1)continue;
                    }
                    if(output.size()>=ceiling && !output.isEmpty())output.removeLast();
                    output.add(stack);goodReward=true;break;
                }
                if(goodReward)break;
            }
        }
        return new RollResult(List.copyOf(output),type.xpAmount);
    }
    public static int poolGrade(String name){
        String p=slug(name);
        if(p.equals("legendary"))return 9;
        if(p.equals("rare"))return 8;
        if(p.equals("uncommon"))return 6;
        int idx=p.lastIndexOf('_');
        if(idx>0)try{return Integer.parseInt(p.substring(idx+1));}catch(NumberFormatException ignore){}
        return 1;
    }
    private static int weightedIndex(List<Map.Entry<String,Double>> items,Random rng){
        double sum=0;for(var e:items)sum+=Math.max(.001,e.getValue());
        double at=rng.nextDouble()*sum;
        for(int i=0;i<items.size();i++)if((at-=Math.max(.001,items.get(i).getValue()))<=0)return i;
        return items.size()-1;
    }
    private static PoolItem weightedPick(List<PoolItem> items,Random rng){
        if(items.isEmpty())return null;
        double sum=0;for(PoolItem i:items)sum+=Math.max(.01,i.chancePercent);
        double at=rng.nextDouble()*sum;
        for(PoolItem item:items)if((at-=Math.max(.01,item.chancePercent))<=0)return item;
        return items.getLast();
    }
    private static boolean isArmoryPool(String name){
        String p=slug(name);
        return p.startsWith("qa_ammo_")||p.startsWith("qa_guns_");
    }
    private static String slug(String s){return s.trim().toLowerCase(Locale.ROOT).replace(' ','_');}
    public static int level(String chestType){
        int i=chestType.lastIndexOf('_');
        if(i>0)try{return Math.max(1,Math.min(5,Integer.parseInt(chestType.substring(i+1))));}catch(NumberFormatException ignored){}
        return 1;
    }
    public static boolean eligiblePool(String pool,int level){
        String p=slug(pool);
        if(p.equals("legendary"))return level>=5;
        if(p.equals("rare"))return level>=4;
        if(p.equals("uncommon"))return level>=3;
        int under=p.lastIndexOf('_');
        if(under>=0)try{
            int tier=Integer.parseInt(p.substring(under+1));
            return tier<=switch(level){case 1->1;case 2->2;case 3->3;case 4->5;default->7;};
        }catch(NumberFormatException ignored){}
        return true;
    }
    public static boolean eligibleItem(PoolItem item,int level,String poolName){
        String m=item.legacyType.trim().toUpperCase(Locale.ROOT);
        if(m.startsWith("QA:GUN/") && level<2)return false;
        if(m.startsWith("QA:GUN/") && level<4 && !m.endsWith("/STARTER"))return false;
        String n=item.displayName==null?"":item.displayName.toLowerCase(Locale.ROOT).replaceAll("[&§][0-9a-fk-or]", "");
        boolean named=!n.isBlank();
        boolean armor=m.startsWith("LEATHER_") && (m.endsWith("BOOTS")||m.endsWith("HELMET")||m.endsWith("CHESTPLATE")||m.endsWith("LEGGINGS"));
        // Special named armor (e.g. Parachute Pants) is not ordinary leather.
        if(level>3 && armor && !isExemptNamedArmor(n))return false;
        if(level==1){
            if(item.enchants!=null && item.enchants.values().stream().anyMatch(v->v>1))return false;
            if(item.storedEnchants!=null && item.storedEnchants.values().stream().anyMatch(v->v>1))return false;
            if(m.contains("DIAMOND")||m.contains("NETHERITE")||m.contains("ELYTRA")||m.contains("SHULKER")||m.contains("TOTEM")||m.contains("BEACON"))return false;
            if(m.startsWith("IRON_") && (m.contains("SWORD")||m.contains("AXE")||m.contains("HELMET")||m.contains("CHESTPLATE")||m.contains("BOOTS")||m.contains("LEGGINGS")||m.contains("PICKAXE")))return false;
            if(named && (poolName.equals("rare")||poolName.equals("legendary")))return false;
        }
        if(level==2 && (m.contains("NETHERITE")||m.contains("ELYTRA")||m.contains("SHULKER")||m.contains("DIAMOND_SWORD")||m.contains("DIAMOND_CHESTPLATE")))return false;
        return true;
    }
    private static boolean isExemptNamedArmor(String name){
        return name.contains("parachute pants") || name.contains("miner's helmet") || name.contains("miners helmet");
    }
    private static String kind(Material mat){
        String s=mat.name();
        if(s.endsWith("SWORD")||s.equals("BOW")||s.equals("CROSSBOW")||s.equals("TRIDENT"))return "weapon";
        if(s.endsWith("HELMET")||s.endsWith("CHESTPLATE")||s.endsWith("LEGGINGS")||s.endsWith("BOOTS")||s.equals("ELYTRA"))return "armor";
        if(s.endsWith("PICKAXE")||s.endsWith("SHOVEL")||s.endsWith("HOE")||s.endsWith("AXE")||s.equals("SHEARS"))return "tool";
        return "supplies";
    }

    private static Color readColor(Map<?,?> input){
        int r=number(input.get("RED")),g=number(input.get("GREEN")),b=number(input.get("BLUE"));
        return Color.fromRGB(Math.max(0,Math.min(255,r)),Math.max(0,Math.min(255,g)),Math.max(0,Math.min(255,b)));
    }
    private static int number(Object n){return n instanceof Number x?x.intValue():0;}

    private ItemStack build(PoolItem item) {
        if(QualityArmoryBridge.refersToQualityArmory(item.legacyType)){
            if(!qualityArmoryEnabled)return null;
            int lo=Math.max(1,Math.min(item.min,item.max)),hi=Math.max(lo,Math.max(item.min,item.max));
            return QualityArmoryBridge.item(item.legacyType,java.util.concurrent.ThreadLocalRandom.current().nextInt(lo,hi+1),log);
        }
        boolean isPotion=item.legacyType.trim().equalsIgnoreCase("POTION");
        Material material=isPotion?(PotionDecoder.decode(item.damage).splash()?Material.SPLASH_POTION:Material.POTION):LegacyMaterials.resolve(item.legacyType,item.damage,item.key,log);
        if(material==null || material.isAir())return null;
        int lo=Math.max(1,Math.min(item.min,item.max)),hi=Math.max(lo,Math.max(item.min,item.max));
        int count=java.util.concurrent.ThreadLocalRandom.current().nextInt(lo,hi+1);
        ItemStack stack=new ItemStack(material,Math.min(material.getMaxStackSize(),count));
        ItemMeta meta=stack.getItemMeta();if(meta==null)return stack;
        if(isPotion && meta instanceof PotionMeta pm)PotionDecoder.apply(item.damage,pm);
        if(item.displayName!=null)meta.displayName(LegacyComponentSerializer.legacyAmpersand().deserialize(item.displayName));
        if(item.lore!=null){List<Component> lines=new ArrayList<>();for(String l:item.lore)lines.add(LegacyComponentSerializer.legacyAmpersand().deserialize(l));meta.lore(lines);}
        if(item.repairCost!=null && meta instanceof Repairable r)r.setRepairCost(item.repairCost);
        if(meta instanceof BookMeta book){
            if(item.bookTitle!=null)book.setTitle(ChatColor.stripColor(item.bookTitle.replace("Â§","§")));
            if(item.bookAuthor!=null)book.setAuthor(item.bookAuthor);
            if(item.bookPages!=null && !item.bookPages.isEmpty())book.setPages(item.bookPages);
        }
        if(meta instanceof LeatherArmorMeta leather && !item.leatherColor.isEmpty()){
            leather.setColor(readColor(item.leatherColor));
        }
        if(meta instanceof FireworkMeta fireworks && !item.fireworkEffects.isEmpty()){
            fireworks.setPower(Math.max(0,Math.min(4,item.fireworkPower)));
            for(Map<String,Object> effect:item.fireworkEffects)try{
                FireworkEffect.Builder builder=FireworkEffect.builder();
                builder.flicker(Boolean.TRUE.equals(effect.get("flicker")));
                builder.trail(Boolean.TRUE.equals(effect.get("trail")));
                builder.with(FireworkEffect.Type.valueOf(String.valueOf(effect.getOrDefault("type","BALL"))));
                for(Object c:(List<?>)effect.getOrDefault("colors",List.of()))
                    if(c instanceof Map<?,?> raw)builder.withColor(readColor(raw));
                for(Object c:(List<?>)effect.getOrDefault("fade-colors",List.of()))
                    if(c instanceof Map<?,?> raw)builder.withFade(readColor(raw));
                fireworks.addEffect(builder.build());
            }catch(IllegalArgumentException ex){log.fine("Skipping malformed firework effect in "+item.key+": "+ex);}
        }
        if(meta instanceof Damageable worn && material.getMaxDurability()>0 && item.maxDamage>0){
            int loDamage=Math.max(0,Math.min(item.minDamage,item.maxDamage));
            int hiDamage=Math.max(loDamage,Math.max(item.minDamage,item.maxDamage));
            int damage=java.util.concurrent.ThreadLocalRandom.current().nextInt(loDamage,hiDamage+1);
            worn.setDamage(Math.min(material.getMaxDurability()-1,damage));
        }
        stack.setItemMeta(meta);
        if(item.storedEnchants!=null && stack.getItemMeta() instanceof EnchantmentStorageMeta book){
            for(var e:item.storedEnchants.entrySet()){
                Enchantment ench=LegacyEnchants.resolve(e.getKey(),log);
                if(ench!=null)try{book.addStoredEnchant(ench,e.getValue(),true);}catch(IllegalArgumentException ex){log.fine("Skipping incompatible book enchant "+e.getKey());}
            }
            stack.setItemMeta(book);
        }
        if(item.enchants!=null)for(var e:item.enchants.entrySet()){
            Enchantment ench=LegacyEnchants.resolve(e.getKey(),log);
            if(ench!=null)try{
                if(stack.getItemMeta() instanceof EnchantmentStorageMeta book){
                    book.addStoredEnchant(ench,e.getValue(),true);stack.setItemMeta(book);
                }else stack.addUnsafeEnchantment(ench,e.getValue());
            }catch(IllegalArgumentException ex){log.fine("Skipping incompatible enchant: "+e.getKey());}
        }
        return stack;
    }
}
