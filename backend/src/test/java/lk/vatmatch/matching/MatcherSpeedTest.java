package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The slowest case of "Keeping it fast": one supplier with thousands of equal amounts. */
@Tag("R6")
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

  /**
   * 5,000 different raw numbers that all tidy to INV|1, as the database requires: the zeros, the
   * case and the separator change with i % 100, and the spaces at the start with i / 100.
   */
  private static List<InvoiceLine> invoicesWithOneTidiedNumber(int oddOneOut) {
    String[] separators = {"-", "/", " "};
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int i = 0; i < COUNT; i++) {
      String raw =
          " ".repeat(i / 100)
              + (i % 2 == 0 ? "INV" : "inv")
              + separators[i % 3]
              + "0".repeat(i % 100)
              + "1";
      boolean odd = i == oddOneOut;
      invoices.add(invoice(i + 1, A, raw, odd ? "1500.00" : "1000.00", odd ? "270.00" : "180.00"));
    }
    assertThat(invoices.stream().map(InvoiceLine::number).distinct().count()).isEqualTo(COUNT);
    return invoices;
  }

  private static List<PurchaseLine> recordsWithNumberAndAmounts(
      String number, String net, String vat) {
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= COUNT; i++) {
      records.add(record("PV-" + i, A, number, net, vat));
    }
    return records;
  }

  @Test
  void endsInTimeWhenThousandsOfRawNumbersTidyToTheSameNumberAndNoAmountFits() {
    List<InvoiceLine> invoices = invoicesWithOneTidiedNumber(-1);
    List<PurchaseLine> records = recordsWithNumberAndAmounts("INV-2", "1500.00", "270.00");

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.NOTHING_FOUND);
  }

  @Test
  void leavesEveryRecordUnclearWhenThousandsOfInvoicesHaveTheNumberAndNoAmountFits() {
    List<InvoiceLine> invoices = invoicesWithOneTidiedNumber(-1);
    List<PurchaseLine> records = recordsWithNumberAndAmounts("INV-1", "1500.00", "270.00");

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    // Check 4 of "Check what is left": the number fits several unused invoices.
    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT && o.couldBe() == COUNT);
  }

  @Test
  void findsTheOneInvoiceWhoseAmountsFitAmongThousandsWithTheSameTidiedNumber() {
    List<InvoiceLine> invoices = invoicesWithOneTidiedNumber(2999);
    PurchaseLine only = record("PV-1", A, "INV-1", "1500.00", "270.00");

    Matching m =
        assertTimeoutPreemptively(
            Duration.ofSeconds(5), () -> Matcher.match(List.of(only), invoices));

    assertThat(m.outcomes())
        .singleElement()
        .satisfies(o -> {
          assertThat(o.reason()).isEqualTo(Reason.SAME_NUMBER);
          assertThat(o.invoiceId()).isEqualTo(3000L);
        });
  }

  @Test
  void namesSeveralInvoicesThatFitInPlainCharacterOrderOfTheirNumbers() {
    // All five tidy to INV|1. Three have the amounts. The order of the ids is not the order of the
    // numbers: " " comes before "-", and "-" before "/".
    List<InvoiceLine> invoices =
        List.of(
            invoice(10, A, "INV/001", "1500.00", "270.00"),
            invoice(20, A, "INV-1", "1500.00", "270.00"),
            invoice(30, A, "INV 01", "1500.00", "270.00"),
            invoice(40, A, "inv-0001", "1000.00", "180.00"),
            invoice(50, A, "inv/1", "1000.00", "180.00"));
    PurchaseLine only = record("PV-1", A, "INV-1", "1500.00", "270.00");

    Matching m = Matcher.match(List.of(only), invoices);

    assertThat(m.outcomes())
        .singleElement()
        .satisfies(o -> {
          assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
          assertThat(o.couldBeIds()).containsExactly(30L, 20L, 10L);
        });
  }

  @Test
  void matchesTwentyThousandRecordsWhoseAmountsAllDifferAndWhoseNumbersAreAllDifferent() {
    // One VAT bucket holds every invoice, but each last group holds one. Building the list of
    // invoices that agree in amount for every record would cost 20,000 times 20,000.
    int count = 20000;
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      String net = (1000 + 3 * i) + ".00";
      invoices.add(invoice(i, A, "INV-" + i, net, "180.00"));
      records.add(record("PV-" + i, A, "INV-" + i, net, "180.00"));
    }

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> Matcher.match(records, invoices));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.SAME_NUMBER);
  }

  /**
   * One supplier, one VAT amount and one last group, with numbers that differ everywhere else (1.3
   * of the review). Every record has the last group of every invoice and fits none of them.
   */
  private static String letters(int i) {
    StringBuilder text = new StringBuilder();
    for (int rest = i, n = 0; n < 4; n++, rest /= 26) {
      text.insert(0, (char) ('A' + rest % 26));
    }
    return text.toString();
  }

  private void matchesRecordsWhoseNumbersOnlyShareTheLastGroupWithEveryInvoice(int count) {
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      invoices.add(invoice(i, A, "Q" + letters(i) + "-1", "1000.00", "180.00"));
      records.add(record("PV-" + i, A, "R" + letters(i) + "Z-1", "1000.00", "180.00"));
    }

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    assertThat(m.outcomes()).allMatch(o -> o.reason() == Reason.ONLY_AMOUNT_FITS);
    assertThat(m.outcomes()).allMatch(o -> o.couldBe() == count);
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  @Test
  void endsInTimeWhenEveryRecordSharesOnlyTheLastGroupWithEveryInvoice() {
    matchesRecordsWhoseNumbersOnlyShareTheLastGroupWithEveryInvoice(COUNT);
  }

  @Test
  void endsInTimeWhenTwentyThousandRecordsShareOnlyTheLastGroupWithEveryInvoice() {
    matchesRecordsWhoseNumbersOnlyShareTheLastGroupWithEveryInvoice(20000);
  }

  @Test
  void keepsMemorySmallWhenTwentyThousandRecordsAreAShortFormOfTwentyThousandInvoices() {
    // Every record "1" is a short form of every invoice. A list of all the invoices for each record
    // would be 400 million places, so records with the same number and amounts must share a list.
    int count = 20000;
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      invoices.add(invoice(i, A, "Q" + letters(i) + "-1", "1000.00", "180.00"));
      records.add(record("PV-" + i, A, "1", "1000.00", "180.00"));
    }

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT && o.couldBe() == count);
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  /** Records whose amounts all differ by a few cents, and all agree with every invoice. */
  private static PurchaseLine recordWithOwnAmounts(int i, String number) {
    String net = "999." + String.format("%02d", 50 + i % 100 / 2).substring(0, 2);
    String vat = String.format("179.%02d", i / 100 % 100);
    return record("PV-" + i, A, number, net, vat);
  }

  private void keepsMemorySmallWhenEveryRecordHasItsOwnAmountsThatAgreeWithEveryInvoice(
      int count, boolean shortForm) {
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      invoices.add(invoice(i, A, "Q" + letters(i) + "-1", "1000.00", "180.00"));
      records.add(recordWithOwnAmounts(i, shortForm ? "1" : "R" + letters(i) + "Z-1"));
    }
    assertThat(records.stream().map(r -> r.net() + "/" + r.vat()).distinct().count())
        .isGreaterThan(1000);

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    assertThat(m.outcomes())
        .allMatch(o ->
            o.reason() == (shortForm ? Reason.SEVERAL_INVOICES_FIT : Reason.ONLY_AMOUNT_FITS)
                && o.couldBe() == count);
  }

  @Test
  void keepsMemorySmallWhenRecordsWithDifferentAmountsAreAShortFormOfEveryInvoice() {
    keepsMemorySmallWhenEveryRecordHasItsOwnAmountsThatAgreeWithEveryInvoice(20000, true);
  }

  @Test
  void keepsMemorySmallWhenRecordsWithDifferentAmountsAndNumbersFitEveryInvoiceByAmountOnly() {
    keepsMemorySmallWhenEveryRecordHasItsOwnAmountsThatAgreeWithEveryInvoice(20000, false);
  }

  /**
   * Nets spread over Rs 20.00 and one VAT amount, so a record agrees with only about one invoice in
   * ten of a long list. Every record is a short form of every invoice and has its own net amount.
   */
  @Test
  void endsInTimeWhenTheAmountsOfEveryRecordAgreeWithOneInvoiceInTen() {
    int count = 20000;
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      invoices.add(invoice(i + 1, A, "Q" + letters(i) + "-1", cents(100000 + i % 2000), "180.00"));
      records.add(record("PV-" + (i + 1), A, "1", cents(100100 + i % 1800), "180.00"));
    }

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    // Ten invoices have each net amount, and 201 net amounts are within Rs 1.00 of a record.
    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT && o.couldBe() == 2010);
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  private static String cents(int cents) {
    return BigDecimal.valueOf(cents, 2).toPlainString();
  }

  /** The groups A, 1, B, 2 up to H, 8. A record picks some of them. */
  private static final String[] SIXTEEN = "A 1 B 2 C 3 D 4 E 5 F 6 G 7 H 8".split(" ");

  private static String pickedGroups(int picked) {
    StringBuilder number = new StringBuilder();
    for (int bit = 0; bit < SIXTEEN.length; bit++) {
      if ((picked & (1 << bit)) != 0) {
        number.append(SIXTEEN[bit]).append('-');
      }
    }
    return number.append('Z').toString();
  }

  @Test
  void matchesTwentyThousandDifferentNumbersThatAreEachAShortFormOfEveryInvoice() {
    int count = 20000;
    List<InvoiceLine> invoices = new ArrayList<>();
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      String number = "A-1-B-2-C-3-D-4-E-5-F-6-G-7-H-8-Q" + letters(i) + "-Z";
      invoices.add(invoice(i, A, number, "1000.00", "180.00"));
      records.add(record("PV-" + i, A, pickedGroups(i), "1000.00", "180.00"));
    }
    assertThat(records.stream().map(PurchaseLine::invoiceNumber).distinct().count())
        .isEqualTo(count);

    Matching m =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));

    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT && o.couldBe() == count);
    assertThat(m.outcomes())
        .allSatisfy(o ->
            assertThat(o.couldBeIds()).hasSize(20).isEqualTo(m.outcomes().get(0).couldBeIds()));
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  /** The text with some of its letters small, a different spelling for each number. */
  private static String spelled(String text, int spelling) {
    char[] characters = text.toCharArray();
    for (int i = 0, rest = spelling; i < characters.length && rest > 0; i++) {
      if (Character.isLetter(characters[i])) {
        if ((rest & 1) == 1) {
          characters[i] = Character.toLowerCase(characters[i]);
        }
        rest >>= 1;
      }
    }
    return new String(characters);
  }

  private static final String FORTY_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZABCDEFGHIJKLMN";

  /** Numbers with one letter of the forty left out and another put in somewhere. */
  private static List<String> nearTheFortyLetters(int count) {
    Set<String> numbers = new LinkedHashSet<>();
    Random random = new Random(1);
    while (numbers.size() < count) {
      int out = random.nextInt(40);
      int in = random.nextInt(40);
      String shorter = FORTY_LETTERS.substring(0, out) + FORTY_LETTERS.substring(out + 1);
      String number =
          shorter.substring(0, in) + (char) ('A' + random.nextInt(26)) + shorter.substring(in);
      if (!number.equals(FORTY_LETTERS)) {
        numbers.add(number);
      }
    }
    return List.copyOf(numbers);
  }

  private static List<PurchaseLine> sameRecordManyTimes(
      int count, String number, String net, String vat) {
    List<PurchaseLine> records = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      records.add(record("PV-" + i, A, number, net, vat));
    }
    return records;
  }

  private static Matching matchInTime(List<PurchaseLine> records, List<InvoiceLine> invoices) {
    return assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Matcher.match(records, invoices));
  }

  @Test
  void endsInTimeWhenThousandsOfNumbersShareAKeyWithTheRecordButNoneOfThemAgrees() {
    List<InvoiceLine> invoices = new ArrayList<>();
    for (String number : nearTheFortyLetters(20000)) {
      invoices.add(invoice(invoices.size() + 1, A, number, "3000.00", "540.00"));
    }
    invoices.add(invoice(20001, A, "ZZ9", "1000.00", "180.00"));

    Matching m =
        matchInTime(sameRecordManyTimes(20000, FORTY_LETTERS, "1000.00", "180.00"), invoices);

    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.ONLY_AMOUNT_FITS && o.couldBe() == 1);
    assertThat(m.unrecordedInvoiceIds()).hasSize(20000);
  }

  @Test
  void endsInTimeWhenThousandsOfNumbersShareAKeyWithTheRecordAndAllOfThemAgree() {
    List<InvoiceLine> invoices = new ArrayList<>();
    for (String number : nearTheFortyLetters(20000)) {
      invoices.add(invoice(invoices.size() + 1, A, number, "1000.00", "180.00"));
    }

    Matching m =
        matchInTime(sameRecordManyTimes(20000, FORTY_LETTERS, "1000.00", "180.00"), invoices);

    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT && o.couldBe() == 20000);
    assertThat(m.unrecordedInvoiceIds()).isEmpty();
  }

  /** About 32 numbers one slip from the record's, each written in hundreds of ways. */
  @Test
  void endsInTimeWhenTheNumbersOneSlipAwayHaveHundredsOfSpellingsAndNoneAgrees() {
    int count = 20000;
    int spellings = 2 * ((count + 63) / 64) - 1;
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int k = 0; invoices.size() < count - 1; k++) {
      String number = "" + (char) ('A' + k % 26) + (char) ('A' + k / 26) + "-ABCDEFGHIJKLMNOPQ-7";
      for (int j = 0; j < spellings && invoices.size() < count - 1; j++) {
        invoices.add(invoice(invoices.size() + 1, A, spelled(number, j), "3000.00", "540.00"));
      }
    }
    invoices.add(invoice(count, A, "QQQQQQ-7", "1000.00", "180.00"));

    Matching m =
        matchInTime(
            sameRecordManyTimes(count, "A-ABCDEFGHIJKLMNOPQ-7", "1000.00", "180.00"), invoices);

    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.ONLY_AMOUNT_FITS && o.couldBe() == 1);
  }

  @Test
  void endsInTimeWhenEveryRecordIsAShortFormWithManyRepeatedGroups() {
    int count = 20000;
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      invoices.add(invoice(i + 1, A, spelled("A1".repeat(20), i), "1000.00", "180.00"));
    }

    Matching m =
        matchInTime(sameRecordManyTimes(count, "A1".repeat(19), "5000.00", "900.00"), invoices);

    assertThat(m.outcomes())
        .allMatch(o -> o.reason() == Reason.SEVERAL_INVOICES_FIT && o.couldBe() == count);
  }
}
