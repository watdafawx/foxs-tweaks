package dev.watdafawx.foxstweaks.terraform;

/**
 * Pure, allocation-free 2D domain-warped multi-octave gradient noise tuned to match vanilla
 * Minecraft rolling hills and organic surface contours.
 *
 * <p>Because it is purely a function of world {@code (wx, wz)} and {@code seed}, it produces
 * identical heights on both client (3D preview) and server (applied terrain), and blends
 * seamlessly across adjacent brush stamps with no seams.
 */
public final class TerrainNoise {
    /** Maximum vertical displacement in blocks when naturalNoise = 1.0. */
    public static final float MAX_AMPLITUDE = 8.0F;

    /**
     * Returns a natural terrain height offset in blocks (zero-mean, roughly in
     * {@code [-strength * MAX_AMPLITUDE, +strength * MAX_AMPLITUDE]}).
     */
    public static float sampleHeightOffset(int wx, int wz, float strength, int seed) {
        if (strength <= 0.001F) return 0.0F;

        // Subtle domain warp breaks up grid alignment and creates meandering vanilla-like ridges/valleys.
        double warpX = gradNoise2D(wx * 0.022 + 13.7, wz * 0.022 - 5.3, seed ^ 0x9E3779B9) * 6.0;
        double warpZ = gradNoise2D(wx * 0.022 - 8.1, wz * 0.022 + 19.4, seed ^ 0x85EBCA6B) * 6.0;
        double sx = wx + warpX;
        double sz = wz + warpZ;

        // 3-octave fBm tuned to Minecraft plains/hills wavelengths (~56, ~24, ~11 blocks).
        double n1 = gradNoise2D(sx * 0.018, sz * 0.018, seed) * 0.58;
        double n2 = gradNoise2D(sx * 0.042 + 31.4, sz * 0.042 - 17.2, seed + 101) * 0.28;
        double n3 = gradNoise2D(sx * 0.090 - 11.8, sz * 0.090 + 23.6, seed + 211) * 0.14;

        double combined = n1 + n2 + n3;
        // Soft relief shaping: gently broadens valleys and rounds hills while staying zero-mean.
        double shaped = combined * (0.85 + 0.25 * Math.abs(combined));

        return (float) (shaped * MAX_AMPLITUDE * strength);
    }

    /**
     * Smooth 2D Perlin-style gradient noise returning approximately {@code [-1.0, 1.0]}.
     */
    private static double gradNoise2D(double x, double z, int seed) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = x - x0;
        double fz = z - z0;

        // Quintic fade curve: 6t^5 - 15t^4 + 10t^3 (C2-continuous, no grid creases)
        double u = fade(fx);
        double v = fade(fz);

        double n00 = gradDot(x0, z0, fx, fz, seed);
        double n10 = gradDot(x0 + 1, z0, fx - 1.0, fz, seed);
        double n01 = gradDot(x0, z0 + 1, fx, fz - 1.0, seed);
        double n11 = gradDot(x0 + 1, z0 + 1, fx - 1.0, fz - 1.0, seed);

        double nx0 = n00 + u * (n10 - n00);
        double nx1 = n01 + u * (n11 - n01);
        // Scale by ~1.35 so gradient dot products fill [-1, 1] well.
        return (nx0 + v * (nx1 - nx0)) * 1.35;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    private static double gradDot(int ix, int iz, double dx, double dz, int seed) {
        int h = hash2D(ix, iz, seed) & 7;
        // 8 evenly spaced unit-ish gradient directions
        return switch (h) {
            case 0 -> dx + dz;
            case 1 -> -dx + dz;
            case 2 -> dx - dz;
            case 3 -> -dx - dz;
            case 4 -> dx * 1.41421356;
            case 5 -> -dx * 1.41421356;
            case 6 -> dz * 1.41421356;
            default -> -dz * 1.41421356;
        };
    }

    private static int hash2D(int x, int z, int seed) {
        int h = x * 0x27D4EB2D ^ z * 0x165667B1 ^ seed * 0x9E3779B9;
        h = (h ^ (h >>> 15)) * 0x85EBCA6B;
        h = (h ^ (h >>> 13)) * 0xC2B2AE35;
        return h ^ (h >>> 16);
    }

    private TerrainNoise() {
    }
}
