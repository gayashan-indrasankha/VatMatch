package lk.vatmatch.demo.generator;

import static org.assertj.core.api.Assertions.assertThat;

import com.helger.ubl21.UBL21Marshaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import lk.vatmatch.imports.documents.DocumentUpload;
import lk.vatmatch.imports.documents.SupplierDocumentReader;
import lk.vatmatch.imports.purchases.PurchaseFile;
import lk.vatmatch.imports.purchases.PurchaseFileReader;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Q6: the made-up months, written from "Made-up months with known answers" in docs/quality.md. */
@Tag("Q6")
class SampleMonthTest {

  private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);
  private static final Path SAMPLES = Path.of("..", "docs", "samples");
  private static final String COMPANY = MonthGenerator.DEFAULT_COMPANY_TIN;

  // --- same input, same bytes ------------------------------------------------------------------

  @Test
  void givesTheSameFilesForTheSameSeedMonthAndNumberOfRecords() {
    GeneratedMonth a = MonthGenerator.generate(7, SEPTEMBER, 600, Profile.TYPICAL);
    GeneratedMonth b = MonthGenerator.generate(7, SEPTEMBER, 600, Profile.TYPICAL);

    assertThat(a.purchasesCsv()).isEqualTo(b.purchasesCsv());
    assertThat(a.documentZips()).hasSameSizeAs(b.documentZips());
    for (int i = 0; i < a.documentZips().size(); i++) {
      assertThat(a.documentZips().get(i)).isEqualTo(b.documentZips().get(i));
    }
    assertThat(a.answers()).isEqualTo(b.answers());
    assertThat(a.missingFromBooks()).isEqualTo(b.missingFromBooks());
  }

  @Test
  void givesTheSameFilesInAnotherTimeZoneAndLanguage() {
    TimeZone zone = TimeZone.getDefault();
    Locale locale = Locale.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
      Locale.setDefault(Locale.ENGLISH);
      GeneratedMonth a = MonthGenerator.generate(3, SEPTEMBER, 300, Profile.MESSY);
      byte[] csv = a.purchasesCsv();
      byte[] zip = a.documentZips().get(0);

      TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      GeneratedMonth b = MonthGenerator.generate(3, SEPTEMBER, 300, Profile.MESSY);

      assertThat(b.purchasesCsv()).isEqualTo(csv);
      assertThat(b.documentZips().get(0)).isEqualTo(zip);
    } finally {
      TimeZone.setDefault(zone);
      Locale.setDefault(locale);
    }
  }

  @Test
  void givesOtherFilesForAnotherSeedMonthOrNumberOfRecords() {
    byte[] base = MonthGenerator.generate(7, SEPTEMBER, 300, Profile.TYPICAL).purchasesCsv();

    assertThat(MonthGenerator.generate(8, SEPTEMBER, 300, Profile.TYPICAL).purchasesCsv())
        .isNotEqualTo(base);
    assertThat(
            MonthGenerator.generate(7, YearMonth.of(2026, 10), 300, Profile.TYPICAL).purchasesCsv())
        .isNotEqualTo(base);
    assertThat(MonthGenerator.generate(7, SEPTEMBER, 301, Profile.TYPICAL).purchasesCsv())
        .isNotEqualTo(base);
  }

  // --- suppliers ------------------------------------------------------------------------------

  @Test
  void neverUsesATinFromTheSamplesForASupplier() throws IOException {
    Set<String> inSamples = tinsInSamples();
    assertThat(inSamples).contains("999100001", "999100002");

    for (Profile profile : Profile.values()) {
      GeneratedMonth month = MonthGenerator.generate(11, SEPTEMBER, 500, profile);
      assertThat(month.suppliers()).hasSize(40);
      Set<String> tins = new HashSet<>();
      for (GeneratedSupplier s : month.suppliers()) {
        assertThat(s.tin()).matches("[0-9]{9}").isNotIn(inSamples);
        // The samples live in 999..., and the generator stays out of that whole range, so that no
        // seed can ever hit one of them by chance.
        assertThat(s.tin()).as("TIN of %s", s.name()).doesNotStartWith("999");
        assertThat(tins.add(s.tin())).as("TIN %s is used twice", s.tin()).isTrue();
        assertThat(s.name()).isNotBlank().doesNotContain("Sample");
      }
      for (GeneratedRecord r : month.records()) {
        assertThat(r.supplierTin()).isNotIn(inSamples);
      }
      for (GeneratedDocument d : month.documents()) {
        assertThat(d.supplierTin()).isNotIn(inSamples);
      }
    }
  }

  private static Set<String> tinsInSamples() throws IOException {
    Set<String> tins = new HashSet<>();
    for (String line :
        Files.readAllLines(SAMPLES.resolve("purchases.csv")).stream().skip(1).toList()) {
      tins.add(line.split(",")[1]);
    }
    Pattern company = Pattern.compile("<cbc:CompanyID>([0-9]{9})</cbc:CompanyID>");
    for (String file : List.of("invoice.xml", "credit-note.xml")) {
      Matcher m = company.matcher(Files.readString(SAMPLES.resolve(file)));
      while (m.find()) {
        tins.add(m.group(1));
      }
    }
    try (var zip =
        new ZipInputStream(Files.newInputStream(SAMPLES.resolve("supplier-documents.zip")))) {
      while (zip.getNextEntry() != null) {
        Matcher m = company.matcher(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        while (m.find()) {
          tins.add(m.group(1));
        }
      }
    }
    return tins;
  }

  // --- the rates ------------------------------------------------------------------------------

  @Test
  void everyCaseAppearsAtItsRateWithinWhatChanceAllows() {
    int records = 20_000;
    for (Profile profile : Profile.values()) {
      GeneratedMonth month = MonthGenerator.generate(21, SEPTEMBER, records, profile);
      assertThat(month.records()).hasSize(records);
      Map<CaseKind, Integer> seen = new HashMap<>();
      for (RecordAnswer a : month.answers()) {
        seen.merge(a.kind(), 1, Integer::sum);
      }
      for (CaseKind kind : CaseKind.values()) {
        double p = profile.percent(kind) / 100;
        double expected = records * p;
        // Five standard deviations of a coin that falls p of the time. A pair that was entered
        // twice counts as two, so its spread is about twice as wide.
        double sigma = Math.sqrt(records * p * (1 - p)) * (kind == CaseKind.ENTERED_TWICE ? 2 : 1);
        assertThat((double) seen.getOrDefault(kind, 0))
            .as("%s in a %s month", kind, profile)
            .isBetween(expected - 5 * sigma - 1, expected + 5 * sigma + 1);
      }
    }
  }

  @Test
  void theRatesOfTheTableAddUpToOneHundredPercent() {
    for (Profile profile : Profile.values()) {
      double sum = 0;
      for (CaseKind kind : CaseKind.values()) {
        sum += profile.percent(kind);
      }
      assertThat(sum)
          .as(profile.name())
          .isCloseTo(100.0, org.assertj.core.data.Offset.offset(1e-9));
    }
  }

  @Test
  void everyMessProfileHasCasesThatTheRulesCannotSolve() {
    for (Profile profile : Profile.values()) {
      GeneratedMonth month = MonthGenerator.generate(5, SEPTEMBER, 5_000, profile);
      long hard =
          month.answers().stream().filter(a -> a.kind() == CaseKind.TWO_SLIPS_OR_UNRELATED).count();
      assertThat(hard).as(profile.name()).isGreaterThanOrEqualTo(10);
      assertThat(month.answers().stream().filter(a -> a.kind() == CaseKind.WRONG_SUPPLIER).count())
          .isPositive();
    }
  }

  // --- the noise on top -----------------------------------------------------------------------

  @Test
  void oneRecordInFiveIsOffByUpToSixtyCents() {
    GeneratedMonth month = MonthGenerator.generate(31, SEPTEMBER, 20_000, Profile.TYPICAL);
    Map<String, GeneratedDocument> invoices = invoicesByKey(month);
    int counted = 0;
    int off = 0;
    for (int i = 0; i < month.records().size(); i++) {
      RecordAnswer a = month.answers().get(i);
      if (a.kind() == CaseKind.WRONG_AMOUNT || a.kind() == CaseKind.NOT_REPORTED) {
        continue;
      }
      GeneratedRecord r = month.records().get(i);
      GeneratedDocument d = invoices.get(a.supplierTin() + "|" + a.invoiceNumber());
      double net = Math.abs(r.net().subtract(d.net()).doubleValue());
      double vat = Math.abs(r.vat().subtract(d.vat()).doubleValue());
      assertThat(net).isLessThanOrEqualTo(0.60);
      assertThat(vat).isLessThanOrEqualTo(0.60);
      counted++;
      if (net > 0 || vat > 0) {
        off++;
      }
    }
    assertThat((double) off / counted).isBetween(0.18, 0.22);
  }

  @Test
  void threePercentOfSupplierInvoicesAreMissingFromTheBooks() {
    GeneratedMonth month = MonthGenerator.generate(41, SEPTEMBER, 20_000, Profile.TYPICAL);
    long invoices = month.documents().stream().filter(d -> !d.creditNote()).count();
    assertThat((double) month.missingFromBooks().size() / invoices).isBetween(0.024, 0.036);

    Set<String> aboutARecord = new HashSet<>();
    for (RecordAnswer a : month.answers()) {
      aboutARecord.add(a.supplierTin() + "|" + a.invoiceNumber());
    }
    for (InvoiceKey key : month.missingFromBooks()) {
      assertThat(aboutARecord).doesNotContain(key.supplierTin() + "|" + key.number());
      assertThat(invoicesByKey(month)).containsKey(key.supplierTin() + "|" + key.number());
    }
  }

  @Test
  void aboutAThirdOfASuppliersInvoicesShareTheirAmountsWithAnotherOne() {
    GeneratedMonth month = MonthGenerator.generate(51, SEPTEMBER, 20_000, Profile.TYPICAL);
    Map<String, Integer> count = new HashMap<>();
    List<GeneratedDocument> invoices =
        month.documents().stream().filter(d -> !d.creditNote()).toList();
    for (GeneratedDocument d : invoices) {
      count.merge(d.supplierTin() + "|" + d.net() + "|" + d.vat(), 1, Integer::sum);
    }
    long sharing =
        invoices.stream()
            .filter(d -> count.get(d.supplierTin() + "|" + d.net() + "|" + d.vat()) > 1)
            .count();
    assertThat((double) sharing / invoices.size()).isBetween(0.28, 0.40);
  }

  @Test
  void branchesReuseTheSameLastDigitsAndSomeSuppliersUseIdenticalNumbers() {
    GeneratedMonth month = MonthGenerator.generate(61, SEPTEMBER, 5_000, Profile.TYPICAL);
    Map<String, Set<String>> branchesOfADigitGroup = new HashMap<>();
    Map<String, Set<String>> suppliersOfANumber = new HashMap<>();
    for (GeneratedDocument d : month.documents()) {
      if (d.creditNote()) {
        continue;
      }
      String[] groups = d.number().split("_");
      branchesOfADigitGroup
          .computeIfAbsent(d.supplierTin() + "|" + groups[2], k -> new HashSet<>())
          .add(groups[1]);
      suppliersOfANumber.computeIfAbsent(d.number(), k -> new HashSet<>()).add(d.supplierTin());
    }
    assertThat(branchesOfADigitGroup.values()).anyMatch(branches -> branches.size() > 1);
    long shared = suppliersOfANumber.values().stream().filter(s -> s.size() > 1).count();
    assertThat(shared).isPositive();
    // "Some pairs", not all suppliers.
    assertThat(suppliersOfANumber.values().stream().filter(s -> s.size() > 2).count()).isZero();
  }

  // --- the right answers are what the records say ---------------------------------------------

  @Test
  void everyRecordHasOneAnswerThatMatchesHowItWasMade() {
    for (Profile profile : Profile.values()) {
      GeneratedMonth month = MonthGenerator.generate(71, SEPTEMBER, 3_000, profile);
      Map<String, GeneratedDocument> invoices = invoicesByKey(month);
      Map<String, GeneratedDocument> credits = new HashMap<>();
      for (GeneratedDocument d : month.documents()) {
        if (d.creditNote()) {
          credits.put(d.supplierTin() + "|" + d.creditedNumber(), d);
        }
      }
      Map<String, RecordAnswer> byRef = new HashMap<>();
      month.answers().forEach(a -> byRef.put(a.recordRef(), a));
      assertThat(byRef).hasSameSizeAs(month.records());

      for (int i = 0; i < month.records().size(); i++) {
        GeneratedRecord r = month.records().get(i);
        RecordAnswer a = month.answers().get(i);
        assertThat(a.recordRef()).isEqualTo(r.recordRef());
        assertThat(a.answer()).isEqualTo(a.kind().answer());
        if (a.kind() == CaseKind.NOT_REPORTED) {
          assertThat(a.invoiceNumber()).isNull();
          continue;
        }
        GeneratedDocument d = invoices.get(a.supplierTin() + "|" + a.invoiceNumber());
        assertThat(d).as("invoice of %s", a).isNotNull();
        if (a.kind() == CaseKind.WRONG_SUPPLIER) {
          assertThat(r.supplierTin()).isNotEqualTo(d.supplierTin());
        } else {
          assertThat(r.supplierTin()).isEqualTo(d.supplierTin());
        }
        switch (a.kind()) {
          case SAME_NUMBER, ENTERED_TWICE -> assertThat(within(r, d, 1.0)).isTrue();
          case WRITTEN_DIFFERENTLY -> {
            assertThat(tidy(r.invoiceNumber())).isEqualTo(tidy(d.number()));
            assertThat(within(r, d, 1.0)).isTrue();
          }
          case SHORTENED -> {
            List<String> short_ = tidy(r.invoiceNumber());
            List<String> full = tidy(d.number());
            assertThat(short_.get(short_.size() - 1)).isEqualTo(full.get(full.size() - 1));
            assertThat(short_.size()).isLessThan(full.size());
            assertThat(within(r, d, 1.0)).isTrue();
          }
          case ONE_SLIP -> {
            assertThat(within(r, d, 1.0)).isTrue();
            assertThat(slipsInLastGroup(r.invoiceNumber(), d.number())).isEqualTo(1);
          }
          case TWO_SLIPS_OR_UNRELATED -> {
            assertThat(within(r, d, 1.0)).isTrue();
            assertThat(isOneSlipOrCloser(r.invoiceNumber(), d.number())).isFalse();
          }
          case WRONG_AMOUNT -> assertThat(within(r, d, 1.0)).isFalse();
          case CREDIT_NOTE_NOT_DEDUCTED -> {
            GeneratedDocument credit = credits.get(d.supplierTin() + "|" + d.number());
            assertThat(credit).isNotNull();
            assertThat(d.net().subtract(credit.net()).doubleValue()).isPositive();
            assertThat(within(r, d, 1.0)).isTrue();
            // The invoice minus its credit note is far from the record, so the amount differs.
            assertThat(r.net().subtract(d.net().subtract(credit.net())).doubleValue())
                .isGreaterThan(5);
          }
          case WRONG_SUPPLIER -> assertThat(within(r, d, 1.0)).isTrue();
          default -> throw new AssertionError(a.kind());
        }
        if (a.kind() == CaseKind.ENTERED_TWICE) {
          RecordAnswer partner = byRef.get(a.partnerRef());
          assertThat(partner.partnerRef()).isEqualTo(a.recordRef());
          assertThat(partner.invoiceNumber()).isEqualTo(a.invoiceNumber());
        } else {
          assertThat(a.partnerRef()).isNull();
        }
      }
    }
  }

  @Test
  void recordReferencesAreUniqueAndInDateOrder() {
    GeneratedMonth month = MonthGenerator.generate(81, SEPTEMBER, 2_000, Profile.MESSY);
    Set<String> refs = new HashSet<>();
    var last = SEPTEMBER.atDay(1);
    for (GeneratedRecord r : month.records()) {
      assertThat(refs.add(r.recordRef())).isTrue();
      assertThat(r.recordRef()).hasSizeLessThanOrEqualTo(40);
      assertThat(r.invoiceDate()).isBetween(SEPTEMBER.atDay(1), SEPTEMBER.atEndOfMonth());
      assertThat(r.invoiceDate()).isAfterOrEqualTo(last);
      last = r.invoiceDate();
    }
  }

  // --- the real readers and the official schema -----------------------------------------------

  @Test
  void aFullMonthOfFiveThousandRecordsPassesTheRealReaders() throws IOException {
    GeneratedMonth month = MonthGenerator.generate(91, SEPTEMBER, 5_000, Profile.CLEAN);

    PurchaseFile file =
        new PurchaseFileReader().read(new ByteArrayInputStream(month.purchasesCsv()));
    assertThat(file.problems()).isEmpty();
    assertThat(file.rows()).hasSize(5_000);
    for (int i = 0; i < 5_000; i++) {
      var row = file.rows().get(i);
      GeneratedRecord record = month.records().get(i);
      assertThat(row.recordRef()).isEqualTo(record.recordRef());
      assertThat(row.supplierTin()).isEqualTo(record.supplierTin());
      assertThat(row.supplierName()).isEqualTo(record.supplierName());
      assertThat(row.invoiceNumber()).isEqualTo(record.invoiceNumber());
      assertThat(row.invoiceDate()).isEqualTo(record.invoiceDate());
      assertThat(row.net()).isEqualByComparingTo(record.net());
      assertThat(row.vat()).isEqualByComparingTo(record.vat());
    }

    int documents = 0;
    for (byte[] zip : month.documentZips()) {
      assertThat(zip.length).isLessThan(20 * 1024 * 1024);
      DocumentUpload upload =
          new SupplierDocumentReader().read(new ByteArrayInputStream(zip), "month.zip", COMPANY);
      assertThat(upload.problems()).isEmpty();
      documents += upload.documents().size();
    }
    assertThat(documents).isEqualTo(month.documents().size());
  }

  @Test
  void everyDocumentAndEveryRowSaysWhatTheGeneratorKnows() throws IOException {
    GeneratedMonth month = MonthGenerator.generate(92, SEPTEMBER, 800, Profile.VERY_MESSY);
    Map<String, GeneratedDocument> expected = new HashMap<>();
    for (GeneratedDocument d : month.documents()) {
      expected.put(d.fileName(), d);
    }
    int seen = 0;
    for (byte[] zip : month.documentZips()) {
      var upload =
          new SupplierDocumentReader().read(new ByteArrayInputStream(zip), "m.zip", COMPANY);
      assertThat(upload.problems()).isEmpty();
      for (var read : upload.documents()) {
        GeneratedDocument d = expected.get(read.fileName());
        assertThat(read.number()).isEqualTo(d.number());
        assertThat(read.supplierTin()).isEqualTo(d.supplierTin());
        assertThat(read.supplierName()).isEqualTo(d.supplierName());
        assertThat(read.issueDate()).isEqualTo(d.issueDate());
        assertThat(read.net()).isEqualByComparingTo(d.net());
        assertThat(read.vat()).isEqualByComparingTo(d.vat());
        assertThat(read.creditedInvoiceNumber()).isEqualTo(d.creditedNumber());
        assertThat(read.type().name()).isEqualTo(d.creditNote() ? "CREDIT_NOTE" : "INVOICE");
        seen++;
      }
    }
    assertThat(seen).isEqualTo(expected.size());
  }

  @Test
  void everyXmlFilePassesTheOfficialUbl21Schema() throws Exception {
    Schema invoice = UBL21Marshaller.invoice().getSchema();
    Schema creditNote = UBL21Marshaller.creditNote().getSchema();
    int checked = 0;
    int credits = 0;
    for (Profile profile : Profile.values()) {
      GeneratedMonth month = MonthGenerator.generate(101, SEPTEMBER, 400, profile);
      for (GeneratedDocument d : month.documents()) {
        Schema schema = d.creditNote() ? creditNote : invoice;
        try (InputStream in = new ByteArrayInputStream(month.xml(d))) {
          schema.newValidator().validate(new StreamSource(in));
        } catch (org.xml.sax.SAXException e) {
          throw new AssertionError(d.fileName() + ": " + e.getMessage(), e);
        }
        checked++;
        credits += d.creditNote() ? 1 : 0;
      }
    }
    assertThat(checked).isGreaterThan(1_000);
    assertThat(credits).isPositive();
  }

  @Test
  void theZipsAreRealZipsWithOneFilePerDocument() throws IOException {
    GeneratedMonth month = MonthGenerator.generate(111, SEPTEMBER, 300, Profile.TYPICAL);
    List<String> names = new ArrayList<>();
    for (byte[] zip : month.documentZips()) {
      try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
        ZipEntry entry;
        while ((entry = in.getNextEntry()) != null) {
          names.add(entry.getName());
          assertThat(in.readAllBytes()).isNotEmpty();
        }
      }
    }
    assertThat(names)
        .containsExactlyElementsOf(
            month.documents().stream().map(GeneratedDocument::fileName).toList());
  }

  // --- the matching package ------------------------------------------------------------------

  @Test
  void theGeneratorUsesNothingButTheJdk() {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("lk.vatmatch.demo.generator");
    assertThat(classes).isNotEmpty();
    List<String> outside = new ArrayList<>();
    classes.forEach(c ->
        c.getDirectDependenciesFromSelf()
            .forEach(dep -> {
              String target = dep.getTargetClass().getPackageName();
              if (!target.startsWith("java.") && !target.equals("lk.vatmatch.demo.generator")) {
                outside.add(c.getSimpleName() + " uses " + dep.getTargetClass().getName());
              }
            }));
    assertThat(outside).isEmpty();
  }

  // --- helpers that do not share code with the generator ---------------------------------------

  private static Map<String, GeneratedDocument> invoicesByKey(GeneratedMonth month) {
    Map<String, GeneratedDocument> map = new HashMap<>();
    for (GeneratedDocument d : month.documents()) {
      if (!d.creditNote()) {
        map.put(d.supplierTin() + "|" + d.number(), d);
      }
    }
    return map;
  }

  private static boolean within(GeneratedRecord r, GeneratedDocument d, double rupees) {
    return r.net().subtract(d.net()).abs().doubleValue() <= rupees
        && r.vat().subtract(d.vat()).abs().doubleValue() <= rupees;
  }

  /** Groups of letters and of digits, in capitals, without zeros at the start of a digit group. */
  private static List<String> tidy(String number) {
    List<String> groups = new ArrayList<>();
    Matcher m = Pattern.compile("[A-Za-z]+|[0-9]+").matcher(number);
    while (m.find()) {
      String g = m.group().toUpperCase(Locale.ROOT);
      if (Character.isDigit(g.charAt(0))) {
        g = g.replaceFirst("^0+(?=.)", "");
      }
      groups.add(g);
    }
    return groups;
  }

  private static int slipsInLastGroup(String record, String invoice) {
    List<String> a = tidy(record);
    List<String> b = tidy(invoice);
    assertThat(a).hasSameSizeAs(b);
    assertThat(a.subList(0, a.size() - 1)).isEqualTo(b.subList(0, b.size() - 1));
    return osa(a.get(a.size() - 1), b.get(b.size() - 1));
  }

  private static boolean isOneSlipOrCloser(String record, String invoice) {
    List<String> a = tidy(record);
    List<String> b = tidy(invoice);
    if (a.size() != b.size()) {
      return false;
    }
    int slips = 0;
    for (int i = 0; i < a.size(); i++) {
      slips += osa(a.get(i), b.get(i));
    }
    return slips <= 1;
  }

  private static int osa(String a, String b) {
    int[][] d = new int[a.length() + 1][b.length() + 1];
    for (int i = 0; i <= a.length(); i++) {
      for (int j = 0; j <= b.length(); j++) {
        if (i == 0 || j == 0) {
          d[i][j] = i + j;
          continue;
        }
        int sub = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        d[i][j] = Math.min(Math.min(d[i - 1][j], d[i][j - 1]) + 1, d[i - 1][j - 1] + sub);
        if (i > 1
            && j > 1
            && a.charAt(i - 1) == b.charAt(j - 2)
            && a.charAt(i - 2) == b.charAt(j - 1)) {
          d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
        }
      }
    }
    return d[a.length()][b.length()];
  }
}
