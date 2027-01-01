package lk.vatmatch.common;

import java.util.List;

/** What GET /api/info answers. The shape is the schema Info in docs/api.yaml. */
public record Info(
    String version, String commit, boolean demo, boolean mail, List<DemoAccount> demoAccounts) {

  /**
   * A demo account. Its password is public on purpose, and the account exists only in demo mode.
   */
  public record DemoAccount(
      String username, String email, String password, String displayName, Role role) {}
}
