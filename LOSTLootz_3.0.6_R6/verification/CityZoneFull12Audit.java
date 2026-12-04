import net.chestloot.plugin.cities.CityZoneProgress;
import java.util.HashMap;
import java.util.Map;

/** Checks all 12 one-chunk-wide tiers and disconnected / excluded slices. */
public class CityZoneFull12Audit {
    private static int assertions;
    private static void check(boolean cond,String msg){assertions++;if(!cond)throw new AssertionError(msg);}
    private static double p(CityZoneProgress x,int chunkX,int bx){return x.progress(chunkX,0,bx,8);}
    public static void main(String[] args){
        Map<Integer,Byte> map = new HashMap<>();
        for(int i=0;i<12;i++)map.put(i,(byte)(i+1));
        CityZoneProgress m = new CityZoneProgress(12,1,map);
        for(int i=0;i<12;i++){
            double a=p(m,i,i*16), b=p(m,i,i*16+15);
            check(a >= 0.0 && b <= 1.0 && b >= a,"tier "+(i+1)+" bounded rising");
            if(i<11)check(b>a,"tier "+(i+1)+" fills");
            if(i>0)check(a<p(m,i-1,(i-1)*16+15),"tier "+(i+1)+" resets");
        }
        check(m.progress(12,0,192,8)==0.0,"outside empty");
        Map<Integer,Byte> disjoint=Map.of(0,(byte)1,1,(byte)2,3,(byte)1,4,(byte)2);
        CityZoneProgress interrupted=new CityZoneProgress(5,1,disjoint);
        check(interrupted.progress(2,0,40,8)==0.0,"creek excluded");
        check(interrupted.progress(0,0,0,8)<=interrupted.progress(0,0,15,8),"left component progress");
        check(interrupted.progress(3,0,48,8)<=interrupted.progress(3,0,63,8),"right component progress");
        System.out.println("PASS "+assertions+" full-12-tier assertions");
    }
}
