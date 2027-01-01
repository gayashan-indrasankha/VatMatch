package lk.vatmatch.common;

import java.util.List;

/**
 * The two public accounts of demo mode. Their passwords are public on purpose (R19), and they can
 * sign in only while demo mode is on. Nobody can own an address that ends in .example, so nothing
 * is ever sent to them.
 */
public final class DemoAccounts {

  public static final Info.DemoAccount PREPARER =
      new Info.DemoAccount(
          "demo-preparer",
          "demo-preparer@vatmatch.example",
          "demo-preparer-pass",
          "Nimal (demo)",
          Role.PREPARER);
  public static final Info.DemoAccount APPROVER =
      new Info.DemoAccount(
          "demo-approver",
          "demo-approver@vatmatch.example",
          "demo-approver-pass",
          "Kumari (demo)",
          Role.APPROVER);

  public static final List<Info.DemoAccount> ALL = List.of(PREPARER, APPROVER);

  private DemoAccounts() {}
}
