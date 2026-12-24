package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.d;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Properties over 1,000 small made-up months. The months come from a generator in this file, not
 * from the evaluation, so that the matcher is not graded by its own author's reading of the rules.
 */
@Tag("R9")
class MatcherPropertiesTest {

  private static final int MONTHS = 1000;
  private static final String[] SUPPLIERS = {"999100001", "999100002", "999100003"};
  private static final String[] AMOUNTS = {"1000.00", "1000.40", "2500.00", "40000.00"};

  /** One made-up month. */
  private record Month(List<PurchaseLine> records, List<InvoiceLine> invoices) {}

  private static Month month(long seed) {
    Random random = new Random(seed);
    int invoiceCount = random.nextInt(0, 9);
    List<InvoiceLine> invoices = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < invoiceCount; i++) {
      String tin = SUPPLIERS[random.nextInt(random.nextBoolean() ? 1 : 3)];
      String number = number(random);
      if (!seen.add(tin + "/" + number)) {
        continue;
      }
      BigDecimal net = d(AMOUNTS[random.nextInt(AMOUNTS.length)]);
      BigDecimal vat = net.multiply(d("0.18")).setScale(2, java.math.RoundingMode.HALF_UP);
      BigDecimal netLeft = net;
      BigDecimal vatLeft = vat;
      if (random.nextInt(5) == 0) {
        netLeft = random.nextBoolean() ? BigDecimal.ZERO.setScale(2) : net.divide(d("2"));
        vatLeft = netLeft.signum() == 0 ? BigDecimal.ZERO.setScale(2) : vat.divide(d("2"));
      }
      invoices.add(
          new InvoiceLine(
              1000 + invoices.size(),
              tin,
              number,
              net,
              vat,
              netLeft,
              vatLeft,
              random.nextInt(5) == 0));
    }
    int recordCount = random.nextInt(0, 11);
    List<Integer> refOrder =
        new ArrayList<>(java.util.stream.IntStream.range(0, recordCount).boxed().toList());
    Collections.shuffle(refOrder, random);
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 0; i < recordCount; i++) {
      InvoiceLine model =
          invoices.isEmpty() || random.nextInt(6) == 0
              ? null
              : invoices.get(random.nextInt(invoices.size()));
      String tin =
          model != null && random.nextInt(8) > 0
              ? model.supplierTin()
              : SUPPLIERS[random.nextInt(SUPPLIERS.length)];
      String typed = model == null ? number(random) : typo(random, model.number());
      BigDecimal net = model == null ? d(AMOUNTS[random.nextInt(AMOUNTS.length)]) : model.net();
      BigDecimal vat =
          model == null
              ? net.multiply(d("0.18")).setScale(2, java.math.RoundingMode.HALF_UP)
              : model.vat();
      switch (random.nextInt(4)) {
        case 0 -> net = net.add(d("0.40"));
        case 1 -> vat = vat.add(d("30.00"));
        default -> {}
      }
      records.add(
          new PurchaseLine(
              i + 1,
              "PV-" + (1000 + refOrder.get(i)),
              tin,
              typed,
              LocalDate.of(2026, 10, 1 + random.nextInt(3)),
              net,
              vat));
    }
    return new Month(records, invoices);
  }

  private static String number(Random random) {
    String[] shapes = {"26OCT_COL_%05d", "26OCT_KAN_%05d", "COL-%d", "%d", "A-%d", "A-0%d"};
    return shapes[random.nextInt(shapes.length)].formatted(120 + random.nextInt(7));
  }

  /** Writes the number as a person might: exactly, in other case, short, or with a slip. */
  private static String typo(Random random, String number) {
    return switch (random.nextInt(5)) {
      case 0 -> number.toLowerCase(java.util.Locale.ROOT).replace('_', '-');
      case 1 -> number.substring(number.length() / 2);
      case 2 -> {
        char[] c = number.toCharArray();
        int i = c.length - 1 - random.nextInt(2);
        char t = c[i];
        c[i] = c[i - 1];
        c[i - 1] = t;
        yield new String(c);
      }
      case 3 -> number + random.nextInt(10);
      default -> number;
    };
  }

  /** The answer without ids, so that two runs on differently numbered input can be compared. */
  private static TreeMap<String, String> canonical(Month month, Matching matching) {
    var recordRefs =
        month.records().stream()
            .collect(Collectors.toMap(PurchaseLine::id, PurchaseLine::recordRef));
    var invoiceKeys =
        month.invoices().stream()
            .collect(Collectors.toMap(InvoiceLine::id, i -> i.number() + "@" + i.supplierTin()));
    TreeMap<String, String> answer = new TreeMap<>();
    for (MatchOutcome o : matching.outcomes()) {
      answer.put(
          recordRefs.get(o.purchaseId()),
          o.reason()
              + " "
              + o.difference()
              + " "
              + (o.invoiceId() == null ? null : invoiceKeys.get(o.invoiceId()))
              + " "
              + o.couldBeIds().stream().map(invoiceKeys::get).toList()
              + " "
              + o.couldBe());
    }
    answer.put(
        "unrecorded",
        matching.unrecordedInvoiceIds().stream().map(invoiceKeys::get).toList().toString());
    return answer;
  }

  /** The same month with the records and invoices shuffled and all ids changed. */
  private static Month shuffled(Month month, long seed) {
    Random random = new Random(seed);
    List<PurchaseLine> records = month.records();
    // A new id for every record, whatever the old one: distinct, and in another order.
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < records.size(); i++) {
      ids.add(5_000L + i);
    }
    Collections.shuffle(ids, random);
    List<PurchaseLine> renumbered = new ArrayList<>();
    for (int i = 0; i < records.size(); i++) {
      PurchaseLine r = records.get(i);
      renumbered.add(
          new PurchaseLine(
              ids.get(i),
              r.recordRef(),
              r.supplierTin(),
              r.invoiceNumber(),
              r.invoiceDate(),
              r.net(),
              r.vat()));
    }
    Collections.shuffle(renumbered, random);
    List<Long> invoiceIds = new ArrayList<>();
    for (int i = 0; i < month.invoices().size(); i++) {
      invoiceIds.add(9_000L + i);
    }
    Collections.shuffle(invoiceIds, random);
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int i = 0; i < month.invoices().size(); i++) {
      InvoiceLine v = month.invoices().get(i);
      invoices.add(
          new InvoiceLine(
              invoiceIds.get(i),
              v.supplierTin(),
              v.number(),
              v.net(),
              v.vat(),
              v.netLeft(),
              v.vatLeft(),
              v.usedByApprovedRecord()));
    }
    Collections.shuffle(invoices, random);
    return new Month(renumbered, invoices);
  }

  @Test
  void theAnswerIsTheSameInAnyOrderAndWithAnyIds() {
    for (long seed = 1; seed <= MONTHS; seed++) {
      Month month = month(seed);
      Month other = shuffled(month, seed);

      var expected = canonical(month, Matcher.match(month.records(), month.invoices()));
      var actual = canonical(other, Matcher.match(other.records(), other.invoices()));

      assertThat(actual).as("month %d", seed).isEqualTo(expected);
    }
  }

  @Test
  void theOutcomesComeInTheSameOrderWhateverTheOrderOfArrival() {
    for (long seed = 1; seed <= MONTHS; seed++) {
      Month month = month(seed);
      Month reversed = new Month(month.records().reversed(), month.invoices().reversed());

      assertThat(Matcher.match(reversed.records(), reversed.invoices()))
          .as("month %d", seed)
          .isEqualTo(Matcher.match(month.records(), month.invoices()));
    }
  }

  @Test
  void noInvoiceIsMatchedTwiceOrMatchedWhenItIsUsedOrHasNothingLeft() {
    for (long seed = 1; seed <= MONTHS; seed++) {
      Month month = month(seed);
      Matching matching = Matcher.match(month.records(), month.invoices());
      Set<Long> matched = new HashSet<>();
      for (MatchOutcome o : matching.outcomes()) {
        if (o.result() != Result.MATCHED) {
          continue;
        }
        assertThat(matched.add(o.invoiceId()))
            .as("month %d invoice %d twice", seed, o.invoiceId())
            .isTrue();
        InvoiceLine invoice =
            month.invoices().stream()
                .filter(i -> i.id() == o.invoiceId())
                .findFirst()
                .orElseThrow();
        assertThat(invoice.usedByApprovedRecord()).as("month %d", seed).isFalse();
        assertThat(invoice.netLeft().signum()).isPositive();
        assertThat(invoice.vatLeft().signum()).isPositive();
        PurchaseLine record =
            month.records().stream()
                .filter(r -> r.id() == o.purchaseId())
                .findFirst()
                .orElseThrow();
        assertThat(invoice.supplierTin()).isEqualTo(record.supplierTin());
      }
    }
  }

  @Test
  void everyRecordHasOneOutcomeThatFitsTheSchema() {
    for (long seed = 1; seed <= MONTHS; seed++) {
      Month month = month(seed);
      Matching matching = Matcher.match(month.records(), month.invoices());

      assertThat(matching.outcomes().stream().map(MatchOutcome::purchaseId))
          .as("month %d", seed)
          .containsExactlyInAnyOrderElementsOf(
              month.records().stream().map(PurchaseLine::id).toList());
      for (MatchOutcome o : matching.outcomes()) {
        boolean unclear = o.result() == Result.UNCLEAR;
        boolean none = unclear || o.result() == Result.NOT_REPORTED;
        assertThat(o.invoiceId() == null).as("month %d %s", seed, o).isEqualTo(none);
        assertThat(o.couldBe() > 0).as("month %d %s", seed, o).isEqualTo(unclear);
        assertThat(o.couldBeIds()).hasSize(Math.min(20, o.couldBe()));
        assertThat(o.difference() != null)
            .as("month %d %s", seed, o)
            .isEqualTo(o.result() == Result.AMOUNT_DIFFERS);
      }
    }
  }

  @Test
  void approvingSomeMatchedRecordsChangesNoOtherResult() {
    int checked = 0;
    for (long seed = 1; seed <= MONTHS; seed++) {
      Month month = month(seed);
      Matching before = Matcher.match(month.records(), month.invoices());
      Random random = new Random(seed);
      Set<Long> approvedRecords = new HashSet<>();
      Set<Long> approvedInvoices = new HashSet<>();
      for (MatchOutcome o : before.outcomes()) {
        if (o.result() == Result.MATCHED && random.nextBoolean()) {
          approvedRecords.add(o.purchaseId());
          approvedInvoices.add(o.invoiceId());
        }
      }
      if (approvedRecords.isEmpty()) {
        continue;
      }
      checked++;
      List<PurchaseLine> rest =
          month.records().stream().filter(r -> !approvedRecords.contains(r.id())).toList();
      List<InvoiceLine> invoices =
          month.invoices().stream()
              .map(i -> approvedInvoices.contains(i.id()) ? Lines.approved(i) : i)
              .toList();

      Matching after = Matcher.match(rest, invoices);

      var expected = canonical(month, before);
      approvedRecords.forEach(id ->
          expected.remove(
              month.records().stream()
                  .filter(r -> r.id() == id)
                  .findFirst()
                  .orElseThrow()
                  .recordRef()));
      assertThat(canonical(new Month(rest, invoices), after))
          .as("month %d", seed)
          .isEqualTo(expected);
    }
    assertThat(checked).as("months where something was approved").isGreaterThan(100);
  }

  @Test
  void theGeneratorReachesEveryReason() {
    Set<Reason> reached = new HashSet<>();
    for (long seed = 1; seed <= MONTHS; seed++) {
      Month month = month(seed);
      Matcher.match(month.records(), month.invoices())
          .outcomes()
          .forEach(o -> reached.add(o.reason()));
    }
    assertThat(reached).containsExactlyInAnyOrder(Reason.values());
  }
}
