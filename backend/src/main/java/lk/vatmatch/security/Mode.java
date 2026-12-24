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

  static String usernameOf(Role role) {
    return role == Role.PREPARER ? PREPARER : APPROVER;
  }
}
