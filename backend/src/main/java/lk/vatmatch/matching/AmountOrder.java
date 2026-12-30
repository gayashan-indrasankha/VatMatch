package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import lk.vatmatch.matching.InvoiceIndex.Known;

/**
 * The invoices of one shelf that have something left, sorted by one amount left (net or VAT). It
 * answers "which are within Rs 1.00 of this amount" as one bit for each invoice of the shelf,
 * without looking at each of them: the bits of every first {@code step}, {@code 2 * step}, ...
 * invoices of the order are made once, and a question copies the nearest one and adds the rest.
 */
final class AmountOrder {

  private final BigDecimal[] amounts;
  private final int[] places;
  private final int step;
  private final int words;
  // saved[k] holds the bits of the first k * step invoices of the order.
  private final long[][] saved;

  AmountOrder(List<Known> invoices, Function<InvoiceLine, BigDecimal> amount) {
    record At(BigDecimal amount, int place) {}
    List<At> order = new ArrayList<>();
    for (int place = 0; place < invoices.size(); place++) {
      InvoiceLine line = invoices.get(place).line();
      if (Amounts.somethingLeft(line.netLeft(), line.vatLeft())) {
        order.add(new At(amount.apply(line), place));
      }
    }
    order.sort(Comparator.comparing(At::amount));
    amounts = order.stream().map(At::amount).toArray(BigDecimal[]::new);
    places = order.stream().mapToInt(At::place).toArray();
    words = (invoices.size() + 63) / 64;
    // At most 65 saved sets, so they take about as many longs as there are invoices.
    step = Math.max(64, invoices.size() / 64);
    saved = new long[places.length / step + 1][];
    long[] bits = new long[words];
    for (int i = 0; i <= places.length; i++) {
      if (i % step == 0) {
        saved[i / step] = bits.clone();
      }
      if (i < places.length) {
        bits[places[i] >>> 6] |= 1L << places[i];
      }
    }
  }

  /** The invoices whose amount left is at most Rs 1.00 away from this amount. */
  long[] near(BigDecimal amount) {
    long[] upTo = first(countBelow(amount.add(Amounts.TOLERANCE), true));
    long[] below = first(countBelow(amount.subtract(Amounts.TOLERANCE), false));
    for (int word = 0; word < words; word++) {
      upTo[word] &= ~below[word];
    }
    return upTo;
  }

  private long[] first(int count) {
    long[] bits = saved[count / step].clone();
    for (int i = count - count % step; i < count; i++) {
      bits[places[i] >>> 6] |= 1L << places[i];
    }
    return bits;
  }

  /** How many amounts are below the limit, or at most the limit. */
  private int countBelow(BigDecimal limit, boolean orEqual) {
    int low = 0;
    int high = amounts.length;
    while (low < high) {
      int middle = (low + high) >>> 1;
      int side = amounts[middle].compareTo(limit);
      if (side < 0 || (orEqual && side == 0)) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  long placesKept() {
    return places.length + (long) saved.length * words;
  }
}
