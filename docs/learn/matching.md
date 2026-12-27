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

Speed comes from lookups. `InvoiceIndex` keeps invoices by supplier and last number group (rounds 1 and 2), by supplier and whole rupees of VAT left, one rupee either side (round 3 and the leftover table), and by the whole tidied number (other suppliers). The rounds look invoices up by key, so a record is compared only with the invoices that share its key. To find a mistyped number in round 3, the index also keeps every invoice under its number and under that number with one character left out. A number that is one slip away (one character changed, missing or extra, or two neighbours swapped) shares one of these keys. `firstMistyped` ends at once when no invoice agrees in amount, and otherwise walks the shorter of the two sides: the invoices that agree in amount, or the invoices that share a key. Before this, 5,000 records of one supplier with one amount and unrelated numbers took about 1.4 seconds, because every record walked over all 5,000 invoices. Rounds 1 and 2 had the same problem when 5,000 raw numbers of one supplier all tidy to the same number: every record walked over all 5,000 invoices that share the last group. `findByNumberAndAmount` now walks the shorter of that list and the list of invoices that agree in amount. Both are in order, so the answer is the same.

Two later fixes came from the review. First, a month where one supplier has thousands of invoices with one VAT amount and one last group (`QAAAA-1`, `QAAAB-1`, ...), and the records have other numbers with the same last group (`RAAAAZ-1`, ...), was still slow: rounds 1 and 2 and the leftover check compared every record with every invoice that shares the last group. Now `InvoiceIndex.numberFits` finds only the invoices with the same number (a lookup by supplier and whole number) and the invoices that can have the record's number as a short form (a lookup by supplier, last group and the rarest earlier group of the record, each checked with `isShortFormOf`). `ThreeRounds.findByNumberAndAmount` walks that list or the amount list, whichever is shorter. Second, the index kept every one-character-left-out copy of every number as a map entry, 80 for a 40-character number, about 250 bytes each. It now keeps them in `KeyTable`, one sorted array of 8-byte numbers, and never leaves out the separator between groups, because a slip stays inside one group. A key is a 32-bit hash, so two keys can meet by chance. That is safe because every invoice that a lookup returns is checked with the real rule, and it costs only a little time. Measured on the PC with the shape above (unit test run, three runs after start-up, one supplier, 50,000 invoices and 50,000 records, the demo limit): 0.6 to 1.1 seconds. With 20,000 the old code ran past the 5 seconds of the test. Third, a month where every record is a short form of every invoice (20,000 records numbered `1` against 20,000 invoices `Q????-1`, one supplier, one amount) ran out of memory, because each record built its own list of all the invoices. `ThreeRounds.findByNumberAndAmount` now works on lists kept by supplier and number (`ThreeRounds.sameKind`) and by supplier and VAT rupee (`InvoiceIndex.agreeing`). Records share them, and memory grows with the number of records and invoices, except in the case named under "Known limits" below. Measured with 50,000 records against 50,000 invoices in a heap of 650 MB (`-Xmx650m`): 0.67 s the first time and 0.33 s after that, with no memory error. Because a key can be shared by chance, `numberFits` also checks the supplier of every invoice that a lookup names. `InvoiceIndexTest` finds two TINs with the same hash and shows that an invoice of the other supplier is never named. An earlier version kept a list for each pair of amounts, which did not help when every record had its own amounts. Now `InvoiceList.agreeing` filters a kept list by the amounts of a record. If the amounts agree with every invoice of the list, which it knows from two checks (the smallest net and VAT left, and the largest net and VAT left), the answer is the list itself, so all such records share it. Other answers are kept only while a budget of 8 places for each invoice lasts, and after that they are made again for each record and forgotten. Only a list that the index keeps is remembered by its identity (`MatchState.namedLists`, the maps of `LeftoverCheck`). The budget changes the speed and never an answer. The price: a month in which many records have amounts that agree with only some of a very long list is slower, because each record walks that list. Measured with 50,000 records against 50,000 invoices in a heap of 650 MB, records numbered `1` with their own amounts: 0.66 s the first time, then 0.26 to 0.29 s. Records numbered `R????Z-1` with their own amounts (found by amount only): 0.79 s, then 0.62 to 0.66 s. No memory error in either.

### Walk through the code

1. `backend/src/main/java/lk/vatmatch/matching/Matcher.java:13` `match` is the whole story in three lines: rounds, leftover check, unrecorded invoices.
2. `backend/src/main/java/lk/vatmatch/matching/MatchState.java` the constant `EARLIEST_FIRST` sorts the records once. Because the claimers of an invoice are added in this order, the first claimer is the earliest.
3. `backend/src/main/java/lk/vatmatch/matching/ThreeRounds.java:30` `sameOrShort` is rounds 1 and 2, because they differ only in the kind of number and the reason. Claims are collected first and settled at the end of the round.
4. `ThreeRounds.java:115` `mistypedOne` is round 3, and `InvoiceIndex.java:198` `firstMistyped` finds its invoice by the one-deletion keys: no mistyped invoice means wait, then check 1 (several agreeing invoices), then check 2 (the number is exactly, or a short form of, another invoice), then the table.
5. `backend/src/main/java/lk/vatmatch/matching/LeftoverCheck.java:32` `decide` has one comment for each line of the table, so a row of the table can be found in the code.
6. `backend/src/main/java/lk/vatmatch/matching/MatchState.java:103` `unclear` counts every invoice, names every invoice for the "not in your records" check, and keeps only the first 20.
7. `backend/src/main/java/lk/vatmatch/matching/NotInYourRecords.java:16` `find` reads the names that `unclear` and the other results recorded, so an invoice beyond the first 20 is not wrongly reported.

### What could go wrong

A beginner marks an invoice as used the moment a record claims it. Then the record that is read first wins, and the same month in another order gives another answer. `theAnswerIsTheSameInAnyOrderAndWithAnyIds` catches it. Another mistake is to break a tie by database id: `onTheSameDateTheSmallerReferenceIsMatchedWhateverTheIds` gives the earlier reference the larger id on purpose. A third is to work out "not in your records" from the first 20 invoices only: `anInvoiceBeyondTheFirst20IsStillNamedSoItIsNotUnrecorded` catches it. Removing check 2 of round 3 is caught by `checkTwoANumberThatIsExactlyAnotherInvoiceMakesItUnclear` and by PV-1008 of the worked examples.

### What was not chosen

An optimal assignment, such as the Hungarian method, would find the pairing with the best total score. It is harder to explain, a record can lose its invoice because of a faraway record, and the reason for each result is no longer one sentence. The rounds give a reason that an accountant can read. A scoring model is the better choice when there are no clean rules and many near misses.

### Five questions an interviewer could ask

1. Why three rounds and not one score? Each round is stricter than the one before and its reason is one sentence. A same number never loses to a guess about a slip.
2. What if two records claim one invoice? The earlier by invoice date, then reference, is Matched and the other is a possible duplicate. In round 3 both are Unclear, because one slip is weak evidence.
3. What if the file is read in another order? Nothing reads the order. A round only sees what was used before it started, and every choice is made by date, reference, number or TIN.
4. What if one supplier has 5,000 invoices of the same amount? A record keeps the first 20 for the screen and counts all of them. The lists are shared between records with the same amounts, so the work is not repeated: the list is built once, the unused ones are worked out once, and its invoices are named once.
5. What if an invoice has been used up by credit notes? It never agrees with anything. A record with its number gets "credit note not deducted" if the record agrees with the full amounts from before the credit notes, and "amounts differ" otherwise.

### Try it yourself

In `ThreeRounds.java`, in `mistypedOne`, change `if (!others.isEmpty()) {` to `if (false && !others.isEmpty()) {`. Run `./mvnw -B -ntp test -Dtest=MatcherExamplesTest` in `backend`. `pv1008HasANumberAndAnAmountThatPointToDifferentInvoices` fails. Undo it with `git restore backend/src/main/java/lk/vatmatch/matching/ThreeRounds.java`.

### Known limits of the speed fixes

Measured on the PC with `-Xmx650m` (the heap of the server), one supplier, one amount unless said otherwise, run twice after start-up. These limits were found in review and are open for Gayashan's decision. They are not accepted. None of them changes a result.

| Shape | Size | Result |
|---|---|---|
| Many different record numbers, each a short form of every invoice (invoices `A-1-B-2-...-H-8-Q????-Z`, records are different choices of those 16 groups followed by `Z`) | 5,000 records and invoices | 10.8 s and 11.3 s, no memory error |
| The same | 20,000 | Out of memory. `numberFits` keeps one list of all invoices for each different record number, so memory grows with the number of different numbers times the number of invoices |
| Records that agree in amount with only about one invoice in ten of a long list (nets spread over Rs 20, records numbered `1`) | 20,000 | 10.1 s and 10.8 s, no memory error |
| The same | 50,000 (the demo limit) | 134 s and 128 s, no memory error. The time grows with the square of the count, and the import holds the company lock all that time, so other imports and approvals get 503 |

The first shape needs thousands of different record numbers that are all short forms of every invoice, which the generator and real files do not make. The second shape does not depend on the numbers at all. It is one supplier with thousands of invoices whose VAT falls within the same few rupees, and records whose amounts agree with only part of them. With VAT at 18 percent, nets spread over about Rs 16 keep the VAT within three buckets, so the ordinary file of a large supplier can come close to it. Both were left as they are because a fix would be a new structure (for example a range index on the amounts) and the lead decided not to start one in this task. The 16-group row is the case that was found in review 3. Its memory would be bounded with the same budget as `InvoiceList.agreeing`.
