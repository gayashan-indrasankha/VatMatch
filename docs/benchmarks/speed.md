# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. It is not part of CI. Each measurement ran twice to warm up and then five times. The medians, the fastest and the slowest run are below, and all raw times come from `backend/target/speed-result.md`, which the test wrote in that run.

After the timed runs, the test checks the answers, so a fast wrong answer fails. The generated months are compared exactly with the right answers of the generator: for each size the test fixes the number of records that should match, the number matched to the right invoice, and the number of wrong matches, counted as the evaluation's `Judge` counts them. A match is wrong if it names another invoice, or if the right answer is "amount differs", "not reported", "no match" or "possible duplicate", and also if one record of a duplicate pair names a wrong invoice. The invoices have their credit notes taken off, as in the evaluation. The one-supplier cases are checked for the reason of every record, and for 5,000 possible invoices in the "fit no invoice" case. The import is checked for exact counts of results, invoices and credit notes. The test does not check a target, so a miss is a number here and not a failed test.

| | |
|---|---|
| Commit | 978bcb1 (no uncommitted changes). The matcher is the one of main at 86ba067, after VM-48. |
| Date | 2026-12-26 |
| Processor | 12th Gen Intel Core i7-12650H, 10 cores, 16 logical processors |
| Memory | 15.7 GB |
| Operating system | Windows 11 Home Single Language 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7, in a Docker container (Docker 29.9.2) with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile). The final evaluation seeds 9001 to 9064 were not used. |
| Other work on the PC | Before the run: no `java` process and no container. A PowerShell loop read the CPU time of every process every 30 seconds from 00:37:14 to 00:39:14 (5 samples, covering the whole run). It ran without administrator rights, so it could not read the CPU of about 160 processes in each sample (810 of the 1,783 rows have no value). These include the virus scanner (`MsMpEng`, `MpDefenderCoreService`), `SearchIndexer`, `System`, `Memory Compression`, every `svchost` and `vmmemWSL`, the virtual machine in which the test's PostgreSQL ran. So this check says nothing about them, and the run is quiet only as far as the readable processes show. Of the processes that could be read, the `java` process of the build (id 31188) used 36.2 CPU-seconds in one 30 second step, from 00:38:14 to 00:38:44. The busiest other one was `EpicGamesLauncher` with 2.6 CPU-seconds in total and at most 1.0 in one step. Next were `com.docker.backend` (1.9 in total, at most 1.0 in a step), `ServiceHub.Helper`, `explorer`, `WindowsTerminal` and a command-line program (all at most 0.6 in a step). None of them came near 2 CPU-seconds in 30 seconds. A step of 30 seconds cannot see a process that starts and ends between two samples. The lead started nothing. The samples are not kept in the repository. |

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 11 | 9 | 17 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 41 | 35 | 52 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 73 | 41 | 83 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 153 | 91 | 157 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 9 | 8 | 20 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers that fit no invoice | 19 | 13 | 24 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers one changed letter from every invoice | 20 | 19 | 20 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, equal numbers, no amount fits | 13 | 9 | 16 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-2, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (round 3) | 11 | 7 | 13 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-1, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (rounds 1 and 2) | 1,849 | 1,805 | 1,954 | under 1,000 ms | **NO, missed** |
| Import and match supplier files through the API | one zip of 5,000 files, 5,200 purchase records uploaded before | 2,333 | 2,222 | 2,389 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 177 | 172 | 180 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,420 matched records left by the import above | 173 | 172 | 176 | none | not applicable |

All five measured runs in milliseconds, in order, copied from `backend/target/speed-result.md`:

- 1,000 records: 9, 17, 15, 11, 9
- 5,000 records: 41, 39, 52, 42, 35
- 10,000 records: 73, 75, 60, 83, 41
- 20,000 records: 153, 126, 157, 91, 157
- one supplier, one amount, equal numbers: 9, 9, 8, 20, 8
- one supplier, one amount, numbers that fit no invoice: 19, 18, 20, 24, 13
- one supplier, one amount, one changed letter from every invoice: 20, 19, 20, 20, 20
- one supplier, one amount, equal numbers, no amount fits: 11, 9, 13, 14, 16
- INV-2 records against 5,000 raw numbers of INV|1: 12, 11, 13, 7, 8
- INV-1 records against 5,000 raw numbers of INV|1: 1954, 1905, 1805, 1849, 1807
- supplier zip import (5,000 files): 2333, 2389, 2373, 2222, 2234
- approve 4,420 records: 176, 172, 173, 173, 173
- approve 5,000 records: 177, 180, 172, 176, 179

## What the numbers mean

- **One target is missed.** 5,000 records numbered INV-1 against 5,000 different raw numbers of one supplier that all tidy to INV|1 take a median of 1,849 ms (fastest 1,805 ms, slowest 1,954 ms) against a target of under 1,000 ms. This shape belongs to Q3's row "5,000 records of one supplier with one amount". The target stays. By the rules of "Check what is left", each INV-1 record fits several unused invoices and is Unclear, which the test checks. VM-53 is to fix the matcher.
- **The other shapes of that row meet it.** The same shape with INV-2 (round 3) takes 11 ms, and the four earlier shapes take 9, 19, 20 and 13 ms. The shape with numbers that fit no invoice took 1,367 ms before VM-48.
- **No sudden jump with size.** From 1,000 to 20,000 records the time grows from 11 to 153 ms. Per 1,000 records it is 11, 8.2, 7.3 and 7.7 ms. The page before VM-48 gave 11 to 76 ms for the same sizes, so the larger sizes are slower than then (the invoices now have their credit notes taken off, and the matcher changed in VM-48). I did not measure which of the two causes it.
- **Runs differ between sessions.** The INV-1 median was 3,096 ms in an earlier run on this code with a busy desktop program (about 1.9 processors) and is 1,849 ms in this run with a quiet PC. The 20,000 record median was 226, 197 and 153 ms in three runs. Compare numbers only from one page.
- **Matching is a small part of the import.** The 2.3 seconds of the supplier import include reading and checking 5,000 XML files, saving them, and matching 5,200 records.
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
- Three whole measurements were made on this matcher (the two earlier ones had a busy desktop program or a different test layout). Only this one was made on a quiet PC. The spread between days is not known.
- PostgreSQL ran with `fsync=off`, as in the tests. A production-like setting would make saving slower, so the import and approval numbers are not a statement about a deployed system.
