package lk.vatmatch.matching;

import java.util.Arrays;

/**
 * Some of the invoices of one {@link Shelf}, by their place on it. A few invoices are kept as a
 * list of places. When the list would be larger than one bit for each invoice of the shelf, the
 * bits are kept too, so no set is slow to use and memory stays in step with the number of places.
 */
final class InvoiceSet {

  private int[] places = new int[1];
  private int size;
  private long[] bits;

  /** Adds a place that is larger than every place added before. */
  void add(int place) {
    if (size == places.length) {
      places = Arrays.copyOf(places, size * 2);
    }
    places[size++] = place;
  }

  int size() {
    return size;
  }

  int place(int i) {
    return places[i];
  }

  /** Adds to {@code into} every invoice of this set that is also in {@code from}. */
  void addCommon(long[] from, long[] into) {
    // An int is half a long, so above two places for each word the bits are the smaller form.
    if (size > 2 * into.length) {
      if (bits == null) {
        bits = new long[into.length];
        for (int i = 0; i < size; i++) {
          bits[places[i] >>> 6] |= 1L << places[i];
        }
      }
      for (int word = 0; word < into.length; word++) {
        into[word] |= from[word] & bits[word];
      }
    } else {
      for (int i = 0; i < size; i++) {
        into[places[i] >>> 6] |= from[places[i] >>> 6] & (1L << places[i]);
      }
    }
  }

  long placesKept() {
    return size + (bits == null ? 0 : bits.length);
  }
}
