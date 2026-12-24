package lk.vatmatch.history;

/** The kinds of event. They are the values of audit_event.action and of the contract. */
public enum Action {
  PURCHASES_IMPORTED,
  DOCUMENTS_IMPORTED,
  IMPORT_REFUSED,
  NOTE_WRITTEN,
  APPROVED,
  APPROVAL_REFUSED,
  DEMO_RESET
}
