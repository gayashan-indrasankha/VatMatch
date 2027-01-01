package lk.vatmatch.common;

/** What a signed-in person may do. The names are the ones in docs/api.yaml and in app_user.role. */
public enum Role {
  PREPARER,
  APPROVER,
  /** Reads every screen, and later invites people. Neither imports nor approves (R25). */
  ADMIN
}
