package lk.vatmatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** docs/schema.sql must be what the migrations create, because the document is what people read. */
class SchemaDocumentIT extends DatabaseTestBase {

  private static final Path SCHEMA = Path.of("..", "docs", "schema.sql");

  @Test
  @Tag("T10")
  void theMigrationsCreateWhatSchemaSqlDescribes() throws Exception {
    createDatabase("from_migrations");
    createDatabase("from_document");

    Flyway.configure()
        .dataSource(url("from_migrations"), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    try (Connection connection = connect("from_document");
        Statement statement = connection.createStatement()) {
      statement.execute(Files.readString(SCHEMA));
    }

    String migrated = dump("from_migrations");
    String documented = dump("from_document");

    assertThat(migrated).contains("CREATE TABLE public.match_result");
    assertThat(migrated).isEqualTo(documented);
  }

  @Test
  @Tag("T10")
  void theDumpNoticesADifference() throws Exception {
    createDatabase("changed");
    try (Connection connection = connect("changed");
        Statement statement = connection.createStatement()) {
      statement.execute(Files.readString(SCHEMA));
      statement.execute("ALTER TABLE supplier ADD COLUMN extra text");
    }
    createDatabase("unchanged");
    try (Connection connection = connect("unchanged");
        Statement statement = connection.createStatement()) {
      statement.execute(Files.readString(SCHEMA));
    }

    assertThat(dump("changed")).isNotEqualTo(dump("unchanged"));
  }

  private static String url(String database) {
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), database);
  }

  private static Connection connect(String database) throws Exception {
    return DriverManager.getConnection(
        url(database), POSTGRES.getUsername(), POSTGRES.getPassword());
  }

  private static void createDatabase(String name) throws Exception {
    try (Connection connection = connect(POSTGRES.getDatabaseName());
        Statement statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    }
  }

  /**
   * The structure as PostgreSQL itself writes it, without the table of Flyway and the random
   * \restrict lines.
   */
  private static String dump(String database) throws Exception {
    var result =
        POSTGRES.execInContainer(
            "pg_dump",
            "--schema-only",
            "--no-owner",
            "--no-privileges",
            "--exclude-table=flyway_schema_history",
            "--username=" + POSTGRES.getUsername(),
            database);
    assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    return result
        .getStdout()
        .lines()
        .filter(line ->
            !line.startsWith("--")
                && !line.startsWith("\\restrict")
                && !line.startsWith("\\unrestrict"))
        .reduce("", (a, b) -> a + b + "\n");
  }
}
