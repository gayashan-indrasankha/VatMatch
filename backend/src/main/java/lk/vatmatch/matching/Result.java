package lk.vatmatch.matching;

/** The five results a purchase record can have. See "5. Say why" in docs/design.md. */
public enum Result {
  MATCHED,
  AMOUNT_DIFFERS,
  POSSIBLE_DUPLICATE,
  NOT_REPORTED,
  UNCLEAR
}
