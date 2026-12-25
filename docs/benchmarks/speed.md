# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. It is not part of CI. Each measurement ran twice to warm up and then five times. The medians, the fastest and the slowest run are below. The test checks that every answer is right (status, counts), but it does not check a target, so a miss is a number here and not a failed test.

| | |
|---|---|
| Commit | c53f1697719511ab8ae239341f37428b8608d8bf (no uncommitted changes) |
| Date | 2026-12-25 |
| Processor | 12th Gen Intel Core i7-12650H, 10 cores, 16 logical processors |
| Memory | 15.7 GB |
| Operating system | Windows 11 Home Single Language 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7, in a Docker container (Docker 29.9.2) with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile). The final evaluation seeds 9001 to 9064 were not used. |
| Other work on the PC | None. The lead started no other engineer or reviewer during the run. |

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 7 | 7 | 12 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 24 | 23 | 37 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 40 | 35 | 44 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 60 | 57 | 70 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 9 | 5 | 13 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers that fit no invoice | 1,288 | 1,167 | 1,441 | under 1,000 ms | **NO, missed** |
| Import and match supplier files through the API | one zip of 4,909 files, 5,000 purchase records uploaded before | 2,584 | 2,459 | 2,584 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 187 | 181 | 190 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,365 matched records left by the import above | 180 | 176 | 186 | none | not applicable |

All measured runs in milliseconds, in order:

- 1,000 records: 12, 7, 7, 10, 7
- 5,000 records: 31, 37, 23, 23, 24
- 10,000 records: 44, 40, 35, 43, 37
- 20,000 records: 70, 60, 57, 60, 64
- one supplier, one amount, equal numbers: 10, 9, 5, 13, 8
- one supplier, one amount, numbers that fit no invoice: 1441, 1288, 1167, 1272, 1359
- supplier zip import: 2584, 2534, 2584, 2459, 2584
- approve 4,365 records: 180, 180, 176, 184, 186
- approve 5,000 records: 181, 189, 187, 190, 184

## What the numbers mean

- **One target is missed.** Five thousand records of one supplier with one amount, where no record number fits an invoice, take a median of 1,288 ms against a target of under 1,000 ms. Every run was above 1,000 ms (fastest 1,167 ms). The same size with equal numbers takes 9 ms. The target text does not say which numbers the 5,000 records have, so both are shown. The slow one is the case where every record could be every invoice, which is the worst case of `MatcherSpeedTest`. The target stays as it is.
- **No sudden jump with size.** From 1,000 to 20,000 records the time grows from 7 to 60 ms. Per 1,000 records it is 7, 4.8, 4.0 and 3.0 ms, so it does not grow faster than the size.
- **Matching is a small part of the import.** The 2.6 seconds of the supplier import include reading and checking 4,909 XML files, saving them, and matching 5,000 records.
- **Approval** of 5,000 records took about 0.19 seconds. The time of the request alone is measured. Reading the list of ids before it is not included.

## What was not done or is weaker than it looks

- The generated months leave credit notes out of the matching-alone rows, so those rows use only invoices. The API rows use the real import with credit notes.
- The month for the API rows has 4,909 supplier files, not exactly 5,000. A zip may hold 5,000 files at most.
- Times are rounded to whole milliseconds in the report, and the raw times were not saved. Three of the five import runs show 2,584 ms. That can be chance, and it was not checked further.
- Matching alone ran in the same Java process as the Spring application and the test, after the application had started. The application was idle at that time. A separate process could give slightly different small numbers.
- One run of the whole measurement was made. Another run on another day was not made, so the spread between runs of the whole measurement is not known.
- PostgreSQL ran with `fsync=off`, as in the tests. A production-like setting would make saving slower, so the import and approval numbers are not a statement about a deployed system.
