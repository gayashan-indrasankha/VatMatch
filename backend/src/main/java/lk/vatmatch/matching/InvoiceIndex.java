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

  private record Key(String first, String second) {}

  private static final Comparator<InvoiceLine> BY_NUMBER_THEN_TIN =
      Comparator.comparing(InvoiceLine::number).thenComparing(InvoiceLine::supplierTin);

  private final List<Known> all = new ArrayList<>();
  private final Map<Key, List<Known>> byLastGroup = new HashMap<>();
  private final Map<Key, List<Known>> byVatRupee = new HashMap<>();
  private final Map<String, List<Known>> byWholeNumber = new HashMap<>();
  private final Map<Key, List<Known>> byOneDeletion = new HashMap<>();
  private final Map<Key, List<Known>> agreeingCache = new HashMap<>();
  private final Map<Key, List<Known>> numberFitsCache = new HashMap<>();

  InvoiceIndex(List<InvoiceLine> invoices) {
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
        for (String variant : oneDeletionVariants(wholeNumber(known.number()))) {
          add(byOneDeletion, new Key(line.supplierTin(), variant), known);
        }
      }
      add(byVatRupee, new Key(line.supplierTin(), rupees(line.vatLeft()).toString()), known);
    }
  }

  private static void add(Map<Key, List<Known>> map, Key key, Known known) {
    map.computeIfAbsent(key, k -> new ArrayList<>()).add(known);
  }

  static String wholeNumber(InvoiceNumber number) {
    return String.join("|", number.groups());
  }

  /**
   * The text itself and the text with one character left out, each once. Two numbers that are one
   * slip apart (one character changed, missing, extra, or two neighbours swapped) always share one
   * of these, so the lookup finds every possible one-slip invoice without comparing with them all.
   */
  private static Set<String> oneDeletionVariants(String text) {
    Set<String> variants = new LinkedHashSet<>();
    variants.add(text);
    for (int i = 0; i < text.length(); i++) {
      variants.add(text.substring(0, i) + text.substring(i + 1));
    }
    return variants;
  }

  private static BigInteger rupees(BigDecimal amount) {
    return amount.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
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
  List<Known> numberFits(String supplierTin, InvoiceNumber number) {
    String last = number.lastGroup();
    if (last == null) {
      return List.of();
    }
    // Records with the same tidied number share one list, which is never changed afterwards.
    return numberFitsCache.computeIfAbsent(
        new Key(supplierTin, wholeNumber(number)),
        k -> {
          List<Known> fits = new ArrayList<>();
          for (Known known : withLastGroup(supplierTin, last)) {
            InvoiceNumber.Kind kind = number.kindAgainst(known.number());
            if (kind == InvoiceNumber.Kind.SAME || kind == InvoiceNumber.Kind.SHORT_FORM) {
              fits.add(known);
            }
          }
          return fits;
        });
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
    List<List<Known>> candidates = new ArrayList<>();
    int candidateCount = 0;
    for (String variant : oneDeletionVariants(wholeNumber(number))) {
      List<Known> list = byOneDeletion.getOrDefault(new Key(supplierTin, variant), List.of());
      candidates.add(list);
      candidateCount += list.size();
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
    for (List<Known> list : candidates) {
      for (Known known : list) {
        if (first != null && known.rank() >= first.rank()) {
          break; // the list is in order, so nothing later in it can be earlier
        }
        InvoiceLine line = known.line();
        if (number.kindAgainst(known.number()) == InvoiceNumber.Kind.MISTYPED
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
   * used or not. The VAT left is looked up by whole rupees, one rupee either side. Records with the
   * same amounts share one answer.
   */
  List<Known> agreeing(String supplierTin, BigDecimal net, BigDecimal vat) {
    Key cacheKey = new Key(supplierTin, net.toPlainString() + "/" + vat.toPlainString());
    List<Known> cached = agreeingCache.get(cacheKey);
    if (cached != null) {
      return cached;
    }
    BigInteger rupees = rupees(vat);
    List<Known> found = new ArrayList<>();
    for (int step = -1; step <= 1; step++) {
      Key key = new Key(supplierTin, rupees.add(BigInteger.valueOf(step)).toString());
      for (Known known : byVatRupee.getOrDefault(key, List.of())) {
        InvoiceLine line = known.line();
        if (Amounts.agree(net, vat, line.netLeft(), line.vatLeft())) {
          found.add(known);
        }
      }
    }
    found.sort(Comparator.comparingInt(Known::rank));
    agreeingCache.put(cacheKey, found);
    return found;
  }
}
