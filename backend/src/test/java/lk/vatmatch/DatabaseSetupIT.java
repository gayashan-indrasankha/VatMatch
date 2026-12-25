package lk.vatmatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;

/**
 * Checks the test database itself and no rule of the application: the settings of {@link
 * DatabaseTestBase} must reach PostgreSQL, or the suite becomes slow or fails with "too many
 * connections" once ten Spring contexts are cached.
 */
class DatabaseSetupIT extends DatabaseTestBase {

  @Test
  void startsPostgresWithRoomForEverySpringContextAndWithoutFsync() throws Exception {
    assertThat(setting("max_connections")).isEqualTo("300");
    assertThat(setting("fsync")).isEqualTo("off");
  }

  private String setting(String name) throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery("SHOW " + name)) {
      result.next();
      return result.getString(1);
    }
  }
}
