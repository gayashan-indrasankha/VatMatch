package lk.vatmatch.demo.generator;

/**
 * What a method should do with a record. These are the generator's own words, because the generator
 * may not use the matching package.
 */
public enum RightAnswer {
  /** Matched to the invoice named in the answer. */
  MATCH,
  /** Left to a person, with the named invoice among the suggestions. */
  PERSON_DECIDES,
  /** The number fits, but the amounts differ. */
  AMOUNT_DIFFERS,
  /**
   * Of the two records, one is a match and the other a possible duplicate. Which one does not
   * matter.
   */
  ONE_MATCH_ONE_DUPLICATE,
  /** Not matched, because the record names the wrong supplier. */
  NO_MATCH,
  /** The supplier did not report it. */
  NOT_REPORTED
}
