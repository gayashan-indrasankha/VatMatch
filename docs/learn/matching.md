# Matching: numbers, amounts and three rounds (R6 to R9)

This note has two parts. Part 1 covers the pieces: tidying an invoice number, saying how two numbers relate, and saying whether two pairs of amounts agree. Part 2, from "Part 2" on, covers the whole matcher: three rounds, the leftover check and the invoices that are not in the records.

## Part 1: numbers and amounts

### The problem

A shop owner types `26oct-col-125` into the books. The supplier reported `26OCT_COL_00125`. A person sees at once that this is the same invoice, but a plain text comparison says "different". The opposite mistake is worse: if the program says "same" for two invoices that only look alike, it approves a wrong VAT claim.

### The idea

First tidy both numbers into groups. Then compare the groups.

| Typed | Tidied groups |
|---|---|
| `26OCT_COL_00125` | 26 / OCT / COL / 125 |
| `26oct-col-125` | 26 / OCT / COL / 125 |
| `INV9913` | INV / 9913 |
| `A-000` | A / 0 |

Three kinds of "same enough", checked in this order:

```text
invoice   26  OCT  COL  125
Same      26  OCT  COL  125        every group equal
Short      .   .   COL  125        groups left out, order kept, last group equal
           .   .   .    125
Mistyped  26  OCT  COL  152        same count of groups, one group has one slip
                         ^^^
```

The slip check, for one pair of groups, drawn for `125` against `152`:

```text
a = 1 2 5        first difference at index 1 (2 against 5)
b = 1 5 2

same length:
  changed?  skip index 1 in both, is the rest equal?   "5" against "2"  no
  swapped?  a[1]=b[2] and a[2]=b[1], rest equal?        2=2 and 5=5    yes  -> one slip

different length by one:
  a = 1 2 3 4        first difference at index 3 (4 against nothing)
  b = 1 2 3          skip one character in the longer one, is the rest equal? yes -> one slip
```

Amounts are separate. They agree when something is left on the invoice (net left and VAT left both above zero) and each amount is at most Rs 1.00 away from what is left. An invoice that credit notes used up never agrees with anything.

### Walk through the code

1. `backend/src/main/java/lk/vatmatch/matching/InvoiceNumber.java:29` `tidy` walks the text once. Only the ASCII letters and digits make groups. Everything else, such as `é` or a Sinhala letter, only ends a group, so the result is the same on every computer.
2. `InvoiceNumber.java:78` `kindAgainst` asks the three questions in order: same, short form, one slip. The order matters because a number that is the same must not be called a short form.
3. `InvoiceNumber.java:95` `isShortFormOf` checks the last group first, then walks both lists from the end once. It never goes back, so the work grows with the length of the numbers only.
4. `InvoiceNumber.java:117` `isOneSlipFrom` needs the same number of groups and exactly one group that differs. A second differing group ends the check at once.
5. `InvoiceNumber.java:137` `isOneSlip` is the drawing above in code.
6. `backend/src/main/java/lk/vatmatch/matching/Amounts.java:17` `agree` puts "something is left" before the distance test. Without it, a record of Rs 0.90 would agree with an invoice that has Rs 0.00 left.

Two decisions that the design does not state, which the tests keep: a number with no letter and no digit matches nothing, not even another empty one. And the slip is judged on the tidied groups, so `00152` is first `152`.

### What could go wrong

A beginner turns both numbers to upper case with `toUpperCase()`. Then the answer depends on the computer. In a Turkish locale, `"inv".toUpperCase()` gives `İNV` with a dotted capital I, which is no longer in A to Z. Also `ß` becomes `SS` in every locale, which makes a group longer than the text that was typed. `lettersAndDigitsOutsideTheAsciiRangesOnlySeparate` catches it. Another mistake is `Character.isDigit`, which accepts full-width digits. The same test catches it. Forgetting the "nothing left" rule is caught by `neverAgreeWhenNothingIsLeft`.

### What was not chosen

The edit distance over the whole number accepts slips anywhere, also in the date part. Plain Levenshtein counts a swap of two neighbours as two steps, so it would reject `152` against `125`. Damerau-Levenshtein counts a swap as one. With a limit that grows with the length of the number, a long number also accepts several slips. The design wants at most one slip, in one group, which is stricter. Edit distance is the better choice when numbers have no structure and a wrong match costs little.

### Five questions an interviewer could ask

1. Why are the groups split at letter and digit borders? So `INV9913` and `INV-9913` become the same groups, and so a short form can leave out a whole group.
2. Why does the short form need the last group to be equal? The last group is the running number. Without it, `26` would be a short form of every invoice of that day.
3. What if the supplier reports `A-1` and `A-01`? Both tidy to `A / 1`. They look the same to the matcher, which is why the later rules need a plain character order to choose between them.
4. What if two groups each have one slip? It is not Mistyped, because one slip is already weak evidence and two would be guessing.
5. What if an invoice has Rs 0.00 left and the record is Rs 0.00? They do not agree. Nothing is left to claim.

### Try it yourself

In `Amounts.java`, change `<= 0` in `near` to `< 0`. `exactlyOneRupeeAwayStillAgrees` should fail. Undo it with `git restore backend/src/main/java/lk/vatmatch/matching/Amounts.java`.

## Part 2: the three rounds

### The problem

A shop owner has 300 purchase records and the supplier reported 280 invoices. Some numbers are typed well, some are short, some have a slip. If the program picks the first invoice that looks right, two records can end up with the same invoice, and the answer can change when the file is read in another order. The matcher must give one result with one reason for each record, and the same answer for the same month in any order.

### The idea

```text
round 1 same number      -> claims or waits
round 2 short form       -> claims or waits         (every record without a result takes part)
round 3 mistyped number  -> claims, waits or Unclear, with two extra checks
   end of a round: one claimer per invoice is Matched, the earlier ones win, the rest are duplicates
leftover table, lines 1 to 6 -> the first line that applies decides
Not in your records: invoices that nobody named
```

A record only reads the state from the start of the round. The invoices that a round matched become "used" when the round ends, never in the middle. This is why the order of the records cannot change the answer. The earliest record is chosen by invoice date and then reference, and the unclear lists by number and then supplier TIN. No id is read anywhere.

Speed comes from lookups. `InvoiceIndex` puts the invoices on "shelves": all invoices of a supplier, those of a supplier with one last number group, and those with one whole number. A record only looks at the shelf it needs.

A shelf can still hold thousands of invoices. A result never needs them as a list, only: is it empty, is it exactly one, how many, the first 20, and which were named. So an answer is one bit for each invoice of the shelf (`Selection`), in the order of the invoices:

```text
shelf, in order         A  B  C  D  E  F
number fits             1  1  0  1  1  0
amounts agree           1  0  0  1  1  1
not used                1  1  1  0  1  1
all three (AND)         1  0  0  0  1  0     count 2, first A, named: A and E
```

One step handles 64 invoices. The bits for amounts come from the invoices sorted by net and by VAT left (`AmountOrder`). The bits for short forms come from the sets of invoices that have each group at each position (`ShortForms`). To find a mistyped number, the index keeps each tidied number of a supplier under that number and under that number with one character left out. A number that is one slip away shares one of these keys. The keys are 32-bit hashes in one sorted array (`KeyTable`), and every number found is checked with the real rule.

No list is kept for a record or for a pair of amounts, so memory grows with the number of records and invoices and not with their product.

### Speed measured

Measured on the PC on 30 December 2026 with the Java settings of the server (`-Xmx650m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k`), one supplier, 50,000 records against 50,000 invoices (the demo limit), three runs each. Only the matcher is timed.

| Month | 50,000 |
|---|---|
| One VAT amount and one last group (`QAAAA-1`), records `RAAAAZ-1` | 3.2 to 3.7 s |
| Records with different numbers that are each a short form of every invoice | 3.4 to 3.5 s |
| Records whose amounts agree with one invoice in ten | 1.8 to 3.0 s |
| Numbers of 40 characters in which the same few groups stand at many places, each record a different short form | 5.9 to 6.3 s |

What is still slow: the time for one record grows with the number of invoices of its supplier, divided by 64, and for a short form also with the number of groups. So one supplier with a very large month still costs more than many small suppliers. The last row is the slowest month that was tried. It is made to be slow and is not what real numbers look like. Other shapes may exist that were not tried.

### Walk through the code

1. `backend/src/main/java/lk/vatmatch/matching/Matcher.java:13` `match` is the whole story in three lines: rounds, leftover check, unrecorded invoices.
2. `backend/src/main/java/lk/vatmatch/matching/MatchState.java` the constant `EARLIEST_FIRST` sorts the records once. Because the claimers of an invoice are added in this order, the first claimer is the earliest.
3. `backend/src/main/java/lk/vatmatch/matching/ThreeRounds.java:29` `sameOrShort` is rounds 1 and 2, because they differ only in the kind of number and the reason. Claims are collected first and settled at the end of the round.
4. `ThreeRounds.java:97` `mistypedOne` is round 3, and `InvoiceIndex.java:218` `firstMistyped` finds its invoice by the one-deletion keys: no mistyped invoice means wait, then check 1 (several agreeing invoices), then check 2 (the number is exactly, or a short form of, another invoice), then the table.
5. `backend/src/main/java/lk/vatmatch/matching/LeftoverCheck.java:25` `decide` has one comment for each line of the table, so a row of the table can be found in the code.
6. `backend/src/main/java/lk/vatmatch/matching/MatchState.java:90` `unclear` counts every invoice, names every invoice for the "not in your records" check, and keeps only the first 20.
7. `backend/src/main/java/lk/vatmatch/matching/NotInYourRecords.java:16` `find` reads the names that `unclear` and the other results recorded, so an invoice beyond the first 20 is not wrongly reported.

### What could go wrong

A beginner marks an invoice as used the moment a record claims it. Then the record that is read first wins, and the same month in another order gives another answer. `theAnswerIsTheSameInAnyOrderAndWithAnyIds` catches it. Another mistake is to break a tie by database id: `onTheSameDateTheSmallerReferenceIsMatchedWhateverTheIds` gives the earlier reference the larger id on purpose. A third is to work out "not in your records" from the first 20 invoices only: `anInvoiceBeyondTheFirst20IsStillNamedSoItIsNotUnrecorded` catches it. Removing check 2 of round 3 is caught by `checkTwoANumberThatIsExactlyAnotherInvoiceMakesItUnclear` and by PV-1008 of the worked examples.

### What was not chosen

An optimal assignment, such as the Hungarian method, would find the pairing with the best total score. It is harder to explain, a record can lose its invoice because of a faraway record, and the reason for each result is no longer one sentence. The rounds give a reason that an accountant can read. A scoring model is the better choice when there are no clean rules and many near misses.

### Five questions an interviewer could ask

1. Why three rounds and not one score? Each round is stricter than the one before and its reason is one sentence. A same number never loses to a guess about a slip.
2. What if two records claim one invoice? The earlier by invoice date, then reference, is Matched and the other is a possible duplicate. In round 3 both are Unclear, because one slip is weak evidence.
3. What if the file is read in another order? Nothing reads the order. A round only sees what was used before it started, and every choice is made by date, reference, number or TIN.
4. What if one supplier has 5,000 invoices of the same amount? A record keeps the first 20 for the screen and counts all of them. The answer is 5,000 bits, which is 79 numbers of 64 bits, so counting and naming them takes 79 steps and no list is built.
5. What if an invoice has been used up by credit notes? It never agrees with anything. A record with its number gets "credit note not deducted" if the record agrees with the full amounts from before the credit notes, and "amounts differ" otherwise.

### Try it yourself

In `ThreeRounds.java`, in `mistypedOne`, change `if (!others.isEmpty()) {` to `if (false && !others.isEmpty()) {`. Run `./mvnw -B -ntp test -Dtest=MatcherExamplesTest` in `backend`. `pv1008HasANumberAndAnAmountThatPointToDifferentInvoices` fails. Undo it with `git restore backend/src/main/java/lk/vatmatch/matching/ThreeRounds.java`.
