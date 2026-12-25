package lk.vatmatch.evaluation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.PurchaseLine;

/**
 * The three simple methods, written from the table "Four methods on the same data" in
 * docs/quality.md. In every method an invoice is used once. If several records fit it equally well,
 * the earliest record (by invoice date, then reference) gets it.
 *
 * <p>All of them compare with the amounts left on the invoice after credit notes, which is what the
 * company sees. This is the generous choice for them. If they compared with the first amounts, a
 * record that forgot a credit note would be matched by them even more often.
 */
final class Baselines {

  private static final BigDecimal RUPEE = new BigDecimal("1.00");
  static final double BROAD_LIMIT = 0.6;

  private Baselines() {}

  static MatchingMethod exact() {
    return new Greedy("Exact") {
      @Override
      Double score(PurchaseLine r, InvoiceLine i) {
        boolean equal =
            r.supplierTin().equals(i.supplierTin())
                && r.invoiceNumber().equals(i.number())
                && r.net().compareTo(i.netLeft()) == 0
                && r.vat().compareTo(i.vatLeft()) == 0;
        return equal ? 0.0 : null;
      }
    };
  }

  static MatchingMethod normalized() {
    return new Greedy("Normalized") {
      @Override
      Double score(PurchaseLine r, InvoiceLine i) {
        if (!r.supplierTin().equals(i.supplierTin())) {
          return null;
        }
        List<String> mine = Tidy.groups(r.invoiceNumber());
        if (mine.isEmpty() || !mine.equals(Tidy.groups(i.number()))) {
          return null;
        }
        BigDecimal net = r.net().subtract(i.netLeft()).abs();
        BigDecimal vat = r.vat().subtract(i.vatLeft()).abs();
        if (net.compareTo(RUPEE) > 0 || vat.compareTo(RUPEE) > 0) {
          return null;
        }
        // A closer fit goes first, so that a record takes the invoice that it fits best.
        return -net.add(vat).doubleValue();
      }
    };
  }

  static MatchingMethod broad() {
    return new Greedy("Broad heuristic") {
      @Override
      Double score(PurchaseLine r, InvoiceLine i) {
        if (!r.supplierTin().equals(i.supplierTin())) {
          return null;
        }
        double score = broadScore(r, i);
        return score >= BROAD_LIMIT - 1e-12 ? score : null;
      }
    };
  }

  /** 60% similar number and 40% close net amount. */
  static double broadScore(PurchaseLine r, InvoiceLine i) {
    String a = Tidy.text(r.invoiceNumber());
    String b = Tidy.text(i.number());
    int longest = Math.max(a.length(), b.length());
    double number = longest == 0 ? 0 : 1.0 - (double) Tidy.editDistance(a, b) / longest;
    BigDecimal larger = r.net().max(i.netLeft());
    double amount =
        larger.signum() == 0
            ? 1.0
            : 1.0 - r.net().subtract(i.netLeft()).abs().doubleValue() / larger.doubleValue();
    return 0.6 * number + 0.4 * amount;
  }

  /** Finds every pair that fits, then gives the best pairs their invoice first. */
  private abstract static class Greedy implements MatchingMethod {

    private final String name;

    Greedy(String name) {
      this.name = name;
    }

    @Override
    public String name() {
      return name;
    }

    /** Null when the record does not fit the invoice, else a number that is higher when better. */
    abstract Double score(PurchaseLine record, InvoiceLine invoice);

    @Override
    public Map<Long, Verdict> run(List<PurchaseLine> records, List<InvoiceLine> invoices) {
      List<PurchaseLine> order = new ArrayList<>(records);
      order.sort(
          Comparator.comparing(PurchaseLine::invoiceDate).thenComparing(PurchaseLine::recordRef));
      Map<String, List<InvoiceLine>> bySupplier = new HashMap<>();
      for (InvoiceLine invoice : invoices) {
        bySupplier.computeIfAbsent(invoice.supplierTin(), k -> new ArrayList<>()).add(invoice);
      }
      record Pair(double score, int record, InvoiceLine invoice) {}
      List<Pair> pairs = new ArrayList<>();
      for (int r = 0; r < order.size(); r++) {
        for (InvoiceLine invoice : bySupplier.getOrDefault(order.get(r).supplierTin(), List.of())) {
          Double score = score(order.get(r), invoice);
          if (score != null) {
            pairs.add(new Pair(score, r, invoice));
          }
        }
      }
      pairs.sort(
          Comparator.comparingDouble(Pair::score)
              .reversed()
              .thenComparingInt(Pair::record)
              .thenComparing(p -> p.invoice().supplierTin())
              .thenComparing(p -> p.invoice().number()));
      Map<Long, Verdict> verdicts = new HashMap<>();
      java.util.Set<Long> used = new java.util.HashSet<>();
      for (Pair pair : pairs) {
        long id = order.get(pair.record()).id();
        if (!verdicts.containsKey(id) && used.add(pair.invoice().id())) {
          verdicts.put(id, Verdict.matched(pair.invoice().id()));
        }
      }
      for (PurchaseLine record : order) {
        verdicts.putIfAbsent(record.id(), Verdict.nothing());
      }
      return verdicts;
    }
  }
}
