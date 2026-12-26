package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.A;
import static lk.vatmatch.matching.Lines.B;
import static lk.vatmatch.matching.Lines.d;
import static lk.vatmatch.matching.Lines.invoice;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import lk.vatmatch.matching.InvoiceIndex.Known;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The lookup of a mistyped number must find what a walk over all invoices of the supplier finds.
 */
@Tag("R6")
class InvoiceIndexTest {

  private static final String LETTERS = "AB1";

  private static String randomNumber(Random random) {
    int length = 1 + random.nextInt(5);
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < length; i++) {
      if (i > 0 && random.nextInt(4) == 0) {
        text.append('-');
      }
      text.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
    }
    return text.toString();
  }

  @Test
  void findsTheSameFirstMistypedInvoiceAsAWalkOverAllInvoicesOfTheSupplier() {
    Random random = new Random(21);
    for (int month = 0; month < 300; month++) {
      List<InvoiceLine> invoices = new ArrayList<>();
      for (int i = 0; i < 40; i++) {
        String net = random.nextInt(3) == 0 ? "1500.00" : "1000.00";
        invoices.add(
            invoice(i + 1, random.nextBoolean() ? A : B, randomNumber(random), net, "180.00"));
      }
      InvoiceIndex index = new InvoiceIndex(invoices);
      for (int probe = 0; probe < 40; probe++) {
        InvoiceNumber typed = InvoiceNumber.tidy(randomNumber(random));
        String tin = random.nextBoolean() ? A : B;

        Known expected = null;
        for (Known known : index.all()) {
          if (known.line().supplierTin().equals(tin)
              && typed.kindAgainst(known.number()) == InvoiceNumber.Kind.MISTYPED
              && Amounts.agree(
                  d("1000.00"), d("180.00"), known.line().netLeft(), known.line().vatLeft())) {
            expected = known;
            break;
          }
        }

        assertThat(index.firstMistyped(tin, typed, d("1000.00"), d("180.00")))
            .as("number %s of %s", typed, tin)
            .isEqualTo(expected);
      }
    }
  }

  @Test
  void keepsAtMostOneKeyForEachCharacterOfALongNumberAndOneMore() {
    // 40 letters and digits that alternate: every character is a group of its own (1.4).
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      StringBuilder number = new StringBuilder();
      for (int c = 0; c < 20; c++) {
        number.append((char) ('A' + (i + c) % 26)).append((i * 7 + c) % 10);
      }
      invoices.add(invoice(i + 1, A, number.toString(), "1000.00", "180.00"));
    }

    InvoiceIndex index = new InvoiceIndex(invoices);

    assertThat(index.oneSlipKeyCount()).isBetween(100 * 40, 100 * (40 + 1));
    // The keys of the earlier groups: one for each different group but the last, so at most 39
    // more.
    assertThat(index.earlierGroupKeyCount()).isBetween(100 * 20, 100 * 39);
  }

  @Test
  void findsTheSameInvoicesWithTheSameOrAShortNumberAsAWalkOverAllInvoicesOfTheSupplier() {
    Random random = new Random(22);
    for (int month = 0; month < 300; month++) {
      List<InvoiceLine> invoices = new ArrayList<>();
      for (int i = 0; i < 40; i++) {
        invoices.add(
            invoice(
                i + 1, random.nextBoolean() ? A : B, randomNumber(random), "1000.00", "180.00"));
      }
      InvoiceIndex index = new InvoiceIndex(invoices);
      for (int probe = 0; probe < 40; probe++) {
        InvoiceNumber typed = InvoiceNumber.tidy(randomNumber(random));
        String tin = random.nextBoolean() ? A : B;

        List<Known> expected = new ArrayList<>();
        for (Known known : index.all()) {
          InvoiceNumber.Kind kind = typed.kindAgainst(known.number());
          if (known.line().supplierTin().equals(tin)
              && (kind == InvoiceNumber.Kind.SAME || kind == InvoiceNumber.Kind.SHORT_FORM)) {
            expected.add(known);
          }
        }

        assertThat(index.numberFits(tin, typed))
            .as("number %s of %s", typed, tin)
            .isEqualTo(expected);
      }
    }
  }

  /** Two supplier TINs whose keys with this ending have the same hash (found by trying). */
  private static String[] tinsThatShareAHash(String ending) {
    java.util.Map<Integer, String> seen = new java.util.HashMap<>();
    for (int i = 0; ; i++) {
      String tin = String.valueOf(999000000 + i);
      String other = seen.put(KeyTable.hash(tin + ending), tin);
      if (other != null) {
        return new String[] {other, tin};
      }
    }
  }

  @Test
  void neverNamesAnInvoiceOfAnotherSupplierWhenTwoKeysShareAHash() {
    String[] tins = tinsThatShareAHash("/1/X");
    // An invoice of the other supplier has X as an earlier group and 1 as its last group.
    InvoiceIndex index =
        new InvoiceIndex(List.of(invoice(1, tins[1], "G-X-1", "1000.00", "180.00")));

    assertThat(index.numberFits(tins[0], InvoiceNumber.tidy("X-1"))).isEmpty();
    assertThat(index.numberFits(tins[1], InvoiceNumber.tidy("X-1"))).hasSize(1);
  }

  @Test
  void neverNamesAMistypedInvoiceOfAnotherSupplierWhenTwoKeysShareAHash() {
    String[] tins = tinsThatShareAHash("/X|");
    // X-2 of the other supplier is one slip from X-1 and shares the key "X|". Two invoices of the
    // first supplier agree in amount, so the lookup by key is the side that is walked.
    InvoiceIndex index =
        new InvoiceIndex(
            List.of(
                invoice(1, tins[1], "X-2", "1000.00", "180.00"),
                invoice(2, tins[0], "ZZZ-9", "1000.00", "180.00"),
                invoice(3, tins[0], "YYY-8", "1000.00", "180.00")));

    assertThat(index.firstMistyped(tins[0], InvoiceNumber.tidy("X-1"), d("1000.00"), d("180.00")))
        .isNull();
  }
}
