package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.VatMatchApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
@ExtendWith(OutputCaptureExtension.class)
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

  // ---- the first administrator (docs/design.md "Accounts and sign-in") ----

  private static final String ADMIN_ADDRESS = "Owner.Admin@vatmatch.example";
  private static final String ADMIN = "--vatmatch.admin.email=" + ADMIN_ADDRESS;

  private static String[] withoutDemo(String... more) {
    List<String> settings =
        new ArrayList<>(
            List.of(
                "--vatmatch.demo=false",
                COMPANY,
                COMPANY_NAME,
                "--vatmatch.preparer.hash=" + PREPARER_HASH,
                "--vatmatch.approver.hash=" + APPROVER_HASH));
    settings.addAll(List.of(more));
    return settings.toArray(String[]::new);
  }

  private static List<String> administrators(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "SELECT username || ' ' || display_name || ' ' || email || ' ' || state || ' '"
            + " || coalesce(password_hash, '-') FROM app_user WHERE role = 'ADMIN'",
        String.class);
  }

  @Test
  @Tag("R25")
  void createsTheFirstAdministratorAsInvitedAndOnlyOnce() throws Exception {
    String url = freshDatabase();
    String invited = "admin Administrator " + ADMIN_ADDRESS + " INVITED -";

    try (var context = start(url, withoutDemo(ADMIN))) {
      assertThat(administrators(jdbcOf(context))).containsExactly(invited);
    }
    // The same address again, written in another case.
    try (var context =
        start(url, withoutDemo("--vatmatch.admin.email=owner.admin@VATMATCH.example"))) {
      assertThat(administrators(jdbcOf(context))).containsExactly(invited);
    }
  }

  @Test
  @Tag("R25")
  void createsNoAdministratorWithoutTheSetting() throws Exception {
    try (var context = start(freshDatabase(), "--vatmatch.demo=true", COMPANY, COMPANY_NAME)) {
      assertThat(administrators(jdbcOf(context))).isEmpty();
    }
  }

  @Test
  @Tag("R19")
  void givesTheDemoAccountsAnAddressThatNobodyCanOwn() throws Exception {
    try (var context =
        start(freshDatabase(), "--vatmatch.demo=true", COMPANY, COMPANY_NAME, ADMIN)) {
      assertThat(
              jdbcOf(context)
                  .queryForList(
                      "SELECT username || ' ' || email || ' ' || demo || ' ' || state FROM app_user"
                          + " ORDER BY username",
                      String.class))
          .containsExactly(
              "admin " + ADMIN_ADDRESS + " false INVITED",
              "demo-approver demo-approver@vatmatch.example true ACTIVE",
              "demo-preparer demo-preparer@vatmatch.example true ACTIVE");
    }
  }

  @Test
  void neverChangesAPasswordThatAPersonChose() throws Exception {
    String url = freshDatabase();
    String chosen = new BCryptPasswordEncoder().encode("a password that a person chose");
    try (var context = start(url, withoutDemo(ADMIN))) {
      JdbcTemplate jdbc = jdbcOf(context);
      jdbc.update(
          "UPDATE app_user SET password_hash = ?, state = 'ACTIVE' WHERE username = 'admin'",
          chosen);
      // A person who has the username of an account of the settings: it has an address.
      jdbc.update(
          "UPDATE app_user SET password_hash = ?, email = 'person@vatmatch.example',"
              + " display_name = 'A Person' WHERE username = 'preparer'",
          chosen);
    }

    try (var context = start(url, withoutDemo(ADMIN))) {
      assertThat(
              jdbcOf(context)
                  .queryForList(
                      "SELECT username || ' ' || display_name || ' ' || password_hash || ' '"
                          + " || auth_version FROM app_user WHERE username IN ('admin', 'preparer')"
                          + " ORDER BY username",
                      String.class))
          .containsExactly(
              "admin Administrator " + chosen + " 0", "preparer A Person " + chosen + " 0");
    }
  }

  @Test
  @Tag("R25")
  void stopsWhenAPreparerHasTheAddressOfTheAdministrator() throws Exception {
    String url = freshDatabase();
    try (var context = start(url, withoutDemo())) {
      jdbcOf(context)
          .update(
              "UPDATE app_user SET email = 'owner.admin@vatmatch.example'"
                  + " WHERE username = 'preparer'");
    }

    assertThatThrownBy(() -> start(url, withoutDemo(ADMIN)))
        .hasStackTraceContaining("VATMATCH_ADMIN_EMAIL is the address of a preparer or approver")
        .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContainIgnoringCase(ADMIN_ADDRESS));
  }

  @Test
  @Tag("R25")
  void createsNoSecondAdministratorWhenTheAddressChangesAndOneIsActive() throws Exception {
    String url = freshDatabase();
    try (var context = start(url, withoutDemo(ADMIN))) {
      jdbcOf(context)
          .update(
              "UPDATE app_user SET password_hash = ?, state = 'ACTIVE' WHERE username = 'admin'",
              PREPARER_HASH);
    }

    try (var context =
        start(url, withoutDemo("--vatmatch.admin.email=somebody.else@vatmatch.example"))) {
      assertThat(
              jdbcOf(context)
                  .queryForList("SELECT email FROM app_user WHERE role = 'ADMIN'", String.class))
          .containsExactly(ADMIN_ADDRESS);
    }
  }

  @Test
  @Tag("R25")
  void doesNotLookAtTheSettingWhileAnAdministratorIsActive() throws Exception {
    String url = freshDatabase();
    try (var context = start(url, withoutDemo(ADMIN))) {
      JdbcTemplate jdbc = jdbcOf(context);
      jdbc.update(
          "UPDATE app_user SET password_hash = ?, state = 'ACTIVE' WHERE username = 'admin'",
          PREPARER_HASH);
      jdbc.update(
          "UPDATE app_user SET email = 'worker@vatmatch.example' WHERE username = 'preparer'");
    }

    // The address of a preparer would stop a start without an active administrator.
    try (var context = start(url, withoutDemo("--vatmatch.admin.email=worker@vatmatch.example"))) {
      assertThat(
              jdbcOf(context)
                  .queryForList(
                      "SELECT username || ' ' || role || ' ' || email FROM app_user"
                          + " WHERE email IS NOT NULL ORDER BY username",
                      String.class))
          .containsExactly(
              "admin ADMIN " + ADMIN_ADDRESS, "preparer PREPARER worker@vatmatch.example");
    }
  }

  @Test
  @Tag("R25")
  void givesAnInvitedAdministratorTheCorrectedAddress() throws Exception {
    String url = freshDatabase();
    start(url, withoutDemo("--vatmatch.admin.email=mistyped.admin@vatmatch.example")).close();

    try (var context = start(url, withoutDemo(ADMIN))) {
      assertThat(administrators(jdbcOf(context)))
          .containsExactly("admin Administrator " + ADMIN_ADDRESS + " INVITED -");
    }
  }

  @Test
  @Tag("R25")
  void stopsWhenTheAddressChangesAndTheOnlyAdministratorIsDisabled() throws Exception {
    String url = freshDatabase();
    try (var context = start(url, withoutDemo(ADMIN))) {
      jdbcOf(context).update("UPDATE app_user SET state = 'DISABLED' WHERE username = 'admin'");
    }
    String other = "somebody.else@vatmatch.example";

    assertThatThrownBy(() -> start(url, withoutDemo("--vatmatch.admin.email=" + other)))
        .hasStackTraceContaining("the administrator is disabled")
        .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContain(other, ADMIN_ADDRESS));

    // The old setting still starts, and nothing was changed.
    try (var context = start(url, withoutDemo(ADMIN))) {
      assertThat(administrators(jdbcOf(context)))
          .containsExactly("admin Administrator " + ADMIN_ADDRESS + " DISABLED -");
    }
  }

  @Test
  @Tag("T19")
  void stopsWithOneSentenceWhenAnotherAccountHasTheAddressOfADemoAccount(CapturedOutput output)
      throws Exception {
    String url = freshDatabase();
    String taken = "demo-preparer@vatmatch.example";
    start(url, withoutDemo("--vatmatch.admin.email=" + taken)).close();

    assertThatThrownBy(() -> start(url, "--vatmatch.demo=true", COMPANY, COMPANY_NAME))
        .hasStackTraceContaining("already has the address of a demo account")
        .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContainIgnoringCase(taken));
    assertThat(output.getAll())
        .contains("Application run failed")
        .doesNotContainIgnoringCase(taken);
  }

  /**
   * The start reads the invited administrator, while somebody else's transaction is just making the
   * account active. The change of the address waits for it, and then must leave the account alone.
   */
  @Test
  @Tag("R25")
  void leavesTheAddressOfAnAdministratorWhoBecomesActiveAtThatMoment() throws Exception {
    String url = freshDatabase();
    String first = "first.admin@vatmatch.example";
    start(url, withoutDemo("--vatmatch.admin.email=" + first)).close();

    try (Connection other =
            DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = other.createStatement()) {
      other.setAutoCommit(false);
      statement.executeUpdate(
          "UPDATE app_user SET password_hash = '"
              + PREPARER_HASH
              + "', state = 'ACTIVE'"
              + " WHERE username = 'admin'");
      CompletableFuture<ConfigurableApplicationContext> starting =
          CompletableFuture.supplyAsync(() -> start(url, withoutDemo(ADMIN)));
      await().atMost(Duration.ofSeconds(60)).until(() -> waitsForALock(url));
      other.commit();

      try (var context = starting.get(60, TimeUnit.SECONDS)) {
        assertThat(
                jdbcOf(context)
                    .queryForObject(
                        "SELECT email FROM app_user WHERE username = 'admin'", String.class))
            .isEqualTo(first);
      }
    }
  }

  private static boolean waitsForALock(String url) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement();
        var found =
            statement.executeQuery(
                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database()"
                    + " AND wait_event_type = 'Lock'")) {
      found.next();
      return found.getInt(1) > 0;
    }
  }

  @Test
  void stopsWithoutShowingAnAdministratorAddressThatIsNotOne() throws Exception {
    assertThatThrownBy(() ->
            start(freshDatabase(), withoutDemo("--vatmatch.admin.email=marker-without-at-sign")))
        .hasStackTraceContaining("VATMATCH_ADMIN_EMAIL is not an email address")
        .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContain("marker-without-at-sign"));
  }

  private static String stackTraceOf(Throwable error) {
    var text = new java.io.StringWriter();
    error.printStackTrace(new java.io.PrintWriter(text));
    return text.toString();
  }
}
