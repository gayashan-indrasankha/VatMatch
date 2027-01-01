package lk.vatmatch.demo;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import lk.vatmatch.common.CurrentUser;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.common.HasCurrentUser;
import lk.vatmatch.demo.generator.GeneratedMonth;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import lk.vatmatch.imports.Imports;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Docs/design.md "Resetting the demo, step by step". The sample month is made and read before the
 * transaction, so no reset holds the lock while it works on files. Everything after that is one
 * transaction: if any step fails, the old data stays.
 */
@Service
@ConditionalOnDemo
class DemoReset {

  /** After this age the application resets by itself when it starts. */
  static final Duration MAX_AGE = Duration.ofHours(20);

  /**
   * Every table of docs/schema.sql except app_user, company, the tables of the sign-in and Flyway's
   * own. Named one by one, so that a table that a later migration adds is not emptied by accident.
   * DemoIT checks the list against the schema.
   */
  static final String TABLES =
      "approval_item, approval, review_note, record_change, unrecorded_invoice, match_candidate,"
          + " match_result, purchase, credit_note, supplier_invoice, import_problem, file_import,"
          + " supplier, audit_event";

  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final Imports imports;
  private final History history;
  private final Clock clock;
  private final String companyTin;
  private Imports.ReadMonth sample;

  DemoReset(
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      Imports imports,
      History history,
      Clock clock,
      @Value("${vatmatch.company.tin:}") String companyTin) {
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.imports = imports;
    this.history = history;
    this.clock = clock;
    this.companyTin = companyTin;
  }

  /** The reset of a visitor who is signed in. The event carries their name. */
  void byVisitor() {
    Imports.ReadMonth month = sampleMonth();
    transaction.executeWithoutResult(status -> {
      imports.lockCompany();
      wipe();
      history.record(Action.DEMO_RESET, visitorsReset());
      saveAsDemoPreparer(month);
    });
  }

  /**
   * The reset at startup, with nobody signed in. It resets only when there was none or the last one
   * is older than {@link #MAX_AGE}, and decides that after it took the lock.
   *
   * @return whether it reset
   */
  boolean atStartIfOld() {
    if (!lastResetIsOld()) {
      // Nothing is made or read, so a restart of a fresh demo is quick.
      return false;
    }
    Imports.ReadMonth month = sampleMonth();
    return Boolean.TRUE.equals(
        transaction.execute(status -> {
          imports.lockCompany();
          if (!lastResetIsOld()) {
            return false;
          }
          wipe();
          history.recordAutomaticReset();
          saveAsDemoPreparer(month);
          return true;
        }));
  }

  /**
   * The import writes the name of whoever is signed in, and the database lets only a preparer
   * import. So the import runs as the demo preparer, whoever pressed the button, and the old
   * sign-in is put back afterwards.
   */
  private void saveAsDemoPreparer(Imports.ReadMonth month) {
    SecurityContext before = SecurityContextHolder.getContext();
    SecurityContext during = SecurityContextHolder.createEmptyContext();
    during.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(new DemoPreparer(), null, List.of()));
    SecurityContextHolder.setContext(during);
    try {
      imports.save(month);
    } finally {
      SecurityContextHolder.setContext(before);
    }
  }

  private record DemoPreparer() implements HasCurrentUser {
    @Override
    public CurrentUser currentUser() {
      return new CurrentUser(
          DemoAccounts.PREPARER.username(),
          DemoAccounts.PREPARER.displayName(),
          DemoAccounts.PREPARER.role());
    }
  }

  private boolean lastResetIsOld() {
    OffsetDateTime last =
        jdbc.queryForObject(
            "SELECT max(happened_at) FROM audit_event WHERE action = 'DEMO_RESET'",
            OffsetDateTime.class);
    return last == null || last.toInstant().isBefore(clock.instant().minus(MAX_AGE));
  }

  /** The run counter and the sequences are not touched, so an old list never fits new data. */
  private void wipe() {
    imports.truncate(TABLES);
  }

  private static HistoryDetails visitorsReset() {
    return new HistoryDetails(
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, false);
  }

  private synchronized Imports.ReadMonth sampleMonth() {
    if (sample == null) {
      GeneratedMonth month = SampleMonth.make(companyTin);
      sample = imports.read(SampleMonth.MONTH, month.purchasesCsv(), month.documentZips());
    }
    return sample;
  }
}
