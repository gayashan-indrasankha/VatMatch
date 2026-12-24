package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The slowest case of "Keeping it fast": one supplier with thousands of equal amounts. */
@Tag("R9")
class MatcherSpeedTest {

  private static final int COUNT = 5000;

  private static List<InvoiceLine> invoices() {
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int i = 1; i <= COUNT; i++) {
      invoices.add(invoice(i, A, "INV-" + i, "1000.00", "180.00"));
    }
    return invoices;
  }

  private static List<PurchaseLine> records(String prefix) {
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= COUNT; i++) {
      records.add(record("PV-" + i, A, prefix + i, "1000.00", "180.00"));
    }
    return records;
  }

  @Test
  void matchesFiveThousandRecordsOfOneSupplierWithOneAmountWhenTheNumbersAreTheSame() {
    Matching m =
        assertTimeoutPreemptively(
            Duration.ofSeconds(5), () -> Matcher.match(records("INV-"), invoices()));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.SAME_NUMBER);
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  @Test
  void endsInTimeWhenEveryRecordCouldBeEveryInvoiceByAmountAlone() {
    Matching m =
        assertTimeoutPreemptively(
            Duration.ofSeconds(5), () -> Matcher.match(records("ZZZ "), invoices()));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.ONLY_AMOUNT_FITS);
    assertThat(m.outcomes()).allMatch(o -> o.couldBe() == COUNT && o.couldBeIds().size() == 20);
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  @Test
  void endsInTimeWhenEveryRecordIsOneSlipFromEveryInvoice() {
    // "INW-1" is one changed letter away from "INV-1", and the amounts fit all 5,000 invoices.
    Matching m =
        assertTimeoutPreemptively(
            Duration.ofSeconds(5), () -> Matcher.match(records("INW-"), invoices()));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT);
  }

  @Test
  void endsInTimeWhenEveryRecordHasTheNumberOfOneInvoiceAndWrongAmounts() {
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= COUNT; i++) {
      records.add(record("PV-" + i, A, "INV-" + i, "1500.00", "270.00"));
    }

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices()));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.AMOUNTS_DIFFER);
  }
}
