package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The invoices, looked up by key so that no record is compared with every invoice ("Keeping it
 * fast" in docs/design.md). The invoices under one key are a {@link Shelf}, in plain character
 * order of the number, then by supplier TIN. That order is the {@code rank} of an invoice, and no
 * id is used anywhere.
 */
final class InvoiceIndex {

  /** An invoice with its tidied number and its place in the order. */
  record Known(InvoiceLine line, InvoiceNumber number, int rank) {}

  private static final char SEPARATOR = '|';

  private record Key(String first, String second) {}

  /** A shelf an invoice is on, and where on it. */
  private record Place(Shelf shelf, int place) {}

  /**
   * One tidied number of one supplier: where its invoices are on the shelf of the supplier and on
   * the shelf of the last group.
   */
  private record Numbered(
      String supplierTin, InvoiceNumber number, InvoiceSet ofSupplier, InvoiceSet ofLastGroup) {}

  // In a key of the one-slip lookup, the value is the position left out and then the number.
  private static final int POSITION_SHIFT = 24;
  // PurchaseFileReader and DocumentContract allow at most 40 characters, which is at most 79 with
  // separators, so 127 is enough. Raising that limit far enough would need this one raised too.
  private static final int LAST_POSITION = 127;

  private static final Comparator<InvoiceLine> BY_NUMBER_THEN_TIN =
      Comparator.comparing(InvoiceLine::number).thenComparing(InvoiceLine::supplierTin);

  private final List<Known> all = new ArrayList<>();
  // Stands for every key that has no invoice.
  private final Shelf noInvoices = new Shelf();
  // For each rank, every shelf the invoice is on, to mark it used and to ask whether it is named.
  private final List<List<Place>> places = new ArrayList<>();
  private final Map<String, Shelf> bySupplier = new HashMap<>();
  private final Map<Key, Shelf> byLastGroup = new HashMap<>();
  private final Map<String, Shelf> byWholeNumber = new HashMap<>();
  private final Map<Key, Numbered> byTinAndNumber = new HashMap<>();
  private final List<Numbered> numbers = new ArrayList<>();
  // Keys are hashed into one sorted array, see KeyTable.
  private final KeyTable oneSlipKeys = new KeyTable();

  InvoiceIndex(List<InvoiceLine> invoices) {
    List<InvoiceLine> sorted = new ArrayList<>(invoices);
    sorted.sort(BY_NUMBER_THEN_TIN);
    for (InvoiceLine line : sorted) {
      add(new Known(line, InvoiceNumber.tidy(line.number()), all.size()));
    }
    oneSlipKeys.seal();
  }

  private void add(Known known) {
    all.add(known);
    String tin = known.line().supplierTin();
    List<Place> on = new ArrayList<>(3);
    places.add(on);
    int onSupplier = put(bySupplier.computeIfAbsent(tin, k -> new Shelf()), known, on);
    String last = known.number().lastGroup();
    if (last == null) {
      return; // a number without groups is found by its amounts only
    }
    String whole = wholeNumber(known.number());
    int onLast = put(byLastGroup.computeIfAbsent(new Key(tin, last), k -> new Shelf()), known, on);
    put(byWholeNumber.computeIfAbsent(whole, k -> new Shelf()), known, on);
    Numbered numbered = byTinAndNumber.get(new Key(tin, whole));
    if (numbered == null) {
      numbered = new Numbered(tin, known.number(), new InvoiceSet(), new InvoiceSet());
      byTinAndNumber.put(new Key(tin, whole), numbered);
      addOneSlipKeys(tin, whole, numbers.size());
      numbers.add(numbered);
    }
    numbered.ofSupplier().add(onSupplier);
    numbered.ofLastGroup().add(onLast);
  }

  /**
   * One key for each character of the number: the number without it, with its position. The
   * separator between groups is never left out, because a slip is inside one group and keeps the
   * count of groups. So a number with 40 characters has at most 40 keys.
   */
  private void addOneSlipKeys(String tin, String whole, int number) {
    for (int i = 0; i < whole.length(); i++) {
      if (whole.charAt(i) != SEPARATOR) {
        oneSlipKeys.add(tin + "/" + without(whole, i), atPosition(i) + number);
      }
    }
  }

  private static int atPosition(int position) {
    return Math.min(position, LAST_POSITION) << POSITION_SHIFT;
  }

  private static String without(String text, int position) {
    return text.substring(0, position) + text.substring(position + 1);
  }

  private static int put(Shelf shelf, Known known, List<Place> on) {
    int place = shelf.add(known);
    on.add(new Place(shelf, place));
    return place;
  }

  /** How many keys the lookup of a mistyped number holds, to show in a test that it stays small. */
  int oneSlipKeyCount() {
    return oneSlipKeys.size();
  }

  /**
   * The places in all lists and bit sets the index holds now, to show in a test that they stay in
   * step with the number of invoices.
   */
  long placesKept() {
    long kept = oneSlipKeys.size();
    for (Shelf shelf : bySupplier.values()) {
      kept += shelf.placesKept();
    }
    for (Shelf shelf : byLastGroup.values()) {
      kept += shelf.placesKept();
    }
    for (Shelf shelf : byWholeNumber.values()) {
      kept += shelf.placesKept();
    }
    for (Numbered numbered : numbers) {
      kept += numbered.ofSupplier().placesKept() + numbered.ofLastGroup().placesKept();
    }
    return kept;
  }

  static String wholeNumber(InvoiceNumber number) {
    return String.join(String.valueOf(SEPARATOR), number.groups());
  }

  List<Known> all() {
    return all;
  }

  void markUsed(Known invoice) {
    for (Place on : places.get(invoice.rank())) {
      on.shelf().markUsed(on.place());
    }
  }

  void name(Known invoice) {
    Place on = places.get(invoice.rank()).get(0);
    on.shelf().name(on.place());
  }

  boolean isNamed(Known invoice) {
    for (Place on : places.get(invoice.rank())) {
      if (on.shelf().isNamed(on.place())) {
        return true;
      }
    }
    return false;
  }

  /** The invoices of one supplier whose amounts agree with these, whatever their numbers. */
  Selection agreeing(String supplierTin, BigDecimal net, BigDecimal vat) {
    return bySupplier.getOrDefault(supplierTin, noInvoices).agreeing(net, vat);
  }

  /** The invoices of one supplier with this very number, whatever the amounts. */
  Selection sameNumber(String supplierTin, InvoiceNumber number) {
    Shelf shelf = withLastGroup(supplierTin, number);
    Numbered numbered = byTinAndNumber.get(new Key(supplierTin, wholeNumber(number)));
    return numbered == null ? shelf.nothing() : shelf.of(numbered.ofLastGroup());
  }

  /**
   * The invoices of one supplier whose number is the same as, or a short form of, this number,
   * whatever the amounts and whether used or not.
   */
  Selection numberFits(String supplierTin, InvoiceNumber number) {
    Shelf shelf = withLastGroup(supplierTin, number);
    if (shelf == noInvoices) {
      return shelf.nothing();
    }
    List<String> groups = number.groups();
    return shelf.havingInOrder(groups.subList(0, groups.size() - 1));
  }

  private Shelf withLastGroup(String supplierTin, InvoiceNumber number) {
    String last = number.lastGroup();
    return last == null
        ? noInvoices
        : byLastGroup.getOrDefault(new Key(supplierTin, last), noInvoices);
  }

  /** The invoices of every supplier with this very number. */
  Selection sameNumberOfAnySupplier(InvoiceNumber number) {
    Shelf shelf =
        number.groups().isEmpty()
            ? noInvoices
            : byWholeNumber.getOrDefault(wholeNumber(number), noInvoices);
    return shelf.all();
  }

  /**
   * The invoices of one supplier whose number is one slip from this number, whatever the amounts.
   *
   * <p>Only numbers that are one slip away are looked up, never all that look similar. There are a
   * few thousand such numbers at most, because each is one character away.
   */
  Selection mistyped(String supplierTin, InvoiceNumber number) {
    Shelf shelf = bySupplier.getOrDefault(supplierTin, noInvoices);
    List<Numbered> found = new ArrayList<>();
    if (!number.groups().isEmpty()) {
      String text = wholeNumber(number);
      // The invoice has one character more: without it, it is this number.
      addUnder(found, supplierTin + "/" + text, 0, Integer.MAX_VALUE);
      for (int i = 0; i < text.length(); i++) {
        if (text.charAt(i) == SEPARATOR) {
          continue;
        }
        String shorter = without(text, i);
        // One character changed: both are the same without the character at this position.
        addUnder(found, supplierTin + "/" + shorter, atPosition(i), atPosition(i + 1) - 1);
        // The record has one character more.
        add(found, supplierTin, shorter);
        // Two neighbours swapped.
        if (i + 1 < text.length()
            && text.charAt(i + 1) != SEPARATOR
            && text.charAt(i + 1) != text.charAt(i)) {
          String swapped =
              text.substring(0, i) + text.charAt(i + 1) + text.charAt(i) + text.substring(i + 2);
          add(found, supplierTin, swapped);
        }
      }
    }
    // A key can be shared by chance (a hash), so every number is checked with the real rule.
    return shelf.of(
        found.stream()
            .distinct()
            .filter(other ->
                other.supplierTin().equals(supplierTin)
                    && number.kindAgainst(other.number()) == InvoiceNumber.Kind.MISTYPED)
            .map(Numbered::ofSupplier)
            .toList());
  }

  private void add(List<Numbered> found, String supplierTin, String whole) {
    Numbered numbered = byTinAndNumber.get(new Key(supplierTin, whole));
    if (numbered != null) {
      found.add(numbered);
    }
  }

  private void addUnder(List<Numbered> found, String key, int from, int to) {
    for (int value : oneSlipKeys.between(key, from, to)) {
      found.add(numbers.get(value & ((1 << POSITION_SHIFT) - 1)));
    }
  }
}
