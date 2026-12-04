package net.chestloot.plugin.cities;

/** Pure distance-to-bossbar conversion, independent of city limits or XP. */
public final class ProximityLevel {
    private ProximityLevel() {}

    /** 0 at or beyond detection radius, 1 for an overlapping player. */
    public static double value(double nearestDistanceSquared, double radiusBlocks) {
        if (!(radiusBlocks > 0.0) || !Double.isFinite(radiusBlocks)) return 0.0;
        if (!(nearestDistanceSquared >= 0.0) || !Double.isFinite(nearestDistanceSquared)) return 0.0;
        double distance = Math.sqrt(nearestDistanceSquared);
        return Math.max(0.0, Math.min(1.0, 1.0 - distance / radiusBlocks));
    }
    /** Smoothly combines multiple eligible proximities into one bar: 1-(1-a)(1-b).
     * A second player never reduces the reading; the result stays in [0,1]. */
    public static double combine(double current, double next) {
        double a=clamp(current), b=clamp(next);
        return 1.0-(1.0-a)*(1.0-b);
    }
    private static double clamp(double v) {
        if(!Double.isFinite(v))return 0.0;
        return Math.max(0.0,Math.min(1.0,v));
    }
}
