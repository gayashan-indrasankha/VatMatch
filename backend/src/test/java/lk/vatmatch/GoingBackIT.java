package lk.vatmatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Docs/design.md "Going back to 1.0.0": version 1.0.0 must still run on a database that version 1.1
 * has migrated. Two of the three rules can be read from the database itself. The third one, that
 * nothing 1.0.0 reads has a value it does not know, cannot.
 */
class GoingBackIT extends DatabaseTestBase {

  /** What the reset of 1.0.0 empties with one TRUNCATE. It never changes. */
  private static final List<String> EMPTIED_BY_1_0_0 =
      List.of(
          "approval_item",
          "approval",
          "review_note",
          "record_change",
          "unrecorded_invoice",
          "match_candidate",
          "match_result",
          "purchase",
          "credit_note",
          "supplier_invoice",
          "import_problem",
          "file_import",
          "supplier",
          "audit_event");

  @BeforeAll
  static void twoDatabases() throws Exception {
    try (Connection connection = connect(POSTGRES.getDatabaseName());
        Statement statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE as_1_0_0");
      statement.execute("CREATE DATABASE as_now");
    }
    migrate("as_1_0_0", MigrationVersion.fromVersion("1"));
    migrate("as_now", MigrationVersion.LATEST);
  }

  @Test
  void everyNewColumnOfAnOldTableMayBeEmptyOrHasADefault() throws Exception {
    String columns =
        "SELECT table_name || '.' || column_name FROM information_schema.columns"
            + " WHERE table_schema = 'public'";
    List<String> before = rows("as_1_0_0", columns);
    List<String> safe =
        rows("as_now", columns + " AND (is_nullable = 'YES' OR column_default IS NOT NULL)");
    List<String> added = new ArrayList<>(rows("as_now", columns));
    added.removeAll(before);
    List<String> oldTables = before.stream().map(c -> c.substring(0, c.indexOf('.'))).toList();
    added.removeIf(column -> !oldTables.contains(column.substring(0, column.indexOf('.'))));

    assertThat(added).contains("app_user.auth_version");
    assertThat(safe).containsAll(added);
  }

  @Test
  void noTableThatTheResetOf100KeepsPointsAtATableThatItEmpties() throws Exception {
    // PostgreSQL refuses such a TRUNCATE, and 1.0.0 resets when it starts, so it would not start.
    List<String> keys =
        rows(
            "as_now",
            "SELECT conrelid::regclass || ' ' || confrelid::regclass FROM pg_constraint"
                + " WHERE contype = 'f'");

    assertThat(keys)
        .isNotEmpty()
        .allSatisfy(key -> {
          String[] tables = key.split(" ");
          if (EMPTIED_BY_1_0_0.contains(tables[1])) {
            assertThat(EMPTIED_BY_1_0_0).contains(tables[0]);
          }
        });
  }

  private static void migrate(String database, MigrationVersion target) {
    Flyway.configure()
        .dataSource(url(database), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load()
        .migrate();
  }

  private static String url(String database) {
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), database);
  }

  private static Connection connect(String database) throws Exception {
    return DriverManager.getConnection(
        url(database), POSTGRES.getUsername(), POSTGRES.getPassword());
  }

  private static List<String> rows(String database, String query) throws Exception {
    try (Connection connection = connect(database);
        Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(query)) {
      List<String> found = new ArrayList<>();
      while (result.next()) {
        found.add(result.getString(1));
      }
      return found;
    }
  }
}
