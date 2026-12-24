# Matching: comparing numbers and amounts (R6)

This note covers the first part of the matcher: tidying an invoice number, saying how two numbers relate, and saying whether two pairs of amounts agree. The rounds and the leftover table come in later tasks and will be added here.

## The problem

A shop owner types `26oct-col-125` into the books. The supplier reported `26OCT_COL_00125`. A person sees at once that this is the same invoice, but a plain text comparison says "different". The opposite mistake is worse: if the program says "same" for two invoices that only look alike, it approves a wrong VAT claim.

## The idea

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

## Walk through the code

1. `backend/src/main/java/lk/vatmatch/matching/InvoiceNumber.java:29` `tidy` walks the text once. Only the ASCII letters and digits make groups. Everything else, such as `é` or a Sinhala letter, only ends a group, so the result is the same on every computer.
2. `InvoiceNumber.java:78` `kindAgainst` asks the three questions in order: same, short form, one slip. The order matters because a number that is the same must not be called a short form.
3. `InvoiceNumber.java:95` `isShortFormOf` checks the last group first, then walks both lists from the end once. It never goes back, so the work grows with the length of the numbers only.
4. `InvoiceNumber.java:117` `isOneSlipFrom` needs the same number of groups and exactly one group that differs. A second differing group ends the check at once.
5. `InvoiceNumber.java:137` `isOneSlip` is the drawing above in code.
6. `backend/src/main/java/lk/vatmatch/matching/Amounts.java:17` `agree` puts "something is left" before the distance test. Without it, a record of Rs 0.90 would agree with an invoice that has Rs 0.00 left.

Two decisions that the design does not state, which the tests keep: a number with no letter and no digit matches nothing, not even another empty one. And the slip is judged on the tidied groups, so `00152` is first `152`.

## What could go wrong

A beginner turns both numbers to upper case with `toUpperCase()`. Then the answer depends on the computer. In a Turkish locale, `"inv".toUpperCase()` gives `İNV` with a dotted capital I, which is no longer in A to Z. Also `ß` becomes `SS` in every locale, which makes a group longer than the text that was typed. `lettersAndDigitsOutsideTheAsciiRangesOnlySeparate` catches it. Another mistake is `Character.isDigit`, which accepts full-width digits. The same test catches it. Forgetting the "nothing left" rule is caught by `neverAgreeWhenNothingIsLeft`.

## What was not chosen

The edit distance over the whole number accepts slips anywhere, also in the date part. Plain Levenshtein counts a swap of two neighbours as two steps, so it would reject `152` against `125`. Damerau-Levenshtein counts a swap as one. With a limit that grows with the length of the number, a long number also accepts several slips. The design wants at most one slip, in one group, which is stricter. Edit distance is the better choice when numbers have no structure and a wrong match costs little.

## Five questions an interviewer could ask

1. Why are the groups split at letter and digit borders? So `INV9913` and `INV-9913` become the same groups, and so a short form can leave out a whole group.
2. Why does the short form need the last group to be equal? The last group is the running number. Without it, `26` would be a short form of every invoice of that day.
3. What if the supplier reports `A-1` and `A-01`? Both tidy to `A / 1`. They look the same to the matcher, which is why the later rules need a plain character order to choose between them.
4. What if two groups each have one slip? It is not Mistyped, because one slip is already weak evidence and two would be guessing.
5. What if an invoice has Rs 0.00 left and the record is Rs 0.00? They do not agree. Nothing is left to claim.

## Try it yourself

In `Amounts.java`, change `<= 0` in `near` to `< 0`. `exactlyOneRupeeAwayStillAgrees` should fail. Undo it with `git restore backend/src/main/java/lk/vatmatch/matching/Amounts.java`.
