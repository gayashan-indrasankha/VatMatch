package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.A;
import static lk.vatmatch.matching.Lines.d;
import static lk.vatmatch.matching.Lines.invoice;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import lk.vatmatch.matching.InvoiceIndex.Known;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The bits of a shelf must say what a walk over its invoices says. */
@Tag("R6")
class ShelfTest {

  /** A shelf with these invoices, numbered in the order of the list. */
  private static Shelf shelf(List<InvoiceLine> lines) {
    Shelf shelf = new Shelf();
    for (InvoiceLine line : lines) {
      shelf.add(new Known(line, InvoiceNumber.tidy(line.number()), (int) line.id() - 1));
    }
    return shelf;
  }

  private static List<Long> ids(Selection selection) {
    return selection.first(Integer.MAX_VALUE).stream().map(k -> k.line().id()).toList();
  }

  private static List<Long> walk(List<InvoiceLine> lines, Predicate<InvoiceLine> fits) {
    return lines.stream().filter(fits).map(InvoiceLine::id).toList();
  }

  /** Short and long shelves are answered in two ways, so both sizes are tried. */
  private static final int[] SIZES = {1, 63, 64, 65, 128, 129, 700, 5000};

  @Test
  void agreesInAmountLikeAWalkOverTheInvoices() {
    Random random = new Random(5);
    for (int size : SIZES) {
      List<InvoiceLine> lines = new ArrayList<>();
      for (int i = 0; i < size; i++) {
        // Amounts in steps of 25 cents around whole rupees, and some with nothing left.
        String net = BigDecimal.valueOf(50000 + 25 * random.nextInt(16), 2).toPlainString();
        String vat = BigDecimal.valueOf(9000 + 25 * random.nextInt(12), 2).toPlainString();
        lines.add(
            invoice(
                i + 1,
                A,
                "INV-" + i,
                random.nextInt(9) == 0 ? "0.00" : net,
                random.nextInt(9) == 0 ? "0.00" : vat));
      }
      Shelf shelf = shelf(lines);
      for (int probe = 0; probe < 300; probe++) {
        BigDecimal net = BigDecimal.valueOf(49800 + random.nextInt(800), 2);
        BigDecimal vat = BigDecimal.valueOf(8800 + 25 * random.nextInt(28), 2);

        assertThat(ids(shelf.agreeing(net, vat)))
            .as("%d invoices, %s and %s", size, net, vat)
            .isEqualTo(walk(lines, i -> Amounts.agree(net, vat, i.netLeft(), i.vatLeft())));
      }
    }
  }

  /**
   * Exactly Rs 1.00 away agrees and one cent more does not, at both ends, for net and VAT, on a
   * shelf that is long enough to be answered by the sorted orders.
   */
  @Test
  void agreesExactlyOneRupeeAwayAndNotOneCentMore() {
    List<InvoiceLine> lines = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      lines.add(invoice(i + 1, A, "INV-" + i, "1000.00", "180.00"));
    }
    Shelf shelf = shelf(lines);

    for (String net : new String[] {"999.00", "1001.00"}) {
      assertThat(shelf.agreeing(d(net), d("180.00")).count()).isEqualTo(100);
    }
    for (String vat : new String[] {"179.00", "181.00"}) {
      assertThat(shelf.agreeing(d("1000.00"), d(vat)).count()).isEqualTo(100);
    }
    for (String net : new String[] {"998.99", "1001.01"}) {
      assertThat(shelf.agreeing(d(net), d("180.00")).isEmpty()).isTrue();
    }
    for (String vat : new String[] {"178.99", "181.01"}) {
      assertThat(shelf.agreeing(d("1000.00"), d(vat)).isEmpty()).isTrue();
    }
  }

  private static String groups(Random random) {
    StringBuilder number = new StringBuilder();
    for (int i = random.nextInt(6); i > 0; i--) {
      number.append("AB12".charAt(random.nextInt(4))).append('-');
    }
    return number.append('Z').toString();
  }

  @Test
  void findsTheShortFormsThatAWalkOverTheInvoicesFinds() {
    Random random = new Random(6);
    for (int size : SIZES) {
      List<InvoiceLine> lines = new ArrayList<>();
      for (int i = 0; i < size; i++) {
        lines.add(invoice(i + 1, A, groups(random), "1000.00", "180.00"));
      }
      Shelf shelf = shelf(lines);
      for (int probe = 0; probe < 200; probe++) {
        InvoiceNumber typed = InvoiceNumber.tidy(groups(random));
        List<String> earlier = typed.groups().subList(0, typed.groups().size() - 1);

        assertThat(ids(shelf.havingInOrder(earlier)))
            .as("%d invoices, %s", size, typed)
            .isEqualTo(
                walk(
                    lines,
                    i -> {
                      InvoiceNumber other = InvoiceNumber.tidy(i.number());
                      return typed.groups().equals(other.groups()) || typed.isShortFormOf(other);
                    }));
      }
    }
  }
}
