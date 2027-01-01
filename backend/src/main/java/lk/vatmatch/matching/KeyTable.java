package lk.vatmatch.matching;

import java.util.Arrays;

/**
 * Many text keys, each with the places of the invoice numbers under it, kept as one sorted array of
 * numbers instead of one map entry for each key. An entry is 8 bytes, so even 40 keys for each of
 * 50,000 invoices stay small.
 *
 * <p>A key is stored as a 32-bit hash. Two different keys can share a hash, so a lookup may name a
 * number that does not belong to the key. Every caller therefore checks what it gets with the real
 * rule, and a wrong guess only costs time, never a wrong match.
 */
final class KeyTable {

  // The hash is in the upper 32 bits and the value in the lower 32, so one sort puts the entries of
  // one key together, in the order of the values.
  private long[] entries = new long[16];
  private int size;
  private boolean sealed;

  void add(String key, int rank) {
    if (sealed) {
      throw new IllegalStateException("sealed");
    }
    if (size == entries.length) {
      entries = Arrays.copyOf(entries, size * 2);
    }
    entries[size++] = ((long) hash(key) << 32) | rank;
  }

  /** Sorts the entries and drops repeats. Call it once, after the last add. */
  void seal() {
    Arrays.sort(entries, 0, size);
    int kept = 0;
    for (int i = 0; i < size; i++) {
      if (i == 0 || entries[i] != entries[i - 1]) {
        entries[kept++] = entries[i];
      }
    }
    entries = Arrays.copyOf(entries, kept);
    size = kept;
    sealed = true;
  }

  /** The number of entries, to show in a test that the table stays small. */
  int size() {
    return size;
  }

  /** How many values are under this key. */
  int count(String key) {
    long start = (long) hash(key) << 32;
    // A value is below 2^31, so every entry of this key is below start + 2^31.
    return lowerBound(start + (1L << 31)) - lowerBound(start);
  }

  /** The value at this place among those under the key, smallest first. */
  int rank(String key, int place) {
    return (int) entries[lowerBound((long) hash(key) << 32) + place];
  }

  /** The values under the key from {@code from} to {@code to}, both included, smallest first. */
  int[] between(String key, int from, int to) {
    long start = (long) hash(key) << 32;
    int first = lowerBound(start + from);
    int[] values = new int[lowerBound(start + to + 1L) - first];
    for (int i = 0; i < values.length; i++) {
      values[i] = (int) entries[first + i];
    }
    return values;
  }

  /** The place of the first entry that is not smaller than the wanted value. */
  private int lowerBound(long wanted) {
    int low = 0;
    int high = size;
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (entries[middle] < wanted) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  /** FNV-1a over the characters, then mixed, then cut to 32 bits. The same on every computer. */
  static int hash(String key) {
    long h = 0xcbf29ce484222325L;
    for (int i = 0; i < key.length(); i++) {
      h = (h ^ key.charAt(i)) * 0x100000001b3L;
    }
    h ^= h >>> 33;
    h *= 0xff51afd7ed558ccdL;
    h ^= h >>> 33;
    return (int) (h >>> 32);
  }
}
