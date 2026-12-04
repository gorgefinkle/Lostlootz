package net.chestloot.plugin.vehicles;

import org.bukkit.Material;
import java.util.HashMap;
import java.util.Map;

/** Pure-shape tests for the Metropolis concrete/terracotta/quartz-striped stone pads. */
public final class ParkingPatternAudit {
    private static final class Pad implements VehicleWreckSpawner.ParkingMaterialAt {
        private final Map<Long, Material> blocks=new HashMap<>();
        private static long key(int x,int z){return (((long)x)<<32)|(z&0xffffffffL);}
        void put(int x,int z,Material m){blocks.put(key(x,z),m);}
        public Material get(int x,int z){return blocks.getOrDefault(key(x,z),Material.AIR);}
        void stone(int x,int z,boolean alongX){
            for(int i=0;i<4;i++)for(int j=0;j<3;j++)
                put(x+(alongX?i:j),z+(alongX?j:i),Material.STONE);
        }
        void stripes(int x,int z,boolean alongX,Material l,Material r){
            for(int i=0;i<4;i++) {
                put(alongX?x+i:x-1,alongX?z-1:z+i,l);
                put(alongX?x+i:x+3,alongX?z+3:z+i,r);
            }
        }
    }
    private static void check(boolean condition,String msg){if(!condition)throw new AssertionError(msg);}

    /** Adjacent bays may reuse the same four-long painted divider line. */
    private static void sharedMarkings(boolean alongX) {
        Pad p = new Pad();
        Material[] dividers={Material.WHITE_CONCRETE, Material.SMOOTH_QUARTZ,
                Material.LIGHT_GRAY_TERRACOTTA, Material.YELLOW_CONCRETE};
        int[] starts={0,4,8};
        // Three consecutive 3-wide STONE parking bays share only FOUR divider
        // lines (not SIX separate lines). This must work in both orientations.
        for(int i=0;i<3;i++) {
            int x=alongX?12:starts[i], z=alongX?starts[i]:12;
            p.stone(x,z,alongX);
            p.stripes(x,z,alongX,dividers[i],dividers[i+1]);
        }
        int recognized=0;
        for(int i=0;i<3;i++) {
            int x=alongX?12:starts[i],z=alongX?starts[i]:12;
            if(VehicleWreckSpawner.markedParkingAt(p,x,z,alongX))recognized++;
        }
        check(recognized==3,"Shared-line parking row must recognize exactly three full STONE bays: "+alongX);
        // The middle divider belongs to both adjacent bays. Removing any one
        // block invalidates its TWO neighboring spots, but not the third.
        int separator=alongX?3:3;
        p.put(alongX?13:separator,alongX?separator:13,Material.AIR);
        check(!VehicleWreckSpawner.markedParkingAt(p,alongX?12:0,alongX?0:12,alongX),
                "Left bay accepted damaged shared stripe: "+alongX);
        check(!VehicleWreckSpawner.markedParkingAt(p,alongX?12:4,alongX?4:12,alongX),
                "Middle bay accepted damaged shared stripe: "+alongX);
        check(VehicleWreckSpawner.markedParkingAt(p,alongX?12:8,alongX?8:12,alongX),
                "Unrelated third bay rejected when neighbor divider broken: "+alongX);
    }
    public static void main(String[] args) {
        for(boolean alongX: new boolean[]{true,false}){
            sharedMarkings(alongX);
            Pad p=new Pad();p.stone(15,0,alongX);p.stripes(15,0,alongX,Material.WHITE_CONCRETE,Material.YELLOW_TERRACOTTA);
            check(VehicleWreckSpawner.markedParkingAt(p,15,0,alongX),"Valid full stone pad at chunk seam missed: "+alongX);
            check(!VehicleWreckSpawner.markedParkingAt(p,15,0,!alongX),"Wrong orientation matched: "+alongX);
            // This is FULL STONE, not a lower-profile Minecraft slab block.
            p.put(15,0,Material.STONE_SLAB);
            check(!VehicleWreckSpawner.markedParkingAt(p,15,0,alongX),"Stone slab incorrectly accepted");
            p.put(15,0,Material.STONE);
            p.stripes(15,0,alongX,Material.QUARTZ_BLOCK,Material.LIGHT_GRAY_CONCRETE);
            check(VehicleWreckSpawner.markedParkingAt(p,15,0,alongX),"Quartz/concrete mismatch");
            p.stripes(15,0,alongX,Material.BLACK_TERRACOTTA,Material.SMOOTH_QUARTZ);
            check(VehicleWreckSpawner.markedParkingAt(p,15,0,alongX),"Terracotta/quartz mismatch");
            // A 4-long stripe is needed on both sides.
            p.put(alongX?18:18,alongX?-1:3,Material.AIR);
            check(!VehicleWreckSpawner.markedParkingAt(p,15,0,alongX),"Broken stripe accepted");
            // A smooth-stone roof with ONE terracotta parapet/line is NOT parking.
            Pad roof=new Pad();
            for(int length=0;length<4;length++)for(int width=0;width<3;width++)
                roof.put(15+(alongX?length:width),alongX?width:length,Material.STONE);
            for(int length=0;length<4;length++)
                roof.put(alongX?15+length:14,alongX?-1:length,Material.RED_TERRACOTTA);
            check(!VehicleWreckSpawner.markedParkingAt(roof,15,0,alongX),
                    "One terracotta border on roof incorrectly treated as a bay");
            Pad smoothRoof=new Pad();
            for(int length=0;length<4;length++)for(int width=0;width<3;width++)
                smoothRoof.put(15+(alongX?length:width),alongX?width:length,Material.SMOOTH_STONE);
            smoothRoof.stripes(15,0,alongX,Material.WHITE_CONCRETE,Material.QUARTZ_BLOCK);
            check(!VehicleWreckSpawner.markedParkingAt(smoothRoof,15,0,alongX),
                    "SMOOTH_STONE accepted even with both stripes (requires full STONE)");
            // No stripes: a plain stone street must NEVER match a marked parking bay.
            Pad road=new Pad();road.stone(15,0,alongX);
            check(!VehicleWreckSpawner.markedParkingAt(road,15,0,alongX),"Unmarked stone street accepted");
        }
        System.out.println("PASS: parking-pattern/orientation/full-block and shared-stripe row assertions");
    }
}
