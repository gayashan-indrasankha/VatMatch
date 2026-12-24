package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** The upload of purchase records, from the file to the saved results (R1, R2, R18). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
class ImportPurchasesIT extends ImportTestBase {

  @Autowired DataSource dataSource;

  private static final String TIN = "999100001";

  private String october(String... extra) {
    return HEADER
        + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00")
        + line("PV-2", TIN, "Lanka Traders", "INV-002", "2026-10-06", "2000.00", "360.00")
        + String.join("", extra);
  }

  @Test
  @Tag("R1")
  @Tag("R18")
  void savesTheRecordsMatchesThemAndWritesOneHistoryEvent() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    Session preparer = signInAsPreparer();

    Answer answer = upload(preparer, "2026-10", october(), null);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("added").asInt()).isEqualTo(2);
    assertThat(answer.body().path("run").asInt()).isEqualTo(1);
    assertThat(answer.body().path("importedBy").asString()).isEqualTo("preparer");
    assertThat(run()).isEqualTo(1);
    assertThat(
            jdbc.queryForList(
                "SELECT p.record_ref || ':' || m.result || ':' || m.reason FROM purchase p"
                    + " JOIN match_result m ON m.purchase_id = p.id ORDER BY 1",
                String.class))
        .containsExactly("PV-1:MATCHED:SAME_NUMBER", "PV-2:NOT_REPORTED:NOTHING_FOUND");
    Map<String, Object> event =
        jdbc.queryForMap("SELECT actor, action, details::text AS details FROM audit_event");
    assertThat(event.get("action")).isEqualTo("PURCHASES_IMPORTED");
    assertThat(event.get("actor")).isEqualTo("preparer");
    assertThat(json.readTree((String) event.get("details")).path("results").toString())
        .contains("{\"result\":\"MATCHED\",\"records\":1}")
        .contains("{\"result\":\"NOT_REPORTED\",\"records\":1}")
        .contains("{\"result\":\"AMOUNT_DIFFERS\",\"records\":0}")
        .contains("{\"result\":\"POSSIBLE_DUPLICATE\",\"records\":0}")
        .contains("{\"result\":\"UNCLEAR\",\"records\":0}");
  }

  @Test
  @Tag("R2")
  void changesNothingAndStartsNoRunWhenTheSameFileComesAgainButKeepsACorrectedName()
      throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", october(), null);
    long resultRowsBefore = count("match_result");

    String corrected = october().replace("Lanka Traders", "Lanka Traders (Pvt) Ltd");
    Answer again = upload(preparer, "2026-10", corrected, null);

    assertThat(again.status()).isEqualTo(201);
    assertThat(again.body().path("repeated").asInt()).isEqualTo(2);
    assertThat(again.body().path("added").asInt()).isZero();
    assertThat(again.body().path("run").asInt()).isEqualTo(1);
    assertThat(run()).isEqualTo(1);
    assertThat(count("file_import")).isEqualTo(2);
    assertThat(count("match_result")).isEqualTo(resultRowsBefore);
    assertThat(jdbc.queryForObject("SELECT max(changed_in_run) FROM match_result", Integer.class))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT name FROM supplier WHERE tin = ?", String.class, TIN))
        .isEqualTo("Lanka Traders (Pvt) Ltd");
    assertThat(count("audit_event")).isEqualTo(2);
  }

  @Test
  @Tag("R1")
  void refusesTheWholeFileAndOnlyTheRefusalIsSaved() throws Exception {
    Session preparer = signInAsPreparer();

    Answer answer = upload(preparer, "2026-10", "wrong,header\n1,2\n", null);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("FILE_REFUSED");
    assertThat(count("file_import")).isZero();
    assertThat(count("purchase")).isZero();
    Map<String, Object> event =
        jdbc.queryForMap(
            "SELECT action, details->>'code' AS code, details->>'month' AS month,"
                + " details->>'fileName' AS file FROM audit_event");
    assertThat(event)
        .containsEntry("action", "IMPORT_REFUSED")
        .containsEntry("code", "FILE_REFUSED")
        .containsEntry("month", "2026-10")
        .containsEntry("file", "purchases.csv");
  }

  @Test
  @Tag("R1")
  void keepsOnlyTheNameOfTheFileAndNotTheFoldersOfTheClient() throws Exception {
    Session preparer = signInAsPreparer();

    upload(preparer, "2026-10", "..\\..\\secret\\october.csv", october().getBytes(), null);

    assertThat(jdbc.queryForObject("SELECT file_name FROM file_import", String.class))
        .isEqualTo("october.csv");
  }

  @Test
  @Tag("R2")
  void removesRecordsOnlyWhenThePreparerConfirmedTheirNumber() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", october(), null);
    String onlyFirst =
        HEADER + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");

    Answer asked = upload(preparer, "2026-10", onlyFirst, null);
    Answer wrongNumber = upload(preparer, "2026-10", onlyFirst, 5);

    assertThat(asked.status()).isEqualTo(409);
    assertThat(asked.code()).isEqualTo("REMOVALS_NOT_CONFIRMED");
    assertThat(asked.body().path("removals").asInt()).isEqualTo(1);
    assertThat(asked.body().path("examples").get(0).asString()).isEqualTo("PV-2");
    assertThat(wrongNumber.status()).isEqualTo(409);
    assertThat(count("purchase")).isEqualTo(2);
    assertThat(count("file_import")).isEqualTo(1);
    assertThat(run()).isEqualTo(1);
    // A question is not a refusal, so it is not history.
    assertThat(count("audit_event")).isEqualTo(1);

    Answer confirmed = upload(preparer, "2026-10", onlyFirst, 1);

    assertThat(confirmed.status()).isEqualTo(201);
    assertThat(confirmed.body().path("removed").asInt()).isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT record_ref FROM purchase", String.class))
        .containsExactly("PV-1");
    assertThat(count("match_result")).isEqualTo(1);
  }

  @Test
  @Tag("R2")
  void aFileWithOnlyTheHeaderEmptiesTheMonthAfterConfirmation() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", october(), null);

    assertThat(upload(preparer, "2026-10", HEADER, null).status()).isEqualTo(409);
    Answer emptied = upload(preparer, "2026-10", HEADER, 2);

    assertThat(emptied.status()).isEqualTo(201);
    assertThat(count("purchase")).isZero();
  }

  @Test
  @Tag("R2")
  void leavesTheMonthAloneWhenRowsExistButNoneIsGood() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", october(), null);

    Answer answer =
        upload(
            preparer,
            "2026-10",
            HEADER
                + line("PV-1", TIN, "Lanka Traders", "INV-001", "05/10/2026", "1000.00", "180.00"),
            null);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("rejected").asInt()).isEqualTo(1);
    assertThat(count("purchase")).isEqualTo(2);
    assertThat(
            jdbc.queryForList("SELECT place || ': ' || problem FROM import_problem", String.class))
        .hasSize(1);
  }

  @Test
  @Tag("R2")
  void keepsApprovedRecordsAndRejectsAChangeToThem() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", october(), null);
    approve("PV-1");

    String changed =
        HEADER
            + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "181.00")
            + line("PV-3", TIN, "Lanka Traders", "INV-003", "2026-10-07", "3000.00", "540.00");
    // PV-2 is missing and unapproved, so it would go.
    assertThat(upload(preparer, "2026-10", changed, null).status()).isEqualTo(409);

    Answer confirmed = upload(preparer, "2026-10", changed, 1);

    assertThat(confirmed.status()).isEqualTo(201);
    assertThat(confirmed.body().path("rejected").asInt()).isEqualTo(1);
    assertThat(confirmed.body().path("added").asInt()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT vat::text FROM purchase WHERE record_ref = 'PV-1'", String.class))
        .isEqualTo("180.00");
    // The approved record is kept when the file has only the header, and the unapproved one goes.
    Answer onlyHeader = upload(preparer, "2026-10", HEADER, 1);
    assertThat(onlyHeader.status()).isEqualTo(201);
    assertThat(jdbc.queryForList("SELECT record_ref FROM purchase", String.class))
        .containsExactly("PV-1");
  }

  @Test
  @Tag("R2")
  void rejectsARowWhoseReferenceBelongsToAnotherMonth() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", october(), null);

    Answer answer =
        upload(
            preparer,
            "2026-11",
            HEADER
                + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-11-05", "1000.00", "180.00"),
            null);

    assertThat(answer.body().path("rejected").asInt()).isEqualTo(1);
    assertThat(answer.body().path("added").asInt()).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT to_char(claim_month, 'YYYY-MM') FROM purchase WHERE record_ref = 'PV-1'",
                String.class))
        .isEqualTo("2026-10");
  }

  @Test
  @Tag("R2")
  void letsAnInvoiceMoveFromOneRecordToAnotherInOneImport() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    Session preparer = signInAsPreparer();
    upload(
        preparer,
        "2026-10",
        HEADER + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00"),
        null);

    // PV-1 now names another number, and PV-2 takes over INV-001. Inserting PV-2's result before
    // deleting PV-1's would break the rule that an invoice has one match.
    Answer answer =
        upload(
            preparer,
            "2026-10",
            HEADER
                + line("PV-1", TIN, "Lanka Traders", "INV-999", "2026-10-05", "1000.00", "180.00")
                + line("PV-2", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00"),
            null);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(
            jdbc.queryForList(
                "SELECT p.record_ref || ':' || m.result FROM purchase p JOIN match_result m ON m.purchase_id = p.id ORDER BY 1",
                String.class))
        .containsExactly("PV-1:NOT_REPORTED", "PV-2:MATCHED");
  }

  @Test
  @Tag("R18")
  void savesNothingButTheRefusalWhenALaterStepFails() throws Exception {
    Session preparer = signInAsPreparer();
    // The failure comes from the database, at the last write of the import: the first result.
    jdbc.execute(
        "CREATE FUNCTION fail_on_result() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
            + " RAISE EXCEPTION 'simulated failure'; END $$");
    jdbc.execute(
        "CREATE TRIGGER fail_on_result BEFORE INSERT ON match_result"
            + " FOR EACH ROW EXECUTE FUNCTION fail_on_result()");
    try {
      Answer answer = upload(preparer, "2026-10", october(), null);

      assertThat(answer.status()).isEqualTo(500);
    } finally {
      jdbc.execute("DROP TRIGGER fail_on_result ON match_result");
      jdbc.execute("DROP FUNCTION fail_on_result()");
    }

    assertThat(count("file_import")).isZero();
    assertThat(count("purchase")).isZero();
    assertThat(count("supplier")).isZero();
    assertThat(count("match_result")).isZero();
    assertThat(run()).isZero();
    List<Map<String, Object>> events =
        jdbc.queryForList("SELECT action, details->>'code' AS code FROM audit_event");
    assertThat(events).hasSize(1);
    assertThat(events.get(0))
        .containsEntry("action", "IMPORT_REFUSED")
        .containsEntry("code", "UNEXPECTED_ERROR");
  }

  @Test
  @Tag("R6")
  void writesNetLeftAndVatLeftAsTheViewWorksThemOut() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    seedCreditNote(TIN, "CN-1", "INV-001", "100.00", "18.00");
    Session preparer = signInAsPreparer();

    upload(
        preparer,
        "2026-10",
        HEADER + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "900.00", "162.00"),
        null);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT m.result, m.net_left, m.vat_left, b.net_left AS view_net, b.vat_left AS view_vat"
                + " FROM match_result m JOIN invoice_balance b ON b.invoice_id = m.invoice_id");
    assertThat(row.get("result")).isEqualTo("MATCHED");
    assertThat((java.math.BigDecimal) row.get("net_left")).isEqualByComparingTo("900.00");
    assertThat(row.get("net_left")).isEqualTo(row.get("view_net"));
    assertThat(row.get("vat_left")).isEqualTo(row.get("view_vat"));
  }

  @Test
  @Tag("R9")
  void doesNotMatchTheInvoiceOfAnApprovedRecordAgain() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    Session preparer = signInAsPreparer();
    upload(
        preparer,
        "2026-10",
        HEADER + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00"),
        null);
    approve("PV-1");

    upload(
        preparer,
        "2026-10",
        HEADER
            + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00")
            + line("PV-3", TIN, "Lanka Traders", "INV-001", "2026-10-07", "1000.00", "180.00"),
        null);

    assertThat(
            jdbc.queryForObject(
                "SELECT result FROM match_result m JOIN purchase p ON p.id = m.purchase_id WHERE p.record_ref = 'PV-3'",
                String.class))
        .isEqualTo("POSSIBLE_DUPLICATE");
  }

  @Test
  @Tag("R2")
  void takesTheCompanyLockBeforeReadingWhatIsSaved() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    Session preparer = signInAsPreparer();
    String saved =
        HEADER + line("PV-1", TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    upload(preparer, "2026-10", saved, null);

    // An approval holds the lock and has not committed yet. The upload that changes PV-1 must wait
    // for it and then see PV-1 as approved. Read before the lock, it would see an unapproved
    // record,
    // and the update would meet the rule that an approved record cannot change.
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      var statement = holder.createStatement();
      statement.execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
      statement.execute(
          "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
              + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 1,"
              + " (SELECT id FROM app_user WHERE username = 'approver'))");
      statement.execute(
          "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
              + " SELECT m.purchase_id, m.invoice_id, (SELECT max(id) FROM approval), m.net_left,"
              + " m.vat_left FROM match_result m");
      CompletableFuture<Answer> later =
          CompletableFuture.supplyAsync(() -> {
            try {
              return upload(
                  preparer,
                  "2026-10",
                  HEADER
                      + line(
                          "PV-1",
                          TIN,
                          "Lanka Traders",
                          "INV-001",
                          "2026-10-05",
                          "1000.00",
                          "181.00"),
                  null);
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          });
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
      int waiting = 0;
      while (waiting < 1 && System.nanoTime() < deadline) {
        waiting =
            jdbc.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                    + " AND query LIKE '%FROM company%FOR UPDATE'",
                Integer.class);
        Thread.onSpinWait();
      }
      if (waiting < 1) {
        throw new AssertionError("The upload never waited for the company lock");
      }
      holder.commit();

      Answer answer = later.get(30, TimeUnit.SECONDS);

      assertThat(answer.status()).isEqualTo(201);
      assertThat(answer.body().path("rejected").asInt()).isEqualTo(1);
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT vat::text FROM purchase WHERE record_ref = 'PV-1'", String.class))
        .isEqualTo("180.00");
    assertThat(jdbc.queryForList("SELECT action FROM audit_event", String.class))
        .doesNotContain("IMPORT_REFUSED");
  }

  /** What the approval of a later task writes, straight into the tables. */
  private void approve(String ref) {
    jdbc.update(
        "INSERT INTO app_user (username, password_hash, display_name, role) VALUES ('approver-seed', 'x', 'Seed', 'APPROVER') ON CONFLICT (username) DO NOTHING");
    jdbc.update(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
            + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 1,"
            + " (SELECT id FROM app_user WHERE username = 'approver-seed'))");
    jdbc.update(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " SELECT m.purchase_id, m.invoice_id, (SELECT max(id) FROM approval), m.net_left, m.vat_left"
            + " FROM match_result m JOIN purchase p ON p.id = m.purchase_id WHERE p.record_ref = ?",
        ref);
  }
}
