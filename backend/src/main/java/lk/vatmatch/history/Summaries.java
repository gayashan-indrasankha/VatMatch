package lk.vatmatch.history;

/** One sentence for each event, written here so that every screen shows the same words. */
final class Summaries {

  private Summaries() {}

  static String of(String actor, Action action, HistoryDetails details) {
    return switch (action) {
      case PURCHASES_IMPORTED -> actor + " imported purchase records.";
      case DOCUMENTS_IMPORTED -> actor + " imported supplier documents.";
      case IMPORT_REFUSED -> actor + " tried to import a file, and it was refused.";
      case NOTE_WRITTEN -> actor + " wrote a note on a purchase record.";
      case APPROVED ->
          details.records() == null
              ? actor + " approved records."
              : actor
                  + " approved "
                  + details.records()
                  + (details.records() == 1 ? " record." : " records.");
      case APPROVAL_REFUSED -> actor + " tried to approve records, and it was refused.";
      case DEMO_RESET -> actor + " reset the demo.";
    };
  }
}
