package lk.vatmatch;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One PostgreSQL 18 for all integration tests of a run. It is started once and stopped by
 * Testcontainers when the test JVM ends, so each test class does not pay for a new container.
 */
public abstract class DatabaseTestBase {

  protected static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer("postgres:18")
          // Each cached Spring context keeps a pool of 10 connections, and the default limit of
          // 100 is used up by about ten contexts. The application's own pool is not changed.
          // Testcontainers starts PostgreSQL with fsync=off by default, and a replaced command
          // loses that, so it is repeated here. The tests need speed and not durability.
          .withCommand("postgres", "-c", "max_connections=300", "-c", "fsync=off");

  /** Made-up values for the accounts and the company that tests start the application with. */
  protected static final String COMPANY_TIN = "999000001";

  protected static final String PREPARER_PASSWORD = "test-preparer-password";
  protected static final String APPROVER_PASSWORD = "test-approver-password";

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    // The settings that the application insists on. The demo flag is left to each test class.
    registry.add("vatmatch.company.tin", () -> COMPANY_TIN);
    registry.add("vatmatch.company.name", () -> "Test Company");
    registry.add(
        "vatmatch.preparer.hash", () -> new BCryptPasswordEncoder().encode(PREPARER_PASSWORD));
    registry.add(
        "vatmatch.approver.hash", () -> new BCryptPasswordEncoder().encode(APPROVER_PASSWORD));
  }
}
