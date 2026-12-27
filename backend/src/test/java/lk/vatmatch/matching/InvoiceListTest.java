package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.A;
import static lk.vatmatch.matching.Lines.d;
import static lk.vatmatch.matching.Lines.invoice;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import lk.vatmatch.matching.InvoiceIndex.Known;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("R6")
class InvoiceListTest {

  @Test
  void answersLikeAWalkOverAllInvoicesWhetherOrNotTheAnswerIsKept() {
    Random random = new Random(5);
    List<InvoiceLine> lines = new ArrayList<>();
    for (int i = 0; i < 300; i++) {
      lines.add(
          invoice(
              i + 1,
              A,
              "INV-" + i,
              (500 + random.nextInt(4)) + "." + random.nextInt(10) + "0",
              (90 + random.nextInt(3)) + ".00"));
    }
    InvoiceIndex index = new InvoiceIndex(lines);
    // Few invoices, so the budget of kept answers is small and runs out during the loop.
    InvoiceList list = index.newList();
    list.addAll(index.all());

    int kept = 0;
    for (int probe = 0; probe < 2000; probe++) {
      BigDecimal net = d((499 + random.nextInt(7)) + "." + random.nextInt(100));
      BigDecimal vat = d((89 + random.nextInt(5)) + ".00");
      List<Known> expected = new ArrayList<>();
      for (Known known : index.all()) {
        if (Amounts.agree(net, vat, known.line().netLeft(), known.line().vatLeft())) {
          expected.add(known);
        }
      }

      List<Known> answer = list.agreeing(net, vat);

      assertThat(answer).isEqualTo(expected);
      if (answer instanceof InvoiceList && answer != list) {
        kept++;
      }
    }
    assertThat(kept).as("some answers are kept").isPositive();
    assertThat(kept).as("but not all, the budget ran out").isLessThan(2000);
  }

  @Test
  void answersWithTheListItselfWhenEveryInvoiceAgrees() {
    InvoiceIndex index =
        new InvoiceIndex(
            List.of(
                invoice(1, A, "INV-1", "1000.00", "180.00"),
                invoice(2, A, "INV-2", "1000.50", "180.50")));
    InvoiceList list = index.newList();
    list.addAll(index.all());

    assertThat(list.agreeing(d("1000.25"), d("180.25"))).isSameAs(list);
    assertThat(list.agreeing(d("1000.25"), d("185.00"))).isEmpty();
  }

  /** Two invoices with these amounts. A record that agrees with one only must get that one. */
  private static List<Known> answer(
      String net1, String vat1, String net2, String vat2, String recordNet, String recordVat) {
    InvoiceIndex index =
        new InvoiceIndex(
            List.of(invoice(1, A, "INV-1", net1, vat1), invoice(2, A, "INV-2", net2, vat2)));
    InvoiceList list = index.newList();
    list.addAll(index.all());
    return list.agreeing(d(recordNet), d(recordVat));
  }

  @Test
  void doesNotAnswerWithTheWholeListWhenTheSmallestNetIsMoreThanARupeeAway() {
    assertThat(answer("1000.00", "180.00", "1001.50", "180.00", "1002.00", "180.00"))
        .extracting(k -> k.line().id())
        .containsExactly(2L);
  }

  @Test
  void doesNotAnswerWithTheWholeListWhenTheLargestNetIsMoreThanARupeeAway() {
    assertThat(answer("1000.00", "180.00", "1001.50", "180.00", "999.50", "180.00"))
        .extracting(k -> k.line().id())
        .containsExactly(1L);
  }

  @Test
  void doesNotAnswerWithTheWholeListWhenTheSmallestVatIsMoreThanARupeeAway() {
    assertThat(answer("1000.00", "180.00", "1000.00", "181.50", "1000.00", "182.00"))
        .extracting(k -> k.line().id())
        .containsExactly(2L);
  }

  @Test
  void doesNotAnswerWithTheWholeListWhenTheLargestVatIsMoreThanARupeeAway() {
    assertThat(answer("1000.00", "180.00", "1000.00", "181.90", "1000.00", "180.10"))
        .extracting(k -> k.line().id())
        .containsExactly(1L);
  }
}
