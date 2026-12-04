package net.chestloot.plugin.cities;

/**
 * Stable city-centred progress independent of Metropolis's district masks.
 *
 * Metropolis exports each city's fixed site centre in block coordinates and
 * a fixed square bounding the theoretical city footprint. Unlike the V5
 * population mask, neither changes as Chunky generates more districts.
 *
 * The site centre is the pole. Circular progress bands (optionally three
 * independent annuli) depend only on a player's geometric distance from it.
 * Real city names and district-derived zone labels are handled separately.
 */
public final class CityZoneProgress {
    private final double centerBlockX;
    private final double centerBlockZ;
    private final double radiusBlocks;

    /**
     * @param fraction radius as a fraction of the exported *full* bounding side.
     *                 0.25 approximates the nominal farm/forest footprint in
     *                 the default Metropolis city-rings settings.
     */
    public CityZoneProgress(int centerBlockX, int centerBlockZ,
                            int exportedWidthChunks, int exportedHeightChunks,
                            double fraction) {
        if (exportedWidthChunks <= 0 || exportedHeightChunks <= 0
                || !Double.isFinite(fraction) || fraction <= 0 || fraction > 0.5)
            throw new IllegalArgumentException("Invalid city radial footprint");
        this.centerBlockX = centerBlockX;
        this.centerBlockZ = centerBlockZ;
        this.radiusBlocks = 16.0 * Math.max(1.0,
                Math.min(exportedWidthChunks, exportedHeightChunks) * fraction);
    }

    /** 0 at/beyond the circular city edge, 1 at its theoretical centre. */
    public double inwardProgress(double blockX, double blockZ) {
        double distance = Math.hypot(blockX - centerBlockX, blockZ - centerBlockZ);
        return Math.max(0, Math.min(1, 1.0 - distance / radiusBlocks));
    }

    /**
     * @param resetEveryRing if true, three equal radial bands each start at 0
     *                       and grow to 1 on the way inward; otherwise the
     *                       entire city grows continuously from 0 to 1.
     */
    public double progress(double blockX, double blockZ, boolean resetEveryRing) {
        double p = inwardProgress(blockX, blockZ);
        if (!resetEveryRing || p >= 1.0) return p;
        double within = p * 3.0;
        return within - Math.floor(within);
    }
}
