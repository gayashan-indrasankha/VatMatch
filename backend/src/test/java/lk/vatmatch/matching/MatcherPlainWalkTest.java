package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.d;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The matcher must give what the rules give when every record is compared with every invoice. The
 * plain walk below does exactly that, without any lookup. The months have long lists, so that the
 * matcher uses its bit sets, and amounts at the edges of Rs 1.00.
 */
@Tag("R9")
class MatcherPlainWalkTest {

  private static final String[] SUPPLIERS = {"999100001", "999100002", "999100003"};
  private static final int[] CENTS_AWAY = {-101, -100, -99, 0, 0, 0, 99, 100, 101};

  private static String number(Random random) {
    String[] shapes = {"INV-%d", "inv/0%d", "A-1-INV-%d", "B-1-INV-%d", "A-2-B-%d", "%d", "Q-%d-X"};
    // Groups that repeat, so that a short form can find them in more than one place.
    String[] repeated = {"A1-%d", "A1A1-%d", "A1A1A1-%d", "1A1A-%d", "AA-1-1-%d", "1-%d", "1-1-%d"};
    if (random.nextInt(3) == 0) {
      return repeated[random.nextInt(repeated.length)].formatted(random.nextInt(6));
    }
    return shapes[random.nextInt(shapes.length)].formatted(random.nextInt(30));
  }

  private static BigDecimal amount(Random random, String... bases) {
    return d(bases[random.nextInt(bases.length)])
        .add(BigDecimal.valueOf(CENTS_AWAY[random.nextInt(CENTS_AWAY.length)], 2));
  }

  private static List<InvoiceLine> invoices(Random random, int count) {
    List<InvoiceLine> invoices = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    // Most invoices are of the first supplier, so its lists are long.
    for (int i = 0; i < count; i++) {
      String tin = SUPPLIERS[random.nextInt(5) == 0 ? 1 + random.nextInt(2) : 0];
      // Spaces in front make many different numbers that tidy to the same one.
      String number = " ".repeat(random.nextInt(8)) + number(random);
      if (!seen.add(tin + "/" + number)) {
        continue;
      }
      BigDecimal net = amount(random, "1000.00", "1002.00", "1500.00");
      BigDecimal vat = amount(random, "180.00", "182.00");
      int left = random.nextInt(12);
      BigDecimal netLeft = left == 0 ? d("0.00") : left == 1 ? d("900.00") : net;
      BigDecimal vatLeft = left == 0 ? d("0.00") : left == 1 ? d("162.00") : vat;
      invoices.add(
          new InvoiceLine(
              invoices.size() + 1,
              tin,
              number,
              net,
              vat,
              netLeft,
              vatLeft,
              random.nextInt(8) == 0));
    }
    return invoices;
  }

  /** Half of the records copy an invoice, sometimes with a slip, and half are made up. */
  private static List<PurchaseLine> records(Random random, int count, List<InvoiceLine> invoices) {
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      InvoiceLine model =
          random.nextBoolean() ? invoices.get(random.nextInt(invoices.size())) : null;
      String tin =
          model != null
              ? model.supplierTin()
              : SUPPLIERS[random.nextInt(random.nextBoolean() ? 1 : 3)];
      String typed = model != null ? model.number() : number(random);
      int change = random.nextInt(12);
      if (change == 0) {
        typed = "--"; // no usable number
      } else if (change < 4) {
        typed = typed + random.nextInt(10); // one character extra
      }
      BigDecimal net = amount(random, "1000.00", "1002.00", "1500.00", "900.00", "5000.00");
      BigDecimal vat = amount(random, "180.00", "182.00", "162.00", "900.00");
      records.add(
          new PurchaseLine(
              i + 1,
              "PV-" + (10000 + i),
              tin,
              typed,
              LocalDate.of(2026, 10, 1 + random.nextInt(3)),
              model != null && random.nextBoolean() ? model.net() : net,
              model != null && random.nextBoolean() ? model.vat() : vat));
    }
    return records;
  }

  @Test
  void givesTheResultsCountsAndPossibleInvoicesOfAPlainWalk() {
    Set<Reason> reached = new HashSet<>();
    int longest = 0;
    int[] sizes = {8, 60, 900};
    for (long seed = 1; seed <= 300; seed++) {
      Random random = new Random(seed);
      List<InvoiceLine> invoices = invoices(random, sizes[(int) (seed % 3)]);
      // Few records as well as many, so that not every invoice is named by some result.
      List<PurchaseLine> records =
          records(random, 1 + random.nextInt(seed % 2 == 0 ? 5 : 80), invoices);

      Matching matching = Matcher.match(records, invoices);

      assertThat(matching).as("month %d", seed).isEqualTo(new Walk(records, invoices).match());
      for (MatchOutcome o : matching.outcomes()) {
        reached.add(o.reason());
        longest = Math.max(longest, o.couldBe());
      }
    }
    assertThat(reached).containsExactlyInAnyOrder(Reason.values());
    assertThat(longest).isGreaterThan(100);
  }

  /** The rules of docs/design.md, one after the other, over all invoices. */
  private static final class Walk {

    private final List<PurchaseLine> records;
    private final List<InvoiceLine> invoices;
    private final Map<Long, MatchOutcome> results = new HashMap<>();
    private final Set<InvoiceLine> used = new HashSet<>();
    private final Set<InvoiceLine> named = new HashSet<>();

    Walk(List<PurchaseLine> records, List<InvoiceLine> invoices) {
      this.records = new ArrayList<>(records);
      this.records.sort(
          Comparator.comparing(PurchaseLine::invoiceDate).thenComparing(PurchaseLine::recordRef));
      this.invoices = new ArrayList<>(invoices);
      this.invoices.sort(
          Comparator.comparing(InvoiceLine::number).thenComparing(InvoiceLine::supplierTin));
      invoices.stream().filter(InvoiceLine::usedByApprovedRecord).forEach(used::add);
    }

    Matching match() {
      round(InvoiceNumber.Kind.SAME, Reason.SAME_NUMBER);
      round(InvoiceNumber.Kind.SHORT_FORM, Reason.SHORT_NUMBER);
      mistyped();
      records.stream().filter(this::open).forEach(this::leftover);
      List<Long> unrecorded =
          invoices.stream()
              .filter(i -> i.vatLeft().signum() > 0 && !i.usedByApprovedRecord())
              .filter(i -> !named.contains(i))
              .map(InvoiceLine::id)
              .toList();
      // The matcher gives the records earliest first, so the same order is made here.
      return new Matching(records.stream().map(r -> results.get(r.id())).toList(), unrecorded);
    }

    private boolean open(PurchaseLine record) {
      return !results.containsKey(record.id());
    }

    private List<InvoiceLine> find(Predicate<InvoiceLine> fits) {
      return invoices.stream().filter(fits).toList();
    }

    private static InvoiceNumber.Kind kind(PurchaseLine r, InvoiceLine i) {
      return InvoiceNumber.tidy(r.invoiceNumber()).kindAgainst(InvoiceNumber.tidy(i.number()));
    }

    private static boolean sameSupplier(PurchaseLine r, InvoiceLine i) {
      return r.supplierTin().equals(i.supplierTin());
    }

    private static boolean agree(PurchaseLine r, InvoiceLine i) {
      return Amounts.agree(r.net(), r.vat(), i.netLeft(), i.vatLeft());
    }

    private static boolean fitsNumber(PurchaseLine r, InvoiceLine i) {
      return sameSupplier(r, i)
          && (kind(r, i) == InvoiceNumber.Kind.SAME || kind(r, i) == InvoiceNumber.Kind.SHORT_FORM);
    }

    private void round(InvoiceNumber.Kind kind, Reason reason) {
      Map<InvoiceLine, List<PurchaseLine>> claims = new HashMap<>();
      for (PurchaseLine r : records.stream().filter(this::open).toList()) {
        List<InvoiceLine> found =
            find(i -> sameSupplier(r, i) && kind(r, i) == kind && agree(r, i));
        if (found.size() > 1) {
          unclear(r, Reason.SEVERAL_INVOICES_FIT, found);
        } else if (found.size() == 1) {
          InvoiceLine invoice = found.get(0);
          if (used.contains(invoice)) {
            with(r, invoice, Reason.INVOICE_ALREADY_USED, null);
          } else {
            claims.computeIfAbsent(invoice, k -> new ArrayList<>()).add(r);
          }
        }
      }
      claims.forEach((invoice, claimers) -> {
        with(claimers.get(0), invoice, reason, null);
        claimers.stream().skip(1).forEach(r -> with(r, invoice, Reason.INVOICE_ALREADY_USED, null));
        used.add(invoice);
      });
    }

    private void mistyped() {
      Map<InvoiceLine, List<PurchaseLine>> claims = new HashMap<>();
      for (PurchaseLine r : records.stream().filter(this::open).toList()) {
        List<InvoiceLine> agreeing = find(i -> sameSupplier(r, i) && agree(r, i));
        InvoiceLine found =
            agreeing.stream()
                .filter(i -> kind(r, i) == InvoiceNumber.Kind.MISTYPED)
                .findFirst()
                .orElse(null);
        if (found == null) {
          continue;
        }
        if (agreeing.size() > 1) {
          unclear(r, Reason.SEVERAL_INVOICES_FIT, agreeing);
        } else if (!find(i -> fitsNumber(r, i)).isEmpty()) {
          unclear(
              r, Reason.NUMBER_AND_AMOUNT_DISAGREE, find(i -> fitsNumber(r, i) || i.equals(found)));
        } else if (used.contains(found)) {
          with(r, found, Reason.INVOICE_ALREADY_USED, null);
        } else {
          claims.computeIfAbsent(found, k -> new ArrayList<>()).add(r);
        }
      }
      claims.forEach((invoice, claimers) -> {
        if (claimers.size() == 1) {
          with(claimers.get(0), invoice, Reason.MISTYPED_NUMBER, null);
          used.add(invoice);
        } else {
          claimers.forEach(r -> unclear(r, Reason.SEVERAL_RECORDS_FIT, List.of(invoice)));
        }
      });
    }

    private void leftover(PurchaseLine r) {
      List<InvoiceLine> usedSame =
          find(
              i -> used.contains(i) && sameSupplier(r, i) && kind(r, i) == InvoiceNumber.Kind.SAME);
      List<InvoiceLine> elsewhere =
          find(i ->
              !used.contains(i)
                  && !sameSupplier(r, i)
                  && kind(r, i) == InvoiceNumber.Kind.SAME
                  && agree(r, i));
      List<InvoiceLine> fits = find(i -> !used.contains(i) && fitsNumber(r, i));
      List<InvoiceLine> amountOnly =
          find(i -> !used.contains(i) && sameSupplier(r, i) && agree(r, i));
      if (!usedSame.isEmpty()) {
        with(r, usedSame.get(0), Reason.INVOICE_ALREADY_USED, null);
      } else if (!elsewhere.isEmpty()) {
        unclear(r, Reason.OTHER_SUPPLIER_FITS, elsewhere);
      } else if (fits.size() == 1) {
        amountDiffers(r, fits.get(0));
      } else if (fits.size() > 1) {
        unclear(r, Reason.SEVERAL_INVOICES_FIT, fits);
      } else if (!amountOnly.isEmpty()) {
        unclear(r, Reason.ONLY_AMOUNT_FITS, amountOnly);
      } else {
        results.put(
            r.id(), new MatchOutcome(r.id(), Reason.NOTHING_FOUND, null, null, List.of(), 0));
      }
    }

    private void amountDiffers(PurchaseLine r, InvoiceLine i) {
      boolean creditNote =
          i.net().compareTo(i.netLeft()) != 0 || i.vat().compareTo(i.vatLeft()) != 0;
      Reason reason =
          creditNote && Amounts.agree(r.net(), r.vat(), i.net(), i.vat())
              ? Reason.CREDIT_NOTE_NOT_DEDUCTED
              : Reason.AMOUNTS_DIFFER;
      with(
          r,
          i,
          reason,
          Amounts.difference(r.net(), r.vat(), i.netLeft(), i.vatLeft()).orElseThrow());
    }

    private void with(PurchaseLine r, InvoiceLine invoice, Reason reason, Difference difference) {
      named.add(invoice);
      results.put(r.id(), new MatchOutcome(r.id(), reason, difference, invoice.id(), List.of(), 0));
    }

    private void unclear(PurchaseLine r, Reason reason, List<InvoiceLine> couldBe) {
      named.addAll(couldBe);
      List<Long> first = couldBe.stream().limit(20).map(InvoiceLine::id).toList();
      results.put(r.id(), new MatchOutcome(r.id(), reason, null, null, first, couldBe.size()));
    }
  }
}
