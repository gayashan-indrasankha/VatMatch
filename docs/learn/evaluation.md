# Comparing four matching methods (Q1, Q2, Q6)

## The problem

A shop owner asks: "How many of my purchase records does the program match?" That question is a trap. A program that matches everything to the nearest invoice answers "all of them", and it is wrong in one record out of eight. VatMatch therefore asks how many records are matched without a mistake, and compares itself with three simpler methods on months where the right answer is known.

## The idea

A generator writes a month and, for every record, the right answer. Four methods get the same records and invoices. A judge compares what they said with the right answers.

| Method | What it does | What it costs you |
|---|---|---|
| Exact | Text, net and VAT equal | Misses every record written differently |
| Normalized | Tidied number, amounts within Rs 1.00 | Misses short forms and slips, rarely wrong |
| Broad heuristic | Best similarity score at least 0.6 | Finds more, and is wrong often |
| VatMatch's rules | Three rounds and a check of what is left | Leaves doubtful records to a person |

Three numbers decide: wrong matches divided by automatic matches (Q1, at most 0.1%), the share of true matches that were found (Q2, at least 97%), and the exact 95% limit for the wrong rate, because "none seen" never means "none exist".

## Walk through the code

1. `backend/src/test/java/lk/vatmatch/evaluation/Evaluation.java:31` runs a plan. Months run in parallel, but counts are only added up afterwards, so the order of finishing cannot change them (Q6).
2. `backend/src/test/java/lk/vatmatch/evaluation/Baselines.java:92` is the shared skeleton of the three simple methods: find every pair that fits, sort the best first, give each invoice once. The sort at line 127 is the rule "best scores first, then the earliest record".
3. `backend/src/test/java/lk/vatmatch/evaluation/Judge.java:16` compares one method with the right answers. Line 30 is the definition of a correct match: the right invoice, and an answer that allows a match.
4. `backend/src/test/java/lk/vatmatch/evaluation/Stats.java:13` finds the highest real rate that still has a 5% chance of showing what was seen. It adds probabilities as logarithms, because 320,000 records would round them to zero.
5. `backend/src/test/java/lk/vatmatch/evaluation/Plan.java:65` chooses the seeds. A trial run must start at seed 1 to 37, so that it stays inside seeds 1 to 100, and the final seeds 9001 to 9064 only work with `-Dfinal`.

`Properties.java:22` also checks four things for VatMatch's rules in every month: one result for each record, no invoice used twice, the same answer in any order, and no change to other records when half of the matched ones are approved.

## What could go wrong

A beginner counts "matched" and calls it success. The test `countsEveryAutomaticMatchOfARecordThatHasNoInvoiceAsWrong` feeds the judge a method that matches everything and requires it to be called wrong.

The other mistake is a limit that nothing can reach. The small evaluation is checked by breaking the rules on purpose: with the amount tolerance at Rs 5,000 `keepsVatMatchWithinTheLimitsOfTheSmallEvaluation` fails. A small break, such as removing one check of round 3, does not fail it. Its limit is wide on purpose, because a few thousand records vary by chance. Only the full evaluation sees that kind of change.

## What was not chosen

- Comparing only on the real sample files: 12 records say nothing about rates.
- Tuning the baselines until they look reasonable: they are defined in `docs/quality.md` before any result, so nobody can tune a method to lose.
- A bigger single run: 64 months of 5,000 records from different seeds show how much the result moves from month to month, which one huge month hides.

## Five questions an interviewer could ask

1. Why not report accuracy? Because most records are easy, and the interesting number is how many automatic matches are wrong.
2. Why the exact 95% limit? With 0 mistakes in n matches, the real rate can still be about 3 divided by n.
3. What if the generator makes the same mistake as the rules? Then the evaluation shows a good number that means little. This is why `qa-engineer` wrote the generator without using the matching package, and why it includes records that the rules cannot solve.
4. What if the final seeds miss Q1? The result is published as it is, or the rules change and new seeds are used. The numbers are never re-run until they pass.
5. What if two runs give different counts? Then something depends on order or time. `givesTheSameCountsOnASecondRun` fails.

## Try it yourself

In `backend/src/main/java/lk/vatmatch/matching/Amounts.java` change the tolerance `new BigDecimal("1.00")` to `"5000.00"`. Run `./mvnw test -Dtest=EvaluationTest`. `keepsVatMatchWithinTheLimitsOfTheSmallEvaluation` should fail with 230 wrong of 6,948 automatic matches, about 33 in 1,000. Undo it with `git restore backend/src/main/java/lk/vatmatch/matching/Amounts.java`.
