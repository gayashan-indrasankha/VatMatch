package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;

/** What an import changed on a record, with everything before and after it (R22). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("R22")
class RecordChangeIT extends ImportTestBase {

  private static final String TIN = "999100001";

  private static String record(String ref, String number, String net, String vat) {
    return line(ref, TIN, "Lanka Traders", number, "2026-10-05", net, vat);
  }

  @Test
  void writesNoChangeRowForAFirstImportOf5000Records() throws Exception {
    StringBuilder file = new StringBuilder(HEADER);
    for (int i = 1; i <= 5000; i++) {
      file.append(record("PV-" + i, "INV-" + i, "%d.00".formatted(i), "1.00"));
    }
    Session preparer = signInAsPreparer();

    Answer answer = upload(preparer, "2026-10", file.toString(), null);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("added").asInt()).isEqualTo(5000);
    assertThat(count("match_result")).isEqualTo(5000);
    assertThat(count("record_change")).isZero();
  }

  @Test
  void writesOneRowWithTheWholeRecordBeforeAndAfterWhenItsValuesChange() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", HEADER + record("PV-1", "INV-001", "1000.00", "180.00"), null);

    upload(preparer, "2026-10", HEADER + record("PV-1", "INV-001", "1000.00", "181.00"), null);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT record_ref, kind, before::text AS before, after::text AS after, import_id"
                + " FROM record_change");
    assertThat(row.get("record_ref")).isEqualTo("PV-1");
    assertThat(row.get("kind")).isEqualTo("VALUES_CHANGED");
    JsonNode before = json.readTree((String) row.get("before"));
    JsonNode after = json.readTree((String) row.get("after"));
    assertThat(before.path("vat").asString()).isEqualTo("180.00");
    assertThat(before.path("result").asString()).isEqualTo("MATCHED");
    assertThat(before.path("reason").asString()).isEqualTo("SAME_NUMBER");
    assertThat(before.path("matchedNumber").asString()).isEqualTo("INV-001");
    assertThat(before.path("netLeft").asString()).isEqualTo("1000.00");
    assertThat(before.path("vatLeft").asString()).isEqualTo("180.00");
    assertThat(before.path("difference").isNull()).isTrue();
    assertThat(after.path("vat").asString()).isEqualTo("181.00");
    assertThat(after.path("supplierTin").asString()).isEqualTo(TIN);
    assertThat(after.path("invoiceDate").asString()).isEqualTo("2026-10-05");
    assertThat(after.path("result").asString()).isEqualTo("MATCHED");
    Long secondImport = jdbc.queryForObject("SELECT max(id) FROM file_import", Long.class);
    assertThat(row.get("import_id")).isEqualTo(secondImport);
  }

  @Test
  void writesAResultChangedRowWhenOnlyTheResultChanges() throws Exception {
    Session preparer = signInAsPreparer();
    String first = HEADER + record("PV-1", "INV-001", "1000.00", "180.00");
    upload(preparer, "2026-10", first, null);
    // The invoice arrives later. A new record starts the next run, and PV-1 itself is the same.
    seedInvoice(TIN, "Lanka Traders", "INV-001", "2026-10-05", "1000.00", "180.00");

    upload(preparer, "2026-10", first + record("PV-2", "INV-002", "5.00", "1.00"), null);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT kind, before::text AS before, after::text AS after FROM record_change");
    assertThat(row.get("kind")).isEqualTo("RESULT_CHANGED");
    assertThat(json.readTree((String) row.get("before")).path("result").asString())
        .isEqualTo("NOT_REPORTED");
    assertThat(json.readTree((String) row.get("before")).path("netLeft").isNull()).isTrue();
    assertThat(json.readTree((String) row.get("after")).path("result").asString())
        .isEqualTo("MATCHED");
    assertThat(json.readTree((String) row.get("after")).path("netLeft").asString())
        .isEqualTo("1000.00");
  }

  @Test
  void writesARemovedRowWithoutAnAfter() throws Exception {
    Session preparer = signInAsPreparer();
    upload(
        preparer,
        "2026-10",
        HEADER
            + record("PV-1", "INV-001", "1000.00", "180.00")
            + record("PV-2", "INV-002", "5.00", "1.00"),
        null);

    upload(preparer, "2026-10", HEADER + record("PV-1", "INV-001", "1000.00", "180.00"), 1);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT record_ref, kind, before::text AS before, after FROM record_change");
    assertThat(row.get("record_ref")).isEqualTo("PV-2");
    assertThat(row.get("kind")).isEqualTo("REMOVED");
    assertThat(row.get("after")).isNull();
    assertThat(json.readTree((String) row.get("before")).path("net").asString()).isEqualTo("5.00");
  }

  @Test
  void writesNothingForARecordThatStaysTheSameAndKeepsItsRunNumber() throws Exception {
    Session preparer = signInAsPreparer();
    String first = HEADER + record("PV-1", "INV-001", "1000.00", "180.00");
    upload(preparer, "2026-10", first, null);

    upload(preparer, "2026-10", first + record("PV-2", "INV-002", "5.00", "1.00"), null);

    assertThat(count("record_change")).isZero();
    List<Integer> runs =
        jdbc.queryForList(
            "SELECT m.changed_in_run FROM match_result m JOIN purchase p ON p.id = m.purchase_id"
                + " ORDER BY p.record_ref",
            Integer.class);
    assertThat(runs).containsExactly(1, 2);
  }

  @Test
  void givesMorePossibleInvoicesANewRunButNoChangeRow() throws Exception {
    seedInvoice(TIN, "Lanka Traders", "AAA-1", "2026-10-05", "500.00", "90.00");
    seedInvoice(TIN, "Lanka Traders", "BBB-2", "2026-10-05", "500.00", "90.00");
    Session preparer = signInAsPreparer();
    String first = HEADER + record("PV-1", "ZZZ-9", "500.00", "90.00");
    upload(preparer, "2026-10", first, null);
    assertThat(
            jdbc.queryForObject("SELECT result || ':' || could_be FROM match_result", String.class))
        .startsWith("UNCLEAR:2");
    seedInvoice(TIN, "Lanka Traders", "CCC-3", "2026-10-05", "500.00", "90.00");

    upload(preparer, "2026-10", first + record("PV-2", "INV-002", "5.00", "1.00"), null);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT could_be, changed_in_run, (SELECT count(*) FROM match_candidate) AS candidates"
                + " FROM match_result m JOIN purchase p ON p.id = m.purchase_id WHERE p.record_ref = 'PV-1'");
    assertThat(row.get("could_be")).isEqualTo(3);
    assertThat(row.get("changed_in_run")).isEqualTo(2);
    assertThat(row.get("candidates")).isEqualTo(3L);
    assertThat(count("record_change")).isZero();
  }
}
