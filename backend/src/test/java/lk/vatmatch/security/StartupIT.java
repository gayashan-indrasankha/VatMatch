package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.VatMatchApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Step 2 and 3 of docs/design.md "When the application starts". Each test starts the application on
 * its own empty database, with settings given on the command line, so that the settings of the
 * other tests and the data they left do not matter.
 */
@Tag("R17")
@Tag("R19")
class StartupIT extends DatabaseTestBase {

  private static final AtomicInteger NUMBER = new AtomicInteger();
  private static final String PREPARER_HASH = new BCryptPasswordEncoder().encode("p1");
  private static final String APPROVER_HASH = new BCryptPasswordEncoder().encode("p2");

  /** A new database in the shared container, and its address. */
  private static String freshDatabase() throws SQLException {
    String name = "startup_" + NUMBER.incrementAndGet() + "_" + System.nanoTime();
    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    }
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), name);
  }

  private static ConfigurableApplicationContext start(String url, String... settings) {
    List<String> args = new ArrayList<>(List.of(settings));
    args.add("--spring.datasource.url=" + url);
    args.add("--spring.datasource.username=" + POSTGRES.getUsername());
    args.add("--spring.datasource.password=" + POSTGRES.getPassword());
    args.add("--server.port=0");
    args.add("--spring.main.banner-mode=off");
    return new SpringApplicationBuilder(VatMatchApplication.class)
        .web(WebApplicationType.SERVLET)
        .run(args.toArray(String[]::new));
  }

  private static JdbcTemplate jdbcOf(ConfigurableApplicationContext context) {
    return context.getBean(JdbcTemplate.class);
  }

  private static final String COMPANY = "--vatmatch.company.tin=999000042";
  private static final String COMPANY_NAME = "--vatmatch.company.name=Made Up Traders";

  @Test
  void createsTheCompanyAndTheTwoDemoAccountsInDemoMode() throws Exception {
    try (var context = start(freshDatabase(), "--vatmatch.demo=true", COMPANY, COMPANY_NAME)) {
      JdbcTemplate jdbc = jdbcOf(context);

      assertThat(jdbc.queryForList("SELECT tin || ' ' || name FROM company", String.class))
          .containsExactly("999000042 Made Up Traders");
      assertThat(
              jdbc.queryForList(
                  "SELECT username || ' ' || role FROM app_user ORDER BY username", String.class))
          .containsExactly("demo-approver APPROVER", "demo-preparer PREPARER");
    }
  }

  @Test
  void createsTheTwoAccountsFromTheHashesOfTheSettingsWithoutDemoMode() throws Exception {
    try (var context =
        start(
            freshDatabase(),
            "--vatmatch.demo=false",
            COMPANY,
            COMPANY_NAME,
            "--vatmatch.preparer.hash=" + PREPARER_HASH,
            "--vatmatch.approver.hash=" + APPROVER_HASH)) {
      JdbcTemplate jdbc = jdbcOf(context);

      assertThat(
              jdbc.queryForList(
                  "SELECT username || ' ' || role || ' ' || password_hash FROM app_user"
                      + " ORDER BY username",
                  String.class))
          .containsExactly(
              "approver APPROVER " + APPROVER_HASH, "preparer PREPARER " + PREPARER_HASH);
    }
  }

  @Test
  void givesAnExistingAccountTheNewPasswordOfTheSettings() throws Exception {
    String url = freshDatabase();
    String[] settings = {
      "--vatmatch.demo=false",
      COMPANY,
      COMPANY_NAME,
      "--vatmatch.preparer.hash=" + PREPARER_HASH,
      "--vatmatch.approver.hash=" + APPROVER_HASH
    };
    start(url, settings).close();
    String changed = new BCryptPasswordEncoder().encode("a new password");
    String[] newSettings = settings.clone();
    newSettings[3] = "--vatmatch.preparer.hash=" + changed;

    try (var context = start(url, newSettings)) {
      assertThat(
              jdbcOf(context)
                  .queryForObject(
                      "SELECT password_hash FROM app_user WHERE username = 'preparer'",
                      String.class))
          .isEqualTo(changed);
      assertThat(jdbcOf(context).queryForObject("SELECT count(*) FROM app_user", Integer.class))
          .isEqualTo(2);
    }
  }

  @Test
  void keepsTheDemoAccountsWhenItStartsAgain() throws Exception {
    String url = freshDatabase();
    start(url, "--vatmatch.demo=true", COMPANY, COMPANY_NAME).close();

    try (var context = start(url, "--vatmatch.demo=true", COMPANY, COMPANY_NAME)) {
      assertThat(jdbcOf(context).queryForObject("SELECT count(*) FROM app_user", Integer.class))
          .isEqualTo(2);
      assertThat(jdbcOf(context).queryForObject("SELECT count(*) FROM company", Integer.class))
          .isEqualTo(1);
    }
  }

  @Test
  void stopsAndNamesTheSettingWhenTheCompanyTinIsMissing() throws Exception {
    assertThatThrownBy(() -> start(freshDatabase(), "--vatmatch.demo=true", COMPANY_NAME))
        .hasStackTraceContaining("VATMATCH_COMPANY_TIN is missing");
  }

  @Test
  void stopsWhenTheCompanyTinCannotBeRight() throws Exception {
    assertThatThrownBy(() ->
            start(
                freshDatabase(),
                "--vatmatch.demo=true",
                "--vatmatch.company.tin=12-AB",
                COMPANY_NAME))
        .hasStackTraceContaining("VATMATCH_COMPANY_TIN must be nine digits")
        .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContain("12-AB"));
  }

  @Test
  void stopsAndNamesTheSettingWhenTheCompanyNameIsMissing() throws Exception {
    assertThatThrownBy(() -> start(freshDatabase(), "--vatmatch.demo=true", COMPANY))
        .hasStackTraceContaining("VATMATCH_COMPANY_NAME is missing");
  }

  @Test
  void stopsAndNamesTheHashThatIsMissingWithoutDemoMode() throws Exception {
    assertThatThrownBy(() ->
            start(
                freshDatabase(),
                "--vatmatch.demo=false",
                COMPANY,
                COMPANY_NAME,
                "--vatmatch.preparer.hash=" + PREPARER_HASH))
        .hasStackTraceContaining("VATMATCH_APPROVER_HASH is missing");
  }

  @Test
  void stopsWithoutShowingAHashThatIsNotBCrypt() throws Exception {
    assertThatThrownBy(() ->
            start(
                freshDatabase(),
                "--vatmatch.demo=false",
                COMPANY,
                COMPANY_NAME,
                "--vatmatch.preparer.hash=plain-secret-text",
                "--vatmatch.approver.hash=" + APPROVER_HASH))
        .hasStackTraceContaining("VATMATCH_PREPARER_HASH is not a BCrypt hash")
        .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContain("plain-secret-text"));
  }

  @Test
  void stopsWhenAnotherTinIsAlreadySavedAndLeavesTheDatabaseAsItWas() throws Exception {
    String url = freshDatabase();
    start(url, "--vatmatch.demo=true", COMPANY, COMPANY_NAME).close();

    assertThatThrownBy(() ->
            start(url, "--vatmatch.demo=true", "--vatmatch.company.tin=999000043", COMPANY_NAME))
        .hasStackTraceContaining("differs from the TIN saved");
    try (var context = start(url, "--vatmatch.demo=true", COMPANY, COMPANY_NAME)) {
      assertThat(jdbcOf(context).queryForObject("SELECT tin FROM company", String.class))
          .isEqualTo("999000042");
    }
  }

  private static String stackTraceOf(Throwable error) {
    var text = new java.io.StringWriter();
    error.printStackTrace(new java.io.PrintWriter(text));
    return text.toString();
  }
}
