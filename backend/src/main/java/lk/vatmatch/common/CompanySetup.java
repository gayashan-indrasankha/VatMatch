package lk.vatmatch.common;

import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Step 2 of docs/design.md "When the application starts": the one company row, from the settings.
 * The caller starts the transaction, so this and the accounts are saved together.
 */
@Component
public class CompanySetup {

  private static final Pattern TIN = Pattern.compile("[0-9]{9}");

  private final JdbcTemplate jdbc;
  private final String tin;
  private final String name;

  CompanySetup(
      JdbcTemplate jdbc,
      @Value("${vatmatch.company.tin:}") String tin,
      @Value("${vatmatch.company.name:}") String name) {
    this.jdbc = jdbc;
    this.tin = tin;
    this.name = name;
  }

  /** Stops the application with a sentence that names the setting, and never shows its value. */
  public void checkSettings() {
    if (tin.isBlank()) {
      throw new IllegalStateException("The setting VATMATCH_COMPANY_TIN is missing.");
    }
    if (!TIN.matcher(tin).matches()) {
      throw new IllegalStateException("The setting VATMATCH_COMPANY_TIN must be nine digits.");
    }
    if (name.isBlank()) {
      throw new IllegalStateException("The setting VATMATCH_COMPANY_NAME is missing.");
    }
  }

  /** Needs a transaction. Takes the lock on the company row, as every import and approval does. */
  public void ensureCompany() {
    jdbc.update(
        "INSERT INTO company (id, tin, name) VALUES (1, ?, ?) ON CONFLICT (id) DO NOTHING",
        tin,
        name);
    String saved =
        jdbc.queryForObject("SELECT tin FROM company WHERE id = 1 FOR UPDATE", String.class);
    if (!tin.equals(saved)) {
      throw new IllegalStateException(
          "The setting VATMATCH_COMPANY_TIN differs from the TIN saved in the database. Saved"
              + " supplier documents were checked against the saved one, so the application stops.");
    }
  }
}
