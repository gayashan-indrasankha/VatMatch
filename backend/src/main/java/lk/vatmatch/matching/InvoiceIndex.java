package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The invoices, looked up by key so that no record is compared with every invoice ("Keeping it
 * fast" in docs/design.md). Every list is in plain character order of the number, then by supplier
 * TIN. That order is the {@code rank} of an invoice, and no id is used anywhere.
 */
final class InvoiceIndex {

  /** An invoice with its tidied number and its place in the order. */
  record Known(InvoiceLine line, InvoiceNumber number, int rank) {}

  private static final char SEPARATOR = '|';

  private record Key(String first, String second) {}

  private static final Comparator<InvoiceLine> BY_NUMBER_THEN_TIN =
      Comparator.comparing(InvoiceLine::number).thenComparing(InvoiceLine::supplierTin);

  private final List<Known> all = new ArrayList<>();
  private final Map<Key, List<Known>> byLastGroup = new HashMap<>();
  private final Map<Key, List<Known>> byVatRupee = new HashMap<>();
  private final Map<String, List<Known>> byWholeNumber = new HashMap<>();
  private final Map<Key, List<Known>> byTinAndWholeNumber = new HashMap<>();
  // Keys are hashed into one sorted array each, see KeyTable.
  private final KeyTable oneSlipKeys = new KeyTable();
  private final KeyTable earlierGroupKeys = new KeyTable();
  // The invoices of one supplier in the three VAT buckets around one rupee, in order.
  private final Map<Key, InvoiceList> bucketUnions = new HashMap<>();
  private final Map<Key, InvoiceList> numberFitsCache = new HashMap<>();
  private final InvoiceList.Budget budget;

  InvoiceIndex(List<InvoiceLine> invoices) {
    budget = new InvoiceList.Budget(invoices.size());
    List<InvoiceLine> sorted = new ArrayList<>(invoices);
    sorted.sort(BY_NUMBER_THEN_TIN);
    for (InvoiceLine line : sorted) {
      Known known = new Known(line, InvoiceNumber.tidy(line.number()), all.size());
      all.add(known);
      String last = known.number().lastGroup();
      if (last != null) {
        add(byLastGroup, new Key(line.supplierTin(), last), known);
        byWholeNumber
            .computeIfAbsent(wholeNumber(known.number()), k -> new ArrayList<>())
            .add(known);
        add(byTinAndWholeNumber, new Key(line.supplierTin(), wholeNumber(known.number())), known);
        for (String variant : oneDeletionVariants(wholeNumber(known.number()))) {
          oneSlipKeys.add(line.supplierTin() + "/" + variant, known.rank());
        }
        List<String> groups = known.number().groups();
        for (String group : new LinkedHashSet<>(groups.subList(0, groups.size() - 1))) {
          earlierGroupKeys.add(earlierGroupKey(line.supplierTin(), last, group), known.rank());
        }
      }
      add(byVatRupee, new Key(line.supplierTin(), rupees(line.vatLeft()).toString()), known);
    }
    oneSlipKeys.seal();
    earlierGroupKeys.seal();
  }

  private static String earlierGroupKey(String supplierTin, String lastGroup, String group) {
    return supplierTin + "/" + lastGroup + "/" + group;
  }

  /** How many keys the lookup of a mistyped number holds, to show in a test that it stays small. */
  int oneSlipKeyCount() {
    return oneSlipKeys.size();
  }

  private static void add(Map<Key, List<Known>> map, Key key, Known known) {
    map.computeIfAbsent(key, k -> new ArrayList<>()).add(known);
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

  private static BigInteger rupees(BigDecimal amount) {
    return amount.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
  }

  int earlierGroupKeyCount() {
    return earlierGroupKeys.size();
  }

  /** An empty list for a caller that builds a list to keep, such as the invoices of one kind. */
  InvoiceList newList() {
    return new InvoiceList(budget);
  }

  List<Known> all() {
    return all;
  }

  /** The invoices of one supplier whose last number group is this one. */
  List<Known> withLastGroup(String supplierTin, String lastGroup) {
    return byLastGroup.getOrDefault(new Key(supplierTin, lastGroup), List.of());
  }

  /** The invoices of every supplier whose tidied number is this one. */
  List<Known> withWholeNumber(InvoiceNumber number) {
    if (number.groups().isEmpty()) {
      return List.of();
    }
    return byWholeNumber.getOrDefault(wholeNumber(number), List.of());
  }

  /**
   * The invoices of one supplier whose number is the same as, or a short form of, this number,
   * whatever the amounts and whether used or not.
   */
  InvoiceList numberFits(String supplierTin, InvoiceNumber number) {
    String last = number.lastGroup();
    if (last == null) {
      return new InvoiceList(budget);
    }
    // Records with the same tidied number share one list, which is never changed afterwards.
    return numberFitsCache.computeIfAbsent(
        new Key(supplierTin, wholeNumber(number)),
        k -> {
          InvoiceList fits = new InvoiceList(budget);
          fits.addAll(byTinAndWholeNumber.getOrDefault(k, List.of())); // the same number
          for (Known known : shortFormCandidates(supplierTin, number)) {
            // A key can be shared by chance (a hash), so supplier and number are checked here.
            if (known.line().supplierTin().equals(supplierTin)
                && number.isShortFormOf(known.number())) {
              fits.add(known);
            }
          }
          fits.sort(Comparator.comparingInt(Known::rank));
          return fits;
        });
  }

  /**
   * The invoices that can have this number in a short form, in order. A short form keeps its last
   * group and every other group it has, so each of its earlier groups is also an earlier group of
   * the invoice. The invoices are looked up by the earlier group that fewest of them have, and the
   * caller checks each one with {@code isShortFormOf}.
   */
  private List<Known> shortFormCandidates(String supplierTin, InvoiceNumber number) {
    List<String> groups = number.groups();
    String last = number.lastGroup();
    if (groups.size() < 2) {
      return withLastGroup(supplierTin, last);
    }
    String rarestKey = null;
    int rarest = Integer.MAX_VALUE;
    for (String group : groups.subList(0, groups.size() - 1)) {
      String key = earlierGroupKey(supplierTin, last, group);
      int count = earlierGroupKeys.count(key);
      if (count < rarest) {
        rarest = count;
        rarestKey = key;
      }
    }
    List<Known> candidates = new ArrayList<>(rarest);
    for (int place = 0; place < rarest; place++) {
      candidates.add(all.get(earlierGroupKeys.rank(rarestKey, place)));
    }
    return candidates;
  }

  /**
   * The most invoices of one supplier that {@link #agreeing} could return: the size of the three
   * VAT buckets it reads. It costs three lookups, so a caller can ask it before building a list.
   */
  int agreeingAtMost(String supplierTin, BigDecimal vat) {
    BigInteger rupees = rupees(vat);
    int count = 0;
    for (int step = -1; step <= 1; step++) {
      Key key = new Key(supplierTin, rupees.add(BigInteger.valueOf(step)).toString());
      count += byVatRupee.getOrDefault(key, List.of()).size();
    }
    return count;
  }

  /**
   * The first invoice, in order, of this supplier whose amounts agree with these and whose number
   * is one slip from this number. Null if there is none. Same answer as walking all the invoices
   * whose amounts agree, but only the invoices with a nearly equal number are looked at.
   */
  Known firstMistyped(String supplierTin, InvoiceNumber number, BigDecimal net, BigDecimal vat) {
    if (number.groups().isEmpty()) {
      return null;
    }
    List<Known> agreeing = agreeing(supplierTin, net, vat);
    if (agreeing.isEmpty()) {
      return null;
    }
    List<String> keys = new ArrayList<>();
    int candidateCount = 0;
    for (String variant : oneDeletionVariants(wholeNumber(number))) {
      String key = supplierTin + "/" + variant;
      keys.add(key);
      candidateCount += oneSlipKeys.count(key);
    }
    // Walk the shorter side. Both give the first one in order, so the answer is the same.
    if (agreeing.size() <= candidateCount) {
      for (Known known : agreeing) {
        if (number.kindAgainst(known.number()) == InvoiceNumber.Kind.MISTYPED) {
          return known;
        }
      }
      return null;
    }
    Known first = null;
    for (String key : keys) {
      int count = oneSlipKeys.count(key);
      for (int place = 0; place < count; place++) {
        Known known = all.get(oneSlipKeys.rank(key, place));
        if (first != null && known.rank() >= first.rank()) {
          break; // the list is in order, so nothing later in it can be earlier
        }
        InvoiceLine line = known.line();
        // A key can be shared by chance (a hash), so the invoice is checked with the real rule.
        if (line.supplierTin().equals(supplierTin)
            && number.kindAgainst(known.number()) == InvoiceNumber.Kind.MISTYPED
            && Amounts.agree(net, vat, line.netLeft(), line.vatLeft())) {
          first = known;
          break;
        }
      }
    }
    return first;
  }

  /**
   * The invoices of one supplier whose amounts agree with these, whatever their numbers and whether
   * used or not. The VAT left is looked up by whole rupees, one rupee either side. When every
   * invoice of the three buckets agrees, which is common, the answer is the list of the buckets
   * itself and records with different amounts share it.
   */
  List<Known> agreeing(String supplierTin, BigDecimal net, BigDecimal vat) {
    BigInteger rupees = rupees(vat);
    InvoiceList union =
        bucketUnions.computeIfAbsent(
            new Key(supplierTin, rupees.toString()),
            k -> {
              InvoiceList list = new InvoiceList(budget);
              for (int step = -1; step <= 1; step++) {
                Key key = new Key(supplierTin, rupees.add(BigInteger.valueOf(step)).toString());
                list.addAll(byVatRupee.getOrDefault(key, List.of()));
              }
              list.sort(Comparator.comparingInt(Known::rank));
              return list;
            });
    return union.agreeing(net, vat);
  }
}
