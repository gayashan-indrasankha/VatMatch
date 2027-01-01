package lk.vatmatch.security;

import java.util.List;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.common.Info;
import lk.vatmatch.common.Role;

/** Which two accounts belong to the current mode. The others cannot sign in. */
record Mode(boolean demo) {

  static final String PREPARER = "preparer";
  static final String APPROVER = "approver";

  List<String> usernames() {
    return demo
        ? DemoAccounts.ALL.stream().map(Info.DemoAccount::username).toList()
        : List.of(PREPARER, APPROVER);
  }

  /**
   * Whether an account may be used in this mode. A person's own account works in both. The others
   * are made by the settings, and belong to one of the two modes.
   */
  boolean allows(String username, boolean own) {
    return own || usernames().contains(username);
  }

  static String usernameOf(Role role) {
    return role == Role.PREPARER ? PREPARER : APPROVER;
  }
}
