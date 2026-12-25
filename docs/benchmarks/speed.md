# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. It is not part of CI. Each measurement ran twice to warm up and then five times. The medians, the fastest and the slowest run are below, and all raw times come from `backend/target/speed-result.md`, which the test wrote in that run.

After the timed runs, the test checks the answers, so a fast wrong answer fails. The generated months are compared with the right answers of the generator (at least 95% of the records that should match are matched to the right invoice, and at most 0.5% are matched wrongly). The one-supplier cases are checked for the reason of every record, and for 5,000 possible invoices in the "fit no invoice" case. The import is checked for exact counts of results, invoices and credit notes. The test does not check a target, so a miss is a number here and not a failed test. With the matcher changed to see no invoices, all three tests failed.

| | |
|---|---|
| Commit | 2f78b4c8e583b5d462485cd50ed0a803fc692940 (no uncommitted changes) |
| Date | 2026-12-25 |
| Processor | 12th Gen Intel Core i7-12650H, 10 cores, 16 logical processors |
| Memory | 15.7 GB |
| Operating system | Windows 11 Home Single Language 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7, in a Docker container (Docker 29.9.2) with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile). The final evaluation seeds 9001 to 9064 were not used. |
| Other work on the PC | None. The lead started no other agent during the run. |

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 11 | 7 | 14 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 31 | 26 | 41 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 45 | 40 | 49 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 76 | 68 | 80 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 7 | 7 | 8 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers that fit no invoice | 1,367 | 1,316 | 1,687 | under 1,000 ms | **NO, missed** |
| Matching alone | 5,000 records of one supplier, one amount, numbers one changed letter from every invoice | 686 | 613 | 811 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, equal numbers, no amount fits | 7 | 5 | 7 | under 1,000 ms | yes |
| Import and match supplier files through the API | one zip of 5,000 files, 5,200 purchase records uploaded before | 2,558 | 2,506 | 2,743 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 190 | 185 | 193 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,420 matched records left by the import above | 182 | 178 | 185 | none | not applicable |

All five measured runs in milliseconds, in order, copied from `backend/target/speed-result.md`:

- 1,000 records: 13, 14, 11, 7, 7
- 5,000 records: 38, 28, 26, 41, 31
- 10,000 records: 49, 45, 48, 45, 40
- 20,000 records: 68, 68, 80, 78, 76
- one supplier, one amount, equal numbers: 8, 8, 7, 7, 7
- one supplier, one amount, numbers that fit no invoice: 1538, 1687, 1367, 1316, 1361
- one supplier, one amount, one changed letter from every invoice: 658, 690, 613, 811, 686
- one supplier, one amount, equal numbers, no amount fits: 6, 5, 7, 7, 7
- supplier zip import (5,000 files): 2558, 2743, 2507, 2619, 2506
- approve 4,420 records: 185, 182, 183, 182, 178
- approve 5,000 records: 191, 190, 193, 189, 185

## What the numbers mean

- **One target is missed.** Five thousand records of one supplier with one amount, where no record number fits an invoice, take a median of 1,367 ms against a target of under 1,000 ms. Every run was above 1,000 ms (fastest 1,316 ms). The first measurement of the earlier commit gave 1,288 ms, so the miss is the same in two runs. The target text does not say which numbers the 5,000 records have, so four cases are shown. Of the four, this one is the slowest, and the "one changed letter" case is second with 686 ms. The target stays as it is.
- **No sudden jump with size.** From 1,000 to 20,000 records the time grows from 11 to 76 ms. Per 1,000 records it is 11, 6.2, 4.5 and 3.8 ms, so it does not grow faster than the size.
- **Matching is a small part of the import.** The 2.6 seconds of the supplier import include reading and checking 5,000 XML files, saving them, and matching 5,200 records.
- **Approval** of 5,000 records took about 0.19 seconds. Only the request is timed. Reading the list of ids before it is not included.

## What was not done or is weaker than it looks

- The generated months leave credit notes out of the matching-alone rows, so those rows use only invoices. The API rows use the real import with credit notes (48 credit notes and 4,952 invoices in the 5,000 files).
- The zip holds the first 5,000 of the 5,052 files of a generated month of 5,200 records. The matching-alone rows with 5,000 records have 5,000 generated records, so the import row has 200 more records than the matching rows.
- Times are rounded to whole milliseconds in the report.
- Matching alone ran in the same Java process as the Spring application and the test, after the application had started. The application was idle at that time.
- One run of the whole measurement was made on this commit. The spread between days is not known.
- PostgreSQL ran with `fsync=off`, as in the tests. A production-like setting would make saving slower, so the import and approval numbers are not a statement about a deployed system.
