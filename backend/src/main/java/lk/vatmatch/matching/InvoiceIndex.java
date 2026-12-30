package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

  /** One tidied number of one supplier, and its invoices on the shelf of the last group. */
  private record Numbered(String supplierTin, InvoiceNumber number, Shelf shelf, InvoiceSet set) {}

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
  // The invoices of one supplier among those on the shelf of one whole number.
  private final Map<Key, InvoiceSet> ownOfNumber = new HashMap<>();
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
    put(bySupplier.computeIfAbsent(tin, k -> new Shelf()), known, on);
    String last = known.number().lastGroup();
    if (last == null) {
      return; // a number without groups is found by its amounts only
    }
    String whole = wholeNumber(known.number());
    Shelf withLast = byLastGroup.computeIfAbsent(new Key(tin, last), k -> new Shelf());
    int onLast = put(withLast, known, on);
    Shelf withNumber = byWholeNumber.computeIfAbsent(whole, k -> new Shelf());
    int onNumber = put(withNumber, known, on);
    ownOfNumber.computeIfAbsent(new Key(tin, whole), k -> new InvoiceSet()).add(onNumber);
    Numbered numbered = byTinAndNumber.get(new Key(tin, whole));
    if (numbered == null) {
      numbered = new Numbered(tin, known.number(), withLast, new InvoiceSet());
      byTinAndNumber.put(new Key(tin, whole), numbered);
      for (String variant : oneDeletionVariants(whole)) {
        oneSlipKeys.add(tin + "/" + variant, numbers.size());
      }
      numbers.add(numbered);
    }
    numbered.set().add(onLast);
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
    for (InvoiceSet set : ownOfNumber.values()) {
      kept += set.placesKept();
    }
    for (Numbered numbered : numbers) {
      kept += numbered.set().placesKept();
    }
    return kept;
  }

  static String wholeNumber(InvoiceNumber number) {
    return String.join(String.valueOf(SEPARATOR), number.groups());
  }

  /**
   * The text itself and the text with one character left out, each once. Two numbers that are one
   * slip apart (one character changed, missing, extra, or two neighbours swapped) always share one
   * of these, so the lookup finds every possible one-slip invoice without comparing with them all.
   * The separator between groups is never left out: a slip is inside one group and keeps the count
   * of groups, so a number with 40 characters has at most 41 keys and not 80.
   */
  private static Set<String> oneDeletionVariants(String text) {
    Set<String> variants = new LinkedHashSet<>();
    variants.add(text);
    for (int i = 0; i < text.length(); i++) {
      if (text.charAt(i) != SEPARATOR) {
        variants.add(text.substring(0, i) + text.substring(i + 1));
      }
    }
    return variants;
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
    return numbered == null ? shelf.nothing() : shelf.of(numbered.set());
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

  /** The invoices of every other supplier with this very number. */
  Selection otherSuppliers(String supplierTin, InvoiceNumber number) {
    String whole = wholeNumber(number);
    Shelf shelf = number.groups().isEmpty() ? null : byWholeNumber.get(whole);
    if (shelf == null) {
      return noInvoices.nothing();
    }
    InvoiceSet own = ownOfNumber.get(new Key(supplierTin, whole));
    return own == null ? shelf.all() : shelf.all().without(shelf.of(own));
  }

  /**
   * The first invoice, in order, of this supplier whose amounts agree with these and whose number
   * is one slip from this number. Null if there is none. Same answer as walking all the invoices,
   * but only the numbers that share a key with this one are looked at. There are only so many of
   * them, because they all are one character away.
   */
  Known firstMistyped(String supplierTin, InvoiceNumber number, BigDecimal net, BigDecimal vat) {
    if (number.groups().isEmpty() || agreeing(supplierTin, net, vat).isEmpty()) {
      return null;
    }
    Known first = null;
    for (String variant : oneDeletionVariants(wholeNumber(number))) {
      String key = supplierTin + "/" + variant;
      int count = oneSlipKeys.count(key);
      for (int i = 0; i < count; i++) {
        Numbered other = numbers.get(oneSlipKeys.rank(key, i));
        // A key can be shared by chance (a hash), so supplier and number are checked here.
        if (other.supplierTin().equals(supplierTin)
            && number.kindAgainst(other.number()) == InvoiceNumber.Kind.MISTYPED) {
          Known known = other.shelf().firstAgreeing(other.set(), net, vat);
          if (known != null && (first == null || known.rank() < first.rank())) {
            first = known;
          }
        }
      }
    }
    return first;
  }
}
