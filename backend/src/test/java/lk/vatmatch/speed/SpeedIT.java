package lk.vatmatch.speed;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.demo.generator.GeneratedDocument;
import lk.vatmatch.demo.generator.GeneratedMonth;
import lk.vatmatch.demo.generator.GeneratedRecord;
import lk.vatmatch.demo.generator.MonthGenerator;
import lk.vatmatch.demo.generator.Profile;
import lk.vatmatch.demo.generator.RecordAnswer;
import lk.vatmatch.demo.generator.RightAnswer;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.MatchOutcome;
import lk.vatmatch.matching.Matcher;
import lk.vatmatch.matching.Matching;
import lk.vatmatch.matching.PurchaseLine;
import lk.vatmatch.matching.Reason;
import lk.vatmatch.matching.Result;
import lk.vatmatch.support.ApiClient;
import lk.vatmatch.support.MatchedMonth;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Q3, the speed on the development PC (docs/quality.md#speed-q3). It runs only with {@code mvnw
 * verify -Pspeed}, by hand, with nothing else running. Each measurement runs twice to warm up and
 * then five times. After the timed runs, the answers are checked, so a fast wrong answer fails and
 * the checks add no time: the generated months are compared with the right answers of the
 * generator, the one-supplier cases with the reasons that MatcherSpeedTest expects, and the import
 * with exact counts for the seed. The test never checks a target: a miss is a number in the report
 * and not a failure.
 */
@Tag("Q3")
@EnabledIfSystemProperty(named = "vatmatch.speed", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
class SpeedIT extends DatabaseTestBase {

  private static final int WARM_UP = 2;
  private static final int RUNS = 5;
  private static final long SEED = 31001;
  // About 5,200 records give more than 5,000 supplier files, and the zip takes the first 5,000.
  private static final int IMPORT_RECORDS = 5200;
  private static final YearMonth MONTH = YearMonth.of(2027, 1);

  /** One finished measurement, in milliseconds. */
  record Measured(String what, String detail, List<Double> runs, String target) {
    double median() {
      List<Double> sorted = new ArrayList<>(runs);
      Collections.sort(sorted);
      return sorted.get(sorted.size() / 2);
    }

    double fastest() {
      return Collections.min(runs);
    }

    double slowest() {
      return Collections.max(runs);
    }
  }

  private static final List<Measured> RESULTS = new ArrayList<>();
  private static final List<String> NOTES = new ArrayList<>();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;

  // ---- matching alone ----

  @Test
  @org.junit.jupiter.api.Order(1)
  void measuresMatchingAloneOnGeneratedMonths() {
    for (int size : new int[] {1000, 5000, 10000, 20000}) {
      GeneratedMonth month = MonthGenerator.generate(SEED, MONTH, size, Profile.TYPICAL);
      List<PurchaseLine> records = records(month);
      List<InvoiceLine> invoices = invoices(month);
      var timed = measure(() -> Matcher.match(records, invoices));
      var runs = timed.runs();
      assertRightAnswers(month, records, invoices, timed.last());
      RESULTS.add(
          new Measured(
              "Matching alone",
              "%d records, %d invoices, typical profile, seed %d"
                  .formatted(records.size(), invoices.size(), SEED),
              runs,
              size == 5000 ? "under 1000 ms" : "no sudden jump"));
    }
  }

  @Test
  @org.junit.jupiter.api.Order(2)
  void measuresMatchingAloneForOneSupplierWithOneAmount() {
    int count = 5000;
    String tin = "999100001";
    List<InvoiceLine> invoices = new ArrayList<>();
    for (int i = 1; i <= count; i++) {
      invoices.add(
          new InvoiceLine(
              i,
              tin,
              "INV-" + i,
              new java.math.BigDecimal("1000.00"),
              new java.math.BigDecimal("180.00"),
              new java.math.BigDecimal("1000.00"),
              new java.math.BigDecimal("180.00"),
              false));
    }
    // The cases of MatcherSpeedTest: equal numbers, and three ways in which every record could be
    // every invoice. "ZZZ " fits no number, "INW-" is one changed letter from every number, and
    // "INV-" with wrong amounts names exactly one invoice but no amount fits.
    record Case(String prefix, String net, String vat, String detail, Reason reason) {}
    for (Case c :
        List.of(
            new Case(
                "INV-", "1000.00", "180.00", "numbers equal to the invoices", Reason.SAME_NUMBER),
            new Case(
                "ZZZ ",
                "1000.00",
                "180.00",
                "numbers that fit no invoice",
                Reason.ONLY_AMOUNT_FITS),
            new Case(
                "INW-",
                "1000.00",
                "180.00",
                "numbers one changed letter from every invoice",
                Reason.SEVERAL_INVOICES_FIT),
            new Case(
                "INV-",
                "1500.00",
                "270.00",
                "equal numbers, no amount fits",
                Reason.AMOUNTS_DIFFER))) {
      List<PurchaseLine> records = new ArrayList<>();
      for (int i = 1; i <= count; i++) {
        records.add(
            new PurchaseLine(
                i,
                "PV-" + i,
                tin,
                c.prefix() + i,
                java.time.LocalDate.parse("2027-01-05"),
                new java.math.BigDecimal(c.net()),
                new java.math.BigDecimal(c.vat())));
      }
      var timed = measure(() -> Matcher.match(records, invoices));
      Matching m = timed.last();
      assertThat(m.outcomes()).hasSize(count);
      assertThat(m.outcomes()).allMatch(o -> o.reason() == c.reason());
      if (c.reason() == Reason.ONLY_AMOUNT_FITS) {
        assertThat(m.outcomes()).allMatch(o -> o.couldBe() == count && o.couldBeIds().size() == 20);
      }
      if (c.reason() == Reason.SAME_NUMBER) {
        assertThat(m.unrecordedInvoiceIds()).isEmpty();
      }
      RESULTS.add(
          new Measured(
              "Matching alone",
              "5000 records of one supplier, one amount, " + c.detail(),
              timed.runs(),
              "under 1000 ms"));
    }
  }

  // ---- through the API ----

  @Test
  @org.junit.jupiter.api.Order(3)
  void measuresTheSupplierZipOf5000AndTheApprovalThroughTheApi() throws Exception {
    ApiClient api = new ApiClient(port, json);
    var preparer = api.signIn("preparer", PREPARER_PASSWORD);
    var approver = api.signIn("approver", APPROVER_PASSWORD);

    GeneratedMonth month = MonthGenerator.generate(SEED, MONTH, IMPORT_RECORDS, Profile.TYPICAL);
    byte[] csv = month.purchasesCsv();
    assertThat(month.documents().size()).as("files of the generated month").isGreaterThan(5000);
    List<GeneratedDocument> first = month.documents().subList(0, 5000);
    byte[] zip = zipOf(month, first);
    NOTES.add(
        "The zip holds the first %d of the %d files of the generated month, %d KB."
            .formatted(first.size(), month.documents().size(), zip.length / 1024));

    List<Double> importRuns = new ArrayList<>();
    List<Double> approveAfterImportRuns = new ArrayList<>();
    int[] approvedAfterImport = new int[1];
    for (int i = 0; i < WARM_UP + RUNS; i++) {
      MatchedMonth.empty(jdbc);
      jdbc.update("UPDATE company SET current_run = 0");
      var purchases =
          api.upload(preparer, "/api/months/" + MONTH + "/purchases", "purchases.csv", csv);
      assertThat(purchases.status()).as(purchases.body().toString()).isEqualTo(201);

      long t0 = System.nanoTime();
      var documents = api.upload(preparer, "/api/supplier-documents", "documents.zip", zip);
      double ms = (System.nanoTime() - t0) / 1e6;
      assertThat(documents.status()).as(documents.body().toString()).isEqualTo(201);
      // Exact for seed 31001 and 5,200 records. The generator and the matcher have no randomness,
      // so a different count means that one of them changed or that the import lost something.
      assertThat(resultCounts()).isEqualTo(EXPECTED_RESULTS);
      assertThat(count("supplier_invoice")).isEqualTo(EXPECTED_INVOICES);
      assertThat(count("credit_note")).isEqualTo(EXPECTED_CREDIT_NOTES);
      assertThat(count("purchase")).isEqualTo(IMPORT_RECORDS);

      JsonNode list = api.get(approver, "/api/months/2027-01/record-ids").body();
      List<Long> ids = new ArrayList<>();
      list.path("recordIds").forEach(n -> ids.add(n.asLong()));
      assertThat(ids).isNotEmpty();
      long a0 = System.nanoTime();
      var approved = api.approve(approver, UUID.randomUUID(), list.path("run").asInt(), ids);
      double approveMs = (System.nanoTime() - a0) / 1e6;
      assertThat(approved.status()).as(approved.body().toString()).isEqualTo(201);
      assertThat(approved.body().path("records").asInt()).isEqualTo(ids.size());
      approvedAfterImport[0] = ids.size();

      if (i >= WARM_UP) {
        importRuns.add(ms);
        approveAfterImportRuns.add(approveMs);
      }
    }
    RESULTS.add(
        new Measured(
            "Import and match supplier files through the API",
            "one zip of %d files, %d purchase records already uploaded"
                .formatted(first.size(), IMPORT_RECORDS),
            importRuns,
            "under 15000 ms"));
    RESULTS.add(
        new Measured(
            "Approve through the API (extra, not a target)",
            "%d matched records of the real import above".formatted(approvedAfterImport[0]),
            approveAfterImportRuns,
            "none"));

    // The target case: exactly 5,000 matched records.
    List<Double> approveRuns = new ArrayList<>();
    for (int i = 0; i < WARM_UP + RUNS; i++) {
      MatchedMonth.empty(jdbc);
      MatchedMonth.seed(jdbc, 5000);
      JsonNode list = api.get(approver, "/api/months/2027-01/record-ids").body();
      List<Long> ids = new ArrayList<>();
      list.path("recordIds").forEach(n -> ids.add(n.asLong()));
      assertThat(ids).hasSize(5000);
      long a0 = System.nanoTime();
      var approved = api.approve(approver, UUID.randomUUID(), list.path("run").asInt(), ids);
      double ms = (System.nanoTime() - a0) / 1e6;
      assertThat(approved.status()).as(approved.body().toString()).isEqualTo(201);
      assertThat(approved.body().path("records").asInt()).isEqualTo(5000);
      assertThat(count("approval_item")).isEqualTo(5000);
      if (i >= WARM_UP) {
        approveRuns.add(ms);
      }
    }
    RESULTS.add(
        new Measured(
            "Approve through the API",
            "5000 matched records, one request",
            approveRuns,
            "under 2000 ms"));
  }

  // ---- helpers ----

  /** What the import of seed 31001 with 5,200 records must leave in the tables. */
  private static final Map<String, Long> EXPECTED_RESULTS =
      Map.of(
          "AMOUNT_DIFFERS", 213L,
          "MATCHED", 4420L,
          "NOT_REPORTED", 337L,
          "POSSIBLE_DUPLICATE", 21L,
          "UNCLEAR", 209L);

  private static final long EXPECTED_INVOICES = 4952;
  private static final long EXPECTED_CREDIT_NOTES = 48;

  private Map<String, Long> resultCounts() {
    Map<String, Long> counts = new java.util.TreeMap<>();
    jdbc.query(
        "SELECT result, count(*) AS n FROM match_result GROUP BY result",
        rs -> {
          counts.put(rs.getString("result"), rs.getLong("n"));
        });
    return counts;
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  /** The five measured times in milliseconds, and the answer of the last run. */
  record Timed<T>(List<Double> runs, T last) {}

  /** Two runs to warm up, then five measured runs. The answer is not looked at while timing. */
  private static <T> Timed<T> measure(Callable<T> work) {
    try {
      T last = null;
      for (int i = 0; i < WARM_UP; i++) {
        last = work.call();
      }
      List<Double> runs = new ArrayList<>();
      for (int i = 0; i < RUNS; i++) {
        long t0 = System.nanoTime();
        last = work.call();
        runs.add((System.nanoTime() - t0) / 1e6);
      }
      return new Timed<>(runs, last);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Compares the matcher with the right answers of the generator. A matcher that said "nothing
   * found" for everything has no recall, and one that matched wildly has wrong matches.
   */
  private static void assertRightAnswers(
      GeneratedMonth month, List<PurchaseLine> records, List<InvoiceLine> invoices, Matching m) {
    Map<Long, InvoiceLine> invoiceById = new HashMap<>();
    invoices.forEach(i -> invoiceById.put(i.id(), i));
    assertThat(m.outcomes()).hasSize(records.size());
    int shouldMatch = 0;
    int matchedRight = 0;
    int matchedWrong = 0;
    for (MatchOutcome o : m.outcomes()) {
      RecordAnswer answer = month.answers().get((int) o.purchaseId() - 1);
      boolean matched = o.result() == Result.MATCHED;
      InvoiceLine invoice = matched ? invoiceById.get(o.invoiceId()) : null;
      boolean named =
          invoice != null
              && invoice.supplierTin().equals(answer.supplierTin())
              && invoice.number().equals(answer.invoiceNumber());
      if (answer.answer() == RightAnswer.MATCH) {
        shouldMatch++;
        if (matched && named) {
          matchedRight++;
        }
      }
      if (matched && !named && answer.answer() != RightAnswer.ONE_MATCH_ONE_DUPLICATE) {
        matchedWrong++;
      }
    }
    // The evaluation of docs/benchmarks/matching.md has 98% recall and 0.006% wrong matches.
    assertThat(shouldMatch).isGreaterThan(records.size() / 3);
    assertThat(matchedRight)
        .as("right matches of %d".formatted(shouldMatch))
        .isGreaterThanOrEqualTo((int) (shouldMatch * 0.95));
    assertThat(matchedWrong).as("wrong matches").isLessThanOrEqualTo(records.size() / 200);
  }

  /** Records in file order with the ids 1, 2, 3 and so on. */
  private static List<PurchaseLine> records(GeneratedMonth month) {
    List<PurchaseLine> lines = new ArrayList<>();
    for (GeneratedRecord r : month.records()) {
      lines.add(
          new PurchaseLine(
              lines.size() + 1L,
              r.recordRef(),
              r.supplierTin(),
              r.invoiceNumber(),
              r.invoiceDate(),
              r.net(),
              r.vat()));
    }
    return lines;
  }

  /** Invoices only. Credit notes are left out, because they change no timing that matters here. */
  private static List<InvoiceLine> invoices(GeneratedMonth month) {
    List<InvoiceLine> lines = new ArrayList<>();
    for (GeneratedDocument d : month.documents()) {
      if (!d.creditNote()) {
        lines.add(
            new InvoiceLine(
                lines.size() + 1L,
                d.supplierTin(),
                d.number(),
                d.net(),
                d.vat(),
                d.net(),
                d.vat(),
                false));
      }
    }
    return lines;
  }

  private static byte[] zipOf(GeneratedMonth month, List<GeneratedDocument> documents)
      throws IOException {
    var bytes = new ByteArrayOutputStream();
    try (var out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
      for (GeneratedDocument d : documents) {
        out.putNextEntry(new ZipEntry(d.fileName()));
        out.write(month.xml(d));
        out.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  // ---- the report ----

  @AfterAll
  static void writeTheReport() throws Exception {
    if (RESULTS.isEmpty()) {
      return;
    }
    StringBuilder md = new StringBuilder();
    md.append("| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |\n");
    md.append("|---|---|---|---|---|---|---|\n");
    for (Measured m : RESULTS) {
      md.append(
          "| %s | %s | %.0f | %.0f | %.0f | %s | %s |\n"
              .formatted(
                  m.what(), m.detail(), m.median(), m.fastest(), m.slowest(), m.target(), met(m)));
    }
    md.append("\nAll five measured runs, in milliseconds, in order: ");
    for (Measured m : RESULTS) {
      md.append("\n- ").append(m.detail()).append(": ");
      md.append(String.join(", ", m.runs().stream().map(r -> "%.0f".formatted(r)).toList()));
    }
    md.append("\n\n");
    NOTES.forEach(n -> md.append(n).append("\n"));
    String text = md.toString();
    System.out.println(text);
    Path out = Path.of(System.getProperty("vatmatch.speed.out", "target/speed-result.md"));
    Files.createDirectories(out.toAbsolutePath().getParent());
    Files.writeString(out, text);
    String version = POSTGRES.createConnection("").getMetaData().getDatabaseProductVersion();
    Files.writeString(out.resolveSibling("speed-postgres.txt"), version);
  }

  private static String met(Measured m) {
    if (m.target().startsWith("under ")) {
      double limit = Double.parseDouble(m.target().replaceAll("[^0-9]", ""));
      return m.median() < limit ? "yes" : "NO";
    }
    return "see text";
  }
}
