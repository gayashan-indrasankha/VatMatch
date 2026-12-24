package lk.vatmatch;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One PostgreSQL 18 for all integration tests of a run. It is started once and stopped by
 * Testcontainers when the test JVM ends, so each test class does not pay for a new container.
 */
public abstract class DatabaseTestBase {

  protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18");

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }
}
