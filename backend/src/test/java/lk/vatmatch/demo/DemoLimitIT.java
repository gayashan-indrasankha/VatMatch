package lk.vatmatch.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.support.ApiClient;
import lk.vatmatch.support.ApiClient.Answer;
import lk.vatmatch.support.ApiClient.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * T21: the public demo holds at most so many records and documents, and an upload that would go
 * above is refused as a whole, by the import itself, with a plain sentence. The limits are set to
 * just above the sample month, so that a few rows are enough to reach them. Without demo mode
 * nothing is refused (UploadLimitsTest).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=true")
@Tag("T21")
class DemoLimitIT extends DatabaseTestBase {

  private static final int ROOM_FOR_RECORDS = 20;
  private static final int ROOM_FOR_DOCUMENTS = 5;
  private static final int PROBLEM_LIMIT = 100;
  private static final Path SAMPLES = Path.of("..", "docs", "samples");

  @DynamicPropertySource
  static void limits(DynamicPropertyRegistry registry) {
    var month = SampleMonth.make(COMPANY_TIN);
    registry.add("vatmatch.limit.records", () -> month.records().size() + ROOM_FOR_RECORDS);
    registry.add("vatmatch.limit.documents", () -> month.documents().size() + ROOM_FOR_DOCUMENTS);
    registry.add("vatmatch.limit.problems", () -> PROBLEM_LIMIT);
  }

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;

  private ApiClient api;
  private Session preparer;

  @BeforeEach
  void startFromTheSampleMonth() throws Exception {
    api = new ApiClient(port, json);
    preparer = api.signIn("demo-preparer", DemoAccounts.PREPARER.password());
    assertThat(api.postJson(preparer, "/api/demo/reset", null, "").status()).isEqualTo(204);
  }

  private static String rows(int n) {
    StringBuilder csv =
        new StringBuilder(
            "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n");
    for (int i = 1; i <= n; i++) {
      csv.append(
          "LIM-%d,999100001,Sample Paper Supplies (Pvt) Ltd,LIM-INV-%d,2026-10-05,100.00,18.00\n"
              .formatted(i, i));
    }
    return csv.toString();
  }

  private Answer purchases(int n) throws Exception {
    return api.upload(
        preparer,
        "/api/months/2026-10/purchases",
        "limit.csv",
        rows(n).getBytes(StandardCharsets.UTF_8));
  }

  private int run() {
    return jdbc.queryForObject("SELECT current_run FROM company", Integer.class);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  @Test
  void refusesThePurchaseFileThatWouldGoAboveTheLimitAndSavesNothingOfIt() throws Exception {
    int runBefore = run();
    long recordsBefore = count("purchase");

    Answer answer = purchases(ROOM_FOR_RECORDS + 1);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("FILE_REFUSED");
    assertThat(answer.body().path("detail").asString())
        .isEqualTo(
            "The demo keeps at most 2,020 purchase records, and this upload would make it 2,021."
                + " Reset the demo, or upload a smaller file.");
    assertThat(count("purchase")).isEqualTo(recordsBefore);
    assertThat(count("file_import")).isEqualTo(2);
    assertThat(run()).isEqualTo(runBefore);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM audit_event WHERE action = 'IMPORT_REFUSED'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void acceptsAPurchaseFileThatReachesTheLimitExactly() throws Exception {
    Answer answer = purchases(ROOM_FOR_RECORDS);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(count("purchase")).isEqualTo(2000 + ROOM_FOR_RECORDS);
  }

  @Test
  void refusesTheSupplierDocumentsThatWouldGoAboveTheLimitAndSavesNothingOfThem() throws Exception {
    long documentsBefore = count("supplier_invoice") + count("credit_note");
    int runBefore = run();

    // The zip of docs/samples has 14 documents and there is room for 5.
    Answer answer =
        api.upload(
            preparer,
            "/api/supplier-documents",
            "supplier-documents.zip",
            Files.readAllBytes(SAMPLES.resolve("supplier-documents.zip")));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("FILE_REFUSED");
    assertThat(answer.body().path("detail").asString())
        .startsWith("The demo keeps at most ")
        .contains("supplier documents")
        .endsWith("Reset the demo, or upload fewer files.");
    assertThat(count("supplier_invoice") + count("credit_note")).isEqualTo(documentsBefore);
    assertThat(run()).isEqualTo(runBefore);

    Answer one =
        api.upload(
            preparer,
            "/api/supplier-documents",
            "invoice.xml",
            Files.readAllBytes(SAMPLES.resolve("invoice.xml")));
    assertThat(one.status()).isEqualTo(201);
    assertThat(count("supplier_invoice") + count("credit_note")).isEqualTo(documentsBefore + 1);
  }

  @Test
  void refusesAFileOfBadRowsThatWouldFillTheProblemListAboveTheLimit() throws Exception {
    long importsBefore = count("file_import");
    long problemsBefore = count("import_problem");
    var csv =
        new StringBuilder(
            "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n");
    for (int i = 1; i <= PROBLEM_LIMIT + 20; i++) {
      csv.append("BAD-%d,12,Sample,INV-%d,2026-10-05,100.00,18.00\n".formatted(i, i));
    }

    Answer answer =
        api.upload(
            preparer,
            "/api/months/2026-10/purchases",
            "bad.csv",
            csv.toString().getBytes(StandardCharsets.UTF_8));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("FILE_REFUSED");
    assertThat(answer.body().path("detail").asString())
        .startsWith("The demo keeps at most 100 rows and files that an import refused");
    assertThat(count("file_import")).isEqualTo(importsBefore);
    assertThat(count("import_problem")).isEqualTo(problemsBefore);
  }

  @Test
  void refusesAnUploadOfBrokenZipEntriesAboveTheProblemLimitToo() throws Exception {
    long problemsBefore = count("import_problem");
    var zip = new java.io.ByteArrayOutputStream();
    try (var out = new java.util.zip.ZipOutputStream(zip)) {
      for (int i = 0; i < PROBLEM_LIMIT + 20; i++) {
        out.putNextEntry(new java.util.zip.ZipEntry("broken-" + i + ".xml"));
        out.write('x');
        out.closeEntry();
      }
    }

    Answer answer =
        api.upload(preparer, "/api/supplier-documents", "broken.zip", zip.toByteArray());

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("FILE_REFUSED");
    assertThat(count("import_problem")).isEqualTo(problemsBefore);
  }

  @Test
  void aRepeatedFileAddsNothingSoItIsNotCountedAgainstTheLimit() throws Exception {
    assertThat(purchases(ROOM_FOR_RECORDS).status()).isEqualTo(201);

    Answer again = purchases(ROOM_FOR_RECORDS);

    assertThat(again.status()).isEqualTo(201);
    assertThat(again.body().path("added").asInt()).isZero();
  }
}
