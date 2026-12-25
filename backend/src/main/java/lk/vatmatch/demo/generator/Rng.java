package lk.vatmatch.demo.generator;

/**
 * A small random number generator (SplitMix64) whose output is fixed by its own code. The generator
 * promises the same files for the same seed, so it cannot depend on the algorithm of a library
 * class that a newer Java is allowed to change.
 */
final class Rng {

  private long state;

  /**
   * Every input goes through the SplitMix64 finalizer before it is combined with the state. Without
   * it, two inputs that differ in a few bits would only change the state by those bits, and
   * different seeds and months could start the same sequence.
   */
  Rng(long... seeds) {
    state = GOLDEN;
    for (long seed : seeds) {
      state = mix(state ^ mix(seed + GOLDEN));
    }
  }

  private static final long GOLDEN = 0x9E3779B97F4A7C15L;

  private static long mix(long z) {
    z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
    z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
    return z ^ (z >>> 31);
  }

  long next() {
    state += GOLDEN;
    return mix(state);
  }

  /** A number from 0 up to, not including, {@code bound}. */
  int nextInt(int bound) {
    return (int) (((next() >>> 33) * bound) >>> 31);
  }

  /** A number from {@code low} to {@code high}, both included. */
  int between(int low, int high) {
    return low + nextInt(high - low + 1);
  }

  double nextDouble() {
    return (next() >>> 11) * 0x1.0p-53;
  }

  boolean chance(double probability) {
    return nextDouble() < probability;
  }

  <T> T pick(java.util.List<T> items) {
    return items.get(nextInt(items.size()));
  }

  <T> void shuffle(java.util.List<T> items) {
    for (int i = items.size() - 1; i > 0; i--) {
      java.util.Collections.swap(items, i, nextInt(i + 1));
    }
  }
}
