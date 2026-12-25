# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. It is not part of CI. Each measurement ran twice to warm up and then five times. The medians, the fastest and the slowest run are below, and all raw times come from `backend/target/speed-result.md`, which the test wrote in that run.

After the timed runs, the test checks the answers, so a fast wrong answer fails. The generated months are compared exactly with the right answers of the generator: for each size the test fixes the number of records that should match, the number matched to the right invoice, and the number of wrong matches, counted as the evaluation's `Judge` counts them. A match is wrong if it names another invoice, or if the right answer is "amount differs", "not reported", "no match" or "possible duplicate", and also if one record of a duplicate pair names a wrong invoice. The invoices have their credit notes taken off, as in the evaluation. The one-supplier cases are checked for the reason of every record, and for 5,000 possible invoices in the "fit no invoice" case. The import is checked for exact counts of results, invoices and credit notes. The test does not check a target, so a miss is a number here and not a failed test.

| | |
|---|---|
| Commit | e5367f5 (VM-49 test change, no uncommitted changes). The matcher is the one of main at 86ba067, after VM-48. |
| Date | 2026-12-25 |
| Processor | 12th Gen Intel Core i7-12650H, 10 cores, 16 logical processors |
| Memory | 15.7 GB |
| Operating system | Windows 11 Home Single Language 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7, in a Docker container (Docker 29.9.2) with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile). The final evaluation seeds 9001 to 9064 were not used. |
| Other work on the PC | Checked before the run: no `java` process, no container running, no build. Docker Desktop itself and some idle desktop programs were open. The lead started nothing during the run. I did not watch the machine during the run. |

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 16 | 12 | 23 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 57 | 50 | 82 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 109 | 95 | 113 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 226 | 173 | 248 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 15 | 11 | 18 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers that fit no invoice | 28 | 25 | 55 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers one changed letter from every invoice | 28 | 23 | 32 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, equal numbers, no amount fits | 22 | 21 | 23 | under 1,000 ms | yes |
| Matching alone (extra) | 5,000 records numbered INV-2, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (round 3) | 17 | 14 | 18 | none | not applicable |
| Matching alone (extra) | 5,000 records numbered INV-1, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (rounds 1 and 2) | 3,272 | 3,128 | 3,422 | none | not applicable |
| Import and match supplier files through the API | one zip of 5,000 files, 5,200 purchase records uploaded before | 2,579 | 2,477 | 2,712 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 184 | 180 | 188 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,420 matched records left by the import above | 182 | 176 | 184 | none | not applicable |

All five measured runs in milliseconds, in order, copied from `backend/target/speed-result.md`:

- 1,000 records: 23, 21, 16, 12, 14
- 5,000 records: 82, 70, 57, 55, 50
- 10,000 records: 109, 109, 95, 99, 113
- 20,000 records: 226, 230, 248, 213, 173
- one supplier, one amount, equal numbers: 17, 11, 15, 11, 18
- one supplier, one amount, numbers that fit no invoice: 26, 55, 29, 28, 25
- one supplier, one amount, one changed letter from every invoice: 26, 23, 29, 28, 32
- one supplier, one amount, equal numbers, no amount fits: 22, 22, 21, 22, 23
- INV-2 records against 5,000 raw numbers of INV|1: 14, 17, 17, 17, 18
- INV-1 records against 5,000 raw numbers of INV|1: 3419, 3422, 3128, 3157, 3272
- supplier zip import (5,000 files): 2571, 2712, 2601, 2579, 2477
- approve 4,420 records: 176, 182, 177, 184, 184
- approve 5,000 records: 180, 184, 182, 186, 188

## What the numbers mean

- **Every target is met.** The one that was missed before VM-48 (5,000 records of one supplier with numbers that fit no invoice) now takes a median of 28 ms.
- **One case is slow and has no target.** 5,000 records numbered INV-1 against 5,000 different raw numbers that all tidy to INV|1 take a median of 3,272 ms (fastest 3,128 ms). Q3 names no target for this shape, so the row is reported as it is. The same shape with INV-2 takes 17 ms. By the rules of "Check what is left", each INV-1 record fits several unused invoices and is Unclear, which is what the test checks.
- **No sudden jump with size, but the times are higher than in the earlier measurement.** From 1,000 to 20,000 records the time grows from 16 to 226 ms. Per 1,000 records it is 16, 11.4, 10.9 and 11.3 ms. The earlier page gave 11 to 76 ms for the same sizes. Two things changed: the matcher (VM-48) and the test (the invoices now have their credit notes taken off). I did not measure which one caused the difference, and I did not check whether the machine was slower that day.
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

The one wrong match at 5,000 records is a record whose right answer is "not reported" and that was matched as a mistyped number. The first version of the check counted only matches to another invoice and gave 12, 49, 108 and 211 wrong matches when credit notes were left out of the invoices. That showed that the old check could not see a match to a record that should not match. With the credit notes taken off the invoices again, in the test, the check failed on the first size (12 wrong matches instead of 0).

## What was not done or is weaker than it looks

- The generated months leave credit notes out as separate invoices, and take their amounts off the invoice they name, as the evaluation does. The API rows use the real import with credit notes (48 credit notes and 4,952 invoices in the 5,000 files).
- The zip holds the first 5,000 of the 5,052 files of a generated month of 5,200 records. The matching-alone rows with 5,000 records have 5,000 generated records, so the import row has 200 more records than the matching rows.
- Times are rounded to whole milliseconds in the report.
- Matching alone ran in the same Java process as the Spring application and the test, after the application had started. The application was idle at that time.
- One run of the whole measurement was made on this commit. The spread between days is not known.
- PostgreSQL ran with `fsync=off`, as in the tests. A production-like setting would make saving slower, so the import and approval numbers are not a statement about a deployed system.
