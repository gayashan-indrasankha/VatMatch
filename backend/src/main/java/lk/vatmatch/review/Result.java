package lk.vatmatch.review;

/** The schema Result of docs/api.yaml. The review part reads results, and does not use matching. */
enum Result {
  MATCHED,
  AMOUNT_DIFFERS,
  POSSIBLE_DUPLICATE,
  NOT_REPORTED,
  UNCLEAR
}
