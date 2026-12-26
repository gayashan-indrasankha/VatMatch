package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceIndex.Known;

/**
 * A list of invoices in order that the index keeps and hands out again and again, and that is never
 * changed after it is filled. Callers may remember work done for it by its identity. A plain list
 * is a one-off answer and must not be remembered.
 *
 * <p>{@link #agreeing} answers "which of these agree in amount". When every invoice agrees, which
 * is the common case, the answer is the list itself. Otherwise the answers are kept only while the
 * {@link Budget} lasts, so memory grows with the number of invoices and not with the number of
 * different amounts that records have.
 */
final class InvoiceList extends ArrayList<Known> {

  /** How many places of answers may still be kept. It never changes an answer, only the speed. */
  static final class Budget {
    private long left;

    Budget(int invoiceCount) {
      this.left = 8L * invoiceCount + 1024;
    }

    boolean take(int places) {
      if (places > left) {
        return false;
      }
      left -= places;
      return true;
    }
  }

  private final Budget budget;
  private final Map<String, InvoiceList> kept = new HashMap<>();
  // The smallest and largest amounts left, found once, when the list is full.
  private BigDecimal minNet;
  private BigDecimal maxNet;
  private BigDecimal minVat;
  private BigDecimal maxVat;

  InvoiceList(Budget budget) {
    this.budget = budget;
  }

  /** The invoices of this list whose amounts agree with these, in the same order. */
  List<Known> agreeing(BigDecimal net, BigDecimal vat) {
    if (isEmpty()) {
      return this;
    }
    findLimits();
    // Amounts are within Rs 1.00 of each amount between the smallest and the largest if they are
    // within Rs 1.00 of both ends, so four corners are enough to know that every invoice agrees.
    if (Amounts.agree(net, vat, minNet, minVat)
        && Amounts.agree(net, vat, minNet, maxVat)
        && Amounts.agree(net, vat, maxNet, minVat)
        && Amounts.agree(net, vat, maxNet, maxVat)) {
      return this;
    }
    String key = net.toPlainString() + "/" + vat.toPlainString();
    InvoiceList cached = kept.get(key);
    if (cached != null) {
      return cached;
    }
    List<Known> found = new ArrayList<>();
    for (Known known : this) {
      if (Amounts.agree(net, vat, known.line().netLeft(), known.line().vatLeft())) {
        found.add(known);
      }
    }
    if (!budget.take(found.size() + 1)) {
      return found;
    }
    InvoiceList remembered = new InvoiceList(budget);
    remembered.addAll(found);
    kept.put(key, remembered);
    return remembered;
  }

  private void findLimits() {
    if (minNet != null) {
      return;
    }
    for (Known known : this) {
      BigDecimal net = known.line().netLeft();
      BigDecimal vat = known.line().vatLeft();
      minNet = minNet == null || net.compareTo(minNet) < 0 ? net : minNet;
      maxNet = maxNet == null || net.compareTo(maxNet) > 0 ? net : maxNet;
      minVat = minVat == null || vat.compareTo(minVat) < 0 ? vat : minVat;
      maxVat = maxVat == null || vat.compareTo(maxVat) > 0 ? vat : maxVat;
    }
  }
}
