import net.chestloot.plugin.vehicles.VehicleDisplayGeometry;

/** Tests stable bay alignment, both travel directions, and saved yaw snapping. */
public class VehicleDisplayGeometryAudit {
    private static void require(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
    public static void main(String[] args) {
        require(VehicleDisplayGeometry.normalizeYaw(-90f)==270f,"normalize -90");
        require(VehicleDisplayGeometry.normalizeYaw(450f)==90f,"normalize +450");
        require(VehicleDisplayGeometry.snapCardinal(44f)==0f,"snap lower");
        require(VehicleDisplayGeometry.snapCardinal(46f)==90f,"snap upper");
        require(VehicleDisplayGeometry.snapCardinal(359f)==0f,"wrap 359");
        long checks=0, xForward=0, xReverse=0,zForward=0,zReverse=0;
        for(int x=-200;x<200;x++)for(int z=-50;z<50;z++){
            float eastWest=VehicleDisplayGeometry.chooseTwoWay(90,12345L,x,z);
            float northSouth=VehicleDisplayGeometry.chooseTwoWay(0,12345L,x,z);
            require(eastWest==90||eastWest==270,"bad east-west axis");
            require(northSouth==0||northSouth==180,"bad north-south axis");
            require(eastWest==VehicleDisplayGeometry.chooseTwoWay(90,12345L,x,z),"unstable facing");
            if(eastWest==90)xForward++;else xReverse++;
            if(northSouth==0)zForward++;else zReverse++;
            checks+=3;
        }
        require(xForward>100&&xReverse>100&&zForward>100&&zReverse>100,"all north / single direction");
        System.out.println("PASS: "+checks+" yaw invariants, both bay axes and both orientations; stable across retries. x="+xForward+"/"+xReverse+" z="+zForward+"/"+zReverse);
    }
}
