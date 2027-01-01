package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceIndex.Known;

/**
 * For the invoices of one supplier with one last group: which of them have these groups, in this
 * order, before their last group? Those are the invoices whose number is the same as the record's
 * number, or that the record's number is a short form of.
 *
 * <p>The invoices are not compared one by one. For each position of a group the shelf knows the set
 * of invoices with each group there. Going through the positions once, {@code matched[j]} collects
 * the invoices that have had the first {@code j} groups of the record so far, 64 invoices in one
 * step.
 */
final class ShortForms {

  private final List<Map<String, InvoiceSet>> atPosition = new ArrayList<>();
  private final int words;

  ShortForms(List<Known> invoices) {
    words = (invoices.size() + 63) / 64;
    for (int place = 0; place < invoices.size(); place++) {
      List<String> groups = invoices.get(place).number().groups();
      for (int position = 0; position < groups.size() - 1; position++) {
        if (position == atPosition.size()) {
          atPosition.add(new HashMap<>());
        }
        atPosition
            .get(position)
            .computeIfAbsent(groups.get(position), g -> new InvoiceSet())
            .add(place);
      }
    }
  }

  /**
   * The invoices that have all of these groups in order before the last group.
   *
   * @param all the bits of every invoice of the shelf
   * @param earlier the groups of the record's number without the last one
   */
  long[] having(long[] all, List<String> earlier) {
    long[][] matched = new long[earlier.size() + 1][words];
    matched[0] = all;
    for (int position = 0; position < atPosition.size(); position++) {
      Map<String, InvoiceSet> here = atPosition.get(position);
      // Only so many groups can have been found by here, and with fewer than this the positions
      // that are left are not enough for the rest.
      int most = Math.min(earlier.size(), position + 1);
      int fewest = Math.max(1, earlier.size() - (atPosition.size() - 1 - position));
      // From the last group down, so that one position of an invoice is used for one group only.
      for (int j = most; j >= fewest; j--) {
        InvoiceSet invoices = here.get(earlier.get(j - 1));
        if (invoices != null) {
          invoices.addCommon(matched[j - 1], matched[j]);
        }
      }
    }
    return matched[earlier.size()];
  }

  long placesKept() {
    return atPosition.stream()
        .flatMap(here -> here.values().stream())
        .mapToLong(InvoiceSet::placesKept)
        .sum();
  }
}
