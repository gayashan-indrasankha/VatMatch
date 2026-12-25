# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. It is not part of CI. Each measurement ran twice to warm up and then five times. The medians, the fastest and the slowest run are below, and all raw times come from `backend/target/speed-result.md`, which the test wrote in that run.

After the timed runs, the test checks the answers, so a fast wrong answer fails. The generated months are compared exactly with the right answers of the generator: for each size the test fixes the number of records that should match, the number matched to the right invoice, and the number of wrong matches, counted as the evaluation's `Judge` counts them. A match is wrong if it names another invoice, or if the right answer is "amount differs", "not reported", "no match" or "possible duplicate", and also if one record of a duplicate pair names a wrong invoice. The invoices have their credit notes taken off, as in the evaluation. The one-supplier cases are checked for the reason of every record, and for 5,000 possible invoices in the "fit no invoice" case. The import is checked for exact counts of results, invoices and credit notes. The test does not check a target, so a miss is a number here and not a failed test.

| | |
|---|---|
| Commit | 1b7a839 (no uncommitted changes). The matcher is the one of main at 86ba067, after VM-48. |
| Date | 2026-12-25 |
| Processor | 12th Gen Intel Core i7-12650H, 10 cores, 16 logical processors |
| Memory | 15.7 GB |
| Operating system | Windows 11 Home Single Language 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7, in a Docker container (Docker 29.9.2) with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile). The final evaluation seeds 9001 to 9064 were not used. |
| Other work on the PC | Before the run: no `java` process and no container. Not a quiet machine: one other desktop program (process id 46412) used 19.0 CPU-seconds in a 10 second window before the run (about 1.9 of 16 logical processors). The check during the run was one 10 second window from 23:29:18, near the start of the run, and the same program used 18.8 CPU-seconds in it. The second-busiest processes used 1.03 CPU-seconds before the run and 0.44 during it (the Java process of the test used 14.3 CPU-seconds in that window). I did not start or stop the busy program, so the numbers below were measured with it busy. Each check read the CPU time of every process twice, ten seconds apart, with `Get-Process`. The lead started nothing. This is the record of the run on 1b7a839 and is replaced after the quiet run. |

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 16 | 14 | 19 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 60 | 48 | 79 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 102 | 85 | 133 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 197 | 139 | 230 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 17 | 16 | 41 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers that fit no invoice | 31 | 28 | 35 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers one changed letter from every invoice | 22 | 20 | 30 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, equal numbers, no amount fits | 17 | 14 | 20 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-2, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (round 3) | 16 | 12 | 19 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-1, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (rounds 1 and 2) | 3,096 | 3,053 | 3,286 | under 1,000 ms | **NO, missed** |
| Import and match supplier files through the API | one zip of 5,000 files, 5,200 purchase records uploaded before | 2,562 | 2,456 | 2,727 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 181 | 176 | 187 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,420 matched records left by the import above | 174 | 173 | 178 | none | not applicable |

All five measured runs in milliseconds, in order, copied from `backend/target/speed-result.md`:

- 1,000 records: 15, 17, 19, 14, 16
- 5,000 records: 79, 66, 59, 48, 60
- 10,000 records: 133, 100, 102, 102, 85
- 20,000 records: 157, 230, 197, 139, 203
- one supplier, one amount, equal numbers: 17, 20, 16, 16, 41
- one supplier, one amount, numbers that fit no invoice: 35, 31, 28, 31, 35
- one supplier, one amount, one changed letter from every invoice: 30, 28, 20, 21, 22
- one supplier, one amount, equal numbers, no amount fits: 18, 20, 17, 14, 14
- INV-2 records against 5,000 raw numbers of INV|1: 16, 12, 14, 19, 16
- INV-1 records against 5,000 raw numbers of INV|1: 3096, 3286, 3089, 3053, 3122
- supplier zip import (5,000 files): 2668, 2542, 2562, 2727, 2456
- approve 4,420 records: 178, 174, 173, 174, 175
- approve 5,000 records: 177, 176, 187, 181, 181

## What the numbers mean

- **One target is missed.** 5,000 records numbered INV-1 against 5,000 different raw numbers of one supplier that all tidy to INV|1 take a median of 3,096 ms (fastest 3,053 ms) against a target of under 1,000 ms. This shape belongs to Q3's row "5,000 records of one supplier with one amount". The target stays. By the rules of "Check what is left", each INV-1 record fits several unused invoices and is Unclear, which the test checks. VM-51 is to fix the matcher.
- **The other shapes of that row meet it.** The same shape with INV-2 (round 3) takes 16 ms, and the four earlier shapes take 17, 31, 22 and 17 ms. The shape with numbers that fit no invoice took 1,367 ms before VM-48.
- **No sudden jump with size, but the times are higher than in the earlier measurement.** From 1,000 to 20,000 records the time grows from 16 to 197 ms. Per 1,000 records it is 16, 12, 10.2 and 9.9 ms. The page before VM-48 gave 11 to 76 ms for the same sizes. Two things changed: the matcher (VM-48) and the test (the invoices now have their credit notes taken off). I did not measure which one caused the difference. The first measurement on this commit family gave 226 ms for 20,000 records, so the two runs differ by about 13 to 15%.
- **Matching is a small part of the import.** The 2.6 seconds of the supplier import include reading and checking 5,000 XML files, saving them, and matching 5,200 records.
- **Approval** of 5,000 records took about 0.18 seconds. Only the request is timed. Reading the list of ids before it is not included.

## Exact answers of the generated months

Seed 31001, counted as the evaluation's `Judge` counts. These numbers are fixed in the test.

| Records | Should match | Matched to the right invoice | Wrong matches |
|---|---|---|---|
| 1,000 | 873 | 860 | 0 |
| 5,000 | 4,367 | 4,330 | 1 |
| 10,000 | 8,729 | 8,633 | 0 |
| 20,000 | 17,349 | 17,092 | 0 |

The one wrong match at 5,000 records is a record whose right answer is "not reported" and that was matched as a mistyped number.

How the check was seen failing: with the credit notes left out of the invoices again, the check failed at the first size (12 wrong matches instead of 0). While writing the check, the same rule gave 12, 49, 108 and 211 wrong matches for the four sizes with the credit notes left out. Those four numbers come from one trial run that I did not repeat, and they are not from the old check. How many the old check counted was not measured. A fast test, `AnswerTallyTest`, also checks the rule on single records: with the clause "the right answer allows a match" removed, two of its four tests fail.

## What was not done or is weaker than it looks

- The generated months leave credit notes out as separate invoices, and take their amounts off the invoice they name, as the evaluation does. The API rows use the real import with credit notes (48 credit notes and 4,952 invoices in the 5,000 files).
- The zip holds the first 5,000 of the 5,052 files of a generated month of 5,200 records. The matching-alone rows with 5,000 records have 5,000 generated records, so the import row has 200 more records than the matching rows.
- Times are rounded to whole milliseconds in the report.
- Matching alone ran in the same Java process as the Spring application and the test, after the application had started. The CPU use of the process is in the first table.
- Two whole measurements were made on nearly the same code (the first at commit e5367f5, with a different test class layout and the same matcher). The spread between days is not known.
- PostgreSQL ran with `fsync=off`, as in the tests. A production-like setting would make saving slower, so the import and approval numbers are not a statement about a deployed system.
