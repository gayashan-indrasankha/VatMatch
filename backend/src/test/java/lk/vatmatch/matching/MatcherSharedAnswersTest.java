package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Records with the same tidied number share some answers to run faster. These tests show that the
 * sharing never lets one record take the answer of another record that differs in supplier or
 * amounts. Each case runs in both orders, so it does not matter which record is read first.
 */
@Tag("R6")
class MatcherSharedAnswersTest {

  private static MatchOutcome outcomeOf(Matching m, long id) {
    return m.outcomes().stream().filter(o -> o.purchaseId() == id).findFirst().orElseThrow();
  }

  @Test
  void twoSuppliersWithOneTidiedNumberDoNotShareTheInvoicesOfTheNumber() {
    // Only supplier B has an invoice N-1. Supplier A's record must find nothing at A, and must not
    // be told that B's invoice is A's invoice with other amounts.
    InvoiceLine ofB = invoice(10, B, "N-1", "1000.00", "180.00");
    for (String[] refs : new String[][] {{"PV-1", "PV-2"}, {"PV-2", "PV-1"}}) {
      PurchaseLine forB = record(refs[0], B, "N-1", "1200.00", "216.00");
      PurchaseLine forA = record(refs[1], A, "N-1", "5000.00", "900.00");

      Matching m = match(List.of(forB, forA), List.of(ofB));

      assertThat(outcomeOf(m, forB.id()).reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
      assertThat(outcomeOf(m, forA.id()).reason()).isEqualTo(Reason.NOTHING_FOUND);
    }
  }

  @Test
  void twoAmountsOfOneNumberDoNotShareTheOtherSupplierThatFitsOnlyOne() {
    // Supplier B has N-1 with 1000.00 and 180.00. Of the two records of supplier A, only one has
    // amounts that agree with it, so only that one is told about the other supplier.
    InvoiceLine ofB = invoice(10, B, "N-1", "1000.00", "180.00");
    for (String[] refs : new String[][] {{"PV-1", "PV-2"}, {"PV-2", "PV-1"}}) {
      PurchaseLine fits = record(refs[0], A, "N-1", "1000.00", "180.00");
      PurchaseLine netFarAway = record(refs[1], A, "N-1", "5000.00", "180.00");

      Matching m = match(List.of(fits, netFarAway), List.of(ofB));

      assertThat(outcomeOf(m, fits.id()).reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
      assertThat(outcomeOf(m, netFarAway.id()).reason()).isEqualTo(Reason.NOTHING_FOUND);
    }
  }

  @Test
  void twoVatAmountsOfOneNumberDoNotShareTheOtherSupplierThatFitsOnlyOne() {
    InvoiceLine ofB = invoice(10, B, "N-1", "1000.00", "180.00");
    for (String[] refs : new String[][] {{"PV-1", "PV-2"}, {"PV-2", "PV-1"}}) {
      PurchaseLine fits = record(refs[0], A, "N-1", "1000.00", "180.00");
      PurchaseLine vatFarAway = record(refs[1], A, "N-1", "1000.00", "900.00");

      Matching m = match(List.of(fits, vatFarAway), List.of(ofB));

      assertThat(outcomeOf(m, fits.id()).reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
      assertThat(outcomeOf(m, vatFarAway.id()).reason()).isEqualTo(Reason.NOTHING_FOUND);
    }
  }
}
