package net.chestloot.plugin.vehicles;

/** Bukkit yaw: 0=south, 90=west, 180=north, 270=east. Pure math for audits. */
public final class VehicleDisplayGeometry {
    private VehicleDisplayGeometry(){}
    public static float normalizeYaw(float angle){
        float yaw=angle%360f;
        return yaw<0?yaw+360f:yaw;
    }
    public static float snapCardinal(float angle){
        return normalizeYaw(Math.round(normalizeYaw(angle)/90f)*90f);
    }
    /** Both forward and backward parking are valid; use persistent location-based parity.
     *  Never rotate the car across the bay's long axis.
     */
    public static float chooseTwoWay(float bayAxisYaw,long worldSeed,int blockX,int blockZ){
        long n=worldSeed^(0x9e3779b97f4a7c15L*blockX)^(0xbf58476d1ce4e5b9L*blockZ);
        n=(n^(n>>>30))*0xbf58476d1ce4e5b9L;
        n=(n^(n>>>27))*0x94d049bb133111ebL;
        n^=n>>>31;
        return normalizeYaw(bayAxisYaw+(((n&1L)==0L)?0f:180f));
    }
}
