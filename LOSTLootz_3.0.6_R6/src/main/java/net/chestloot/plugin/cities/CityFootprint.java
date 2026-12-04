package net.chestloot.plugin.cities;

import org.bukkit.util.noise.SimplexOctaveGenerator;

/**
 * Seeded city ownership and limits, matching Metropolis CityRingField.
 * Surface parcels (streets, river/creek, forest, park) do not determine
 * geographic city membership. Parameters are supplied by the V6 registry,
 * rather than duplicating any mutable Metropolis configuration.
 */
public final class CityFootprint {
    private final long seed;
    private final double radius, sizeVariation, wobble, farmBandWidth, overlap;
    private final int spacing;
    private final SimplexOctaveGenerator warp, member;
    private static final double CORE_EDGE=Math.sqrt(2.0/23.0);
    private static final double INNER_EDGE=Math.sqrt(14.0/23.0);

    public CityFootprint(long seed, int radius, int spacing, double sizeVariation,
                         double wobble, double farmBandWidth, double overlap) {
        if(radius<1||spacing<1||!Double.isFinite(sizeVariation)||!Double.isFinite(wobble)
                ||!Double.isFinite(farmBandWidth)||!Double.isFinite(overlap)
                ||sizeVariation<0||sizeVariation>=1||Math.abs(wobble)>=1
                ||Math.abs(farmBandWidth)>2||Math.abs(overlap)>2)
            throw new IllegalArgumentException("Invalid geographic city settings");
        this.seed=seed;this.radius=radius;this.spacing=spacing;
        this.sizeVariation=sizeVariation;this.wobble=wobble;
        this.farmBandWidth=farmBandWidth;this.overlap=overlap;
        this.warp=new SimplexOctaveGenerator(seed+9L,2);
        this.member=new SimplexOctaveGenerator(seed+77L,2);
    }

    private static long mix(long z) {
        z+=0x9E3779B97F4A7C15L;
        z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;
        z=(z^(z>>>27))*0x94D049BB133111EBL;
        return z^(z>>>31);
    }
    private static double unit(long h) {return (h>>>11)*(1.0/9007199254740992.0);}
    private record Site(int a,int b,double centerX,double centerZ,double radius) {}
    private Site site(int a,int b) {
        long h=mix(((long)a*73856093L)^((long)b*19349663L)^seed);
        long h2=mix(h),h3=mix(h2);
        return new Site(a,b,(a+0.15+0.7*unit(h))*spacing,
                (b+0.15+0.7*unit(h2))*spacing,
                radius*(1.0-sizeVariation+2.0*sizeVariation*unit(h3)));
    }
    private Site nearest(double cx,double cz) {
        int ax=(int)Math.floor(cx/spacing),az=(int)Math.floor(cz/spacing);
        Site best=null;double min=Double.POSITIVE_INFINITY;
        for(int a=ax-1;a<=ax+1;a++)for(int b=az-1;b<=az+1;b++) {
            Site s=site(a,b);
            double d=Math.hypot(cx-s.centerX,cz-s.centerZ)/s.radius;
            if(d<min){best=s;min=d;}
        }
        return best;
    }
    public double distance(double cx,double cz) {
        Site s=nearest(cx,cz);
        double distance=Math.hypot(cx-s.centerX,cz-s.centerZ)/s.radius;
        return distance*(1.0+wobble*warp.noise(cx*0.02,cz*0.02,0.3,0.6,true));
    }
    private double farmEdge(double cx,double cz) {
        return 1.0+farmBandWidth-overlap*member.noise(cx*0.1,cz*0.1,0.3,0.6,true);
    }
    /** 0 if outside this city's site-owned geographical footprint; 1..3 inward. */
    public int band(int cx,int cz,int siteA,int siteB) {
        Site closest=nearest(cx,cz);
        if(closest.a!=siteA||closest.b!=siteB)return 0;
        double d=distance(cx,cz);
        if(d>1.0&&d>farmEdge(cx,cz))return 0;
        if(d<=CORE_EDGE)return 3;
        if(d<=INNER_EDGE)return 2;
        return 1;
    }
}
