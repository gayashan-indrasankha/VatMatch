package lk.vatmatch.security;

import lk.vatmatch.common.CompanySetup;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Steps 2 and 3 of docs/design.md "When the application starts". It runs when all beans exist and
 * Flyway is done, and before the server takes a request. Both steps are one transaction, so a
 * failure leaves nothing half done. Step 4, the demo reset, is added with the demo package.
 */
@Component
class Startup implements SmartInitializingSingleton {

  private final CompanySetup company;
  private final AccountSetup accounts;
  private final TransactionTemplate transaction;

  Startup(CompanySetup company, AccountSetup accounts, TransactionTemplate transaction) {
    this.company = company;
    this.accounts = accounts;
    this.transaction = transaction;
  }

  @Override
  public void afterSingletonsInstantiated() {
    company.checkSettings();
    accounts.checkSettings();
    transaction.executeWithoutResult(status -> {
      company.ensureCompany();
      accounts.ensureAccounts();
    });
  }
}
