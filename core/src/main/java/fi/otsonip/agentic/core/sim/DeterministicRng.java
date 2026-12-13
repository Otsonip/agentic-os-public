package fi.otsonip.agentic.core.sim;

/**
 * SplitMix64 pseudo-random generator, implemented here instead of using
 * {@link java.util.Random} so the sequence is pinned by <em>this repository</em> and cannot
 * change with a JDK upgrade.
 *
 * <p>Reference: Steele, Lea, Flood, "Fast Splittable Pseudorandom Number Generators" (OOPSLA 2014),
 * the {@code mix64} finalizer. Every operation is integer arithmetic, so the sequence is
 * bit-identical on every platform and JVM version.
 *
 * <p>All transcendental functions used for sampling go through {@link StrictMath}, because
 * {@link Math} explicitly permits platform-specific intrinsics and would break reproducibility.
 */
public final class DeterministicRng {

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

    private long state;
    private boolean haveGaussian;
    private double gaussian;

    public DeterministicRng(long seed) {
        this.state = seed;
    }

    /** Splits off an independent, deterministic stream. */
    public DeterministicRng split(long salt) {
        return new DeterministicRng(mix64(state ^ (salt * GOLDEN_GAMMA)));
    }

    public long nextLong() {
        state += GOLDEN_GAMMA;
        return mix64(state);
    }

    /** Uniform in {@code [0,1)} with 53 bits of entropy. */
    public double nextDouble() {
        return (nextLong() >>> 11) * 0x1.0p-53;
    }

    /** Uniform integer in {@code [0, bound)}. */
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        return (int) Long.remainderUnsigned(nextLong(), bound);
    }

    /** Standard normal via the polar (Marsaglia) method; consumes a deterministic number of draws. */
    public double nextGaussian() {
        if (haveGaussian) {
            haveGaussian = false;
            return gaussian;
        }
        double u;
        double v;
        double s;
        do {
            u = 2.0 * nextDouble() - 1.0;
            v = 2.0 * nextDouble() - 1.0;
            s = u * u + v * v;
        } while (s >= 1.0 || s == 0.0);
        double factor = StrictMath.sqrt(-2.0 * StrictMath.log(s) / s);
        gaussian = v * factor;
        haveGaussian = true;
        return u * factor;
    }

    public long state() {
        return state;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
