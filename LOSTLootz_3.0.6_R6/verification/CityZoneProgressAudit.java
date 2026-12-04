import net.chestloot.plugin.cities.CityZoneProgress;

/** Pure Java regression: no Bukkit or world generation required. */
public final class CityZoneProgressAudit {
    static int checks;
    static void yes(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    static void close(double a,double b,String why){yes(Math.abs(a-b)<1e-9,why+": "+a+" != "+b);}
    public static void main(String[] args){
        // The exported bounding square is stable even when its district mask
        // acquires holes or grows during pregeneration.
        CityZoneProgress city=new CityZoneProgress(-1024,2048,400,400,0.25);
        close(city.progress(-1024,2048,false),1,"centre full");
        close(city.progress(-1024+1600,2048,false),0,"edge empty");
        for(int step=1600;step>0;step-=2){
            double a=city.progress(-1024+step,2048,false);
            double b=city.progress(-1024+step-1,2048,false);
            yes(b>=a && b-a<0.001,"smooth monotonic inward "+step);
            close(city.progress(-1024+step,2048+2,false),
                    city.progress(-1024-step,2048-2,false),"radial symmetry");
        }
        // Tangential movement on one circumference never changes the fill.
        close(city.progress(-1024+960,2048,false),city.progress(-1024,2048+960,false),"angle invariant");
        // Walking outward reverses smoothly; no player history involved.
        yes(city.progress(-1024+200,2048,false)>city.progress(-1024+500,2048,false),"outward goes down");
        // Optional three-ring resets occur only at the two radial boundaries.
        for(int ring=0;ring<3;ring++){
            double radius=(3-ring)*1600.0/3.0;
            double outer=city.progress(-1024+radius-1,2048,true);
            double inner=city.progress(-1024+radius-100,2048,true);
            yes(inner>outer,"ring "+ring+" climbs inward");
        }
        yes(city.progress(-1024+1067,2048,true)>0.95,"outer ring end");
        yes(city.progress(-1024+1066,2048,true)<0.01,"middle ring resets");
        yes(city.progress(-1024+534,2048,true)>0.95,"middle ring end");
        yes(city.progress(-1024+533,2048,true)<0.01,"inner ring resets");
        // No exceptions or overflow for negative centres or small sites.
        CityZoneProgress tiny=new CityZoneProgress(-200,-200,2,2,.25);
        yes(Double.isFinite(tiny.progress(-200,-200,false)),"small finite");
        System.out.println("PASS "+checks+" centre-distance geometry assertions");
    }
}
