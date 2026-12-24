package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.JsonNode;

/**
 * An import can finish while a list is being read. The run number and every row must still come
 * from the same moment, so the screen can look older than it is but never newer (docs/design.md).
 */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
@Tag("R14")
class SnapshotIT extends ReviewTestBase {

  @Autowired StatementLog log;

  /** Another connection, outside the application's pool, that commits at once. */
  private void otherConnection(String sql) {
    try (var connection =
        DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
      connection.setAutoCommit(true);
      new JdbcTemplate(new SingleConnectionDataSource(connection, true)).update(sql);
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final String IMPORT_FINISHES =
      "UPDATE company SET current_run = 4;"
          + " UPDATE purchase SET vat = vat + 1000 WHERE record_ref = 'PV-4';"
          + " UPDATE match_result SET vat_left = vat_left + 5 WHERE purchase_id = 1";

  @Test
  void showsOneMomentWhenAnImportFinishesWhileTheOverviewIsRead() throws Exception {
    data.october();
    log.clear();
    log.beforeNext(sql -> sql.contains("sum(m.vat_left)"), () -> otherConnection(IMPORT_FINISHES));

    JsonNode overview = read(asPreparer("/api/months/2026-10/overview"));

    assertThat(overview.get("run").asInt()).isEqualTo(3);
    assertThat(overview.get("mismatches").get("vat").asString()).isEqualTo("478.00");
    assertThat(overview.get("waitingForApproval").get("vat").asString()).isEqualTo("359.70");
  }

  @Test
  void showsOneMomentWhenAnImportFinishesWhileTheRecordsAreRead() throws Exception {
    data.october();
    log.clear();
    log.beforeNext(sql -> sql.contains("ORDER BY"), () -> otherConnection(IMPORT_FINISHES));

    JsonNode page = records("?sort=recordRef");

    assertThat(page.get("run").asInt()).isEqualTo(3);
    // The totals were read before the change, and the rows after it, so both must agree.
    assertThat(page.get("vat").asString()).isEqualTo("1270.20");
    assertThat(page.get("items").get(3).get("vat").asString()).isEqualTo("54.00");
    assertThat(page.get("items").get(0).get("vatToClaim").asString()).isEqualTo("179.50");
  }

  @Test
  void showsOneMomentWhenAnImportFinishesWhileTheIdsAreRead() throws Exception {
    data.october();
    log.clear();
    log.beforeNext(sql -> sql.contains("LIMIT 5000"), () -> otherConnection(IMPORT_FINISHES));

    JsonNode ids = read(asApprover("/api/months/2026-10/record-ids"));

    assertThat(ids.get("run").asInt()).isEqualTo(3);
    assertThat(ids.get("total").asLong()).isEqualTo(2);
    assertThat(ids.get("vatToClaim").asString()).isEqualTo("359.70");
  }
}
