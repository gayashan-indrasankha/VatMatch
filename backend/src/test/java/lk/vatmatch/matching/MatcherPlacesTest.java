package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.A;
import static lk.vatmatch.matching.Lines.invoice;
import static lk.vatmatch.matching.Lines.record;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * What the index keeps after matching must stay within a fixed number of places for each record and
 * invoice, whatever the numbers are. A list for each record or for each different number would be
 * far above it.
 */
@Tag("R6")
class MatcherPlacesTest {

  /** Far above what the months below need, and far below one list for each record. */
  private static final long PLACES_EACH = 100;

  private static void staysWithinTheBound(List<PurchaseLine> records, List<InvoiceLine> invoices) {
    InvoiceIndex index = new InvoiceIndex(invoices);
    MatchState state = new MatchState(records, index);
    new ThreeRounds(state).run();
    new LeftoverCheck(state).run();

    assertThat(index.placesKept())
        .isLessThanOrEqualTo(PLACES_EACH * (records.size() + invoices.size()));
  }

  /** Forty characters, letters and digits in turn, so every character is a group. */
  private static String fortyCharacters(int i) {
    StringBuilder number = new StringBuilder();
    for (int c = 0; c < 19; c++) {
      number.append((char) ('A' + c)).append(c % 10);
    }
    return number.append((char) ('A' + i / 260)).append((char) ('A' + i / 10 % 26)).toString()
        + i % 10;
  }

  @Test
  void forNumbersOfFortyAlternatingCharacters() {
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 0; i < 3000; i++) {
      invoices.add(invoice(i + 1, A, fortyCharacters(i), "1000.00", "180.00"));
      // The first groups and the last one, so the record is a short form of many invoices.
      records.add(record("PV-" + (i + 1), A, "A0B1-" + i % 10, "1000.00", "180.00"));
    }

    staysWithinTheBound(records, invoices);
  }

  @Test
  void forThousandsOfDifferentNumbersThatEachFitEveryInvoice() {
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    String[] groups = "A 1 B 2 C 3 D 4 E 5 F 6".split(" ");
    for (int i = 1; i <= 4095; i++) {
      invoices.add(invoice(i, A, "A1B2C3D4E5F6-" + i + "-Z", "1000.00", "180.00"));
      StringBuilder picked = new StringBuilder();
      for (int bit = 0; bit < groups.length; bit++) {
        if ((i & (1 << bit)) != 0) {
          picked.append(groups[bit]).append('-');
        }
      }
      records.add(record("PV-" + i, A, picked.append('Z').toString(), "1000.00", "180.00"));
    }

    staysWithinTheBound(records, invoices);
  }

  @Test
  void forAmountsAndNumbersThatEveryRecordLooksUpInLongLists() {
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= 5000; i++) {
      // Different raw numbers that all tidy to INV|1, so one number has a very long list.
      String raw = " ".repeat(i / 100) + "INV-" + "0".repeat(i % 100) + "1";
      invoices.add(invoice(i, A, raw, (1000 + i % 20) + ".00", "180.00"));
      records.add(record("PV-" + i, A, "INV-1", (1000 + i % 19) + ".50", "180.00"));
    }

    staysWithinTheBound(records, invoices);
  }
}
