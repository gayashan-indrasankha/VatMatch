# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. It is not part of CI. Each measurement ran twice to warm up and then five times. This page is the measurement after VM-53, the task that fixed the matcher for many invoices with one tidied number (the missed target of the page before). The medians, the fastest and the slowest run are below, and all raw times come from `backend/target/speed-result.md`, which the test wrote in that run.

After the timed runs, the test checks the answers, so a fast wrong answer fails. The generated months are compared exactly with the right answers of the generator: for each size the test fixes the number of records that should match, the number matched to the right invoice, and the number of wrong matches, counted as the evaluation's `Judge` counts them. A match is wrong if it names another invoice, or if the right answer is "amount differs", "not reported", "no match" or "possible duplicate", and also if one record of a duplicate pair names a wrong invoice. The invoices have their credit notes taken off, as in the evaluation. The one-supplier cases are checked for the reason of every record, and for 5,000 possible invoices in the "fit no invoice" case. The import is checked for exact counts of results, invoices and credit notes. The test does not check a target, so a miss is a number here and not a failed test.

| | |
|---|---|
| Commit | 1e7c3ce (no uncommitted changes), main after the merge of VM-53. The matcher is the one of VM-53. |
| Date | 2026-12-26 |
| Processor | 12th Gen Intel Core i7-12650H, 10 cores, 16 logical processors |
| Memory | 15.7 GB |
| Operating system | Windows 11 Home Single Language 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7, in a Docker container (Docker 29.9.2) with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile). The final evaluation seeds 9001 to 9064 were not used. |
| Other work on the PC | Before the run: no `java` process and no container. A watcher started at 10:38:10, seven seconds before the build, and sampled every 3 seconds until 10:39:32 (28 samples, the whole run). In each sample it read the total processor time of the system (counter `\Processor(_Total)\% Processor Time`, 16 logical processors) and the CPU seconds of every process it could read, and kept the five largest per interval. It ran without administrator rights, so the processes it cannot read (most `svchost` processes, the virus scanner, `System`, and `vmmemWSL`, the virtual machine in which the test's PostgreSQL ran) are only seen through the total. The total minus the readable `java` processes is the "other" column below. The raw samples are not in the repository. They are in the scratch folder `C:\Users\gayas\AppData\Local\Temp\claude\s\372807419016\scratchpad\vm54` (`total.csv`, `top.csv`, `watch.ps1`, `mvn.log`). Result: the system total was 3 to 4 percent before the build and 2 to 7 percent after it. The Maven process (id 17164, compiling) used 8 to 15 CPU-seconds per 3 seconds from 10:38:22 to 10:38:34. At 10:38:37 and 10:38:40, while the PostgreSQL container started, the total was 12.6 and 16.3 CPU-seconds and the readable `java` only 0.8 and 0.6, so about 12 and 16 CPU-seconds were used by processes that could not be read, most likely the container virtual machine. The timed part began after "Started SpeedIT" at 10:38:46. From then on, the test process started by failsafe (id 40608) used 8.8, 11.6, 5.7, 2.9, 2.5, 1.7 and then 1.0 CPU-seconds or less per interval. The total minus that process was between 1.4 and 4.6 CPU-seconds per 3-second interval (at most about 1.5 processors, 10 percent of the machine), with the largest values from 10:38:56 to 10:39:17, when PostgreSQL did the import and the approvals. Among readable processes other than `java`, the largest in any interval was `com.docker.backend` with 0.66 CPU-seconds (at 10:38:40, during the container start), then `explorer` (at most 0.09) and a command-line program, none above 0.2. The assistant that ran the measurement had a process with at most 0.17 CPU-seconds per interval. I cannot say which unreadable process used the remaining CPU, and a process that starts and ends between two samples of 3 seconds is not seen. The lead started nothing. |

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 12 | 9 | 19 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 47 | 43 | 57 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 71 | 53 | 115 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 141 | 115 | 177 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 9 | 8 | 9 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers that fit no invoice | 18 | 16 | 35 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers one changed letter from every invoice | 16 | 15 | 29 | under 1,000 ms | yes |
| Matching alone | 5,000 records of one supplier, one amount, equal numbers, no amount fits | 14 | 14 | 17 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-2, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (round 3) | 9 | 9 | 10 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-1, 5,000 different raw numbers of one supplier that all tidy to INV\|1, no amount fits (rounds 1 and 2) | 12 | 11 | 16 | under 1,000 ms | yes (was 1,849 before VM-53) |
| Import and match supplier files through the API | one zip of 5,000 files, 5,200 purchase records uploaded before | 2,359 | 2,250 | 2,450 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 177 | 175 | 183 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,420 matched records left by the import above | 169 | 169 | 175 | none | not applicable |

All five measured runs in milliseconds, in order, copied from `backend/target/speed-result.md`:

- 1,000 records: 19, 12, 9, 12, 11
- 5,000 records: 55, 57, 43, 43, 47
- 10,000 records: 115, 53, 66, 71, 83
- 20,000 records: 177, 127, 175, 141, 115
- one supplier, one amount, equal numbers: 9, 9, 9, 9, 8
- one supplier, one amount, numbers that fit no invoice: 23, 35, 18, 17, 16
- one supplier, one amount, one changed letter from every invoice: 21, 29, 16, 15, 15
- one supplier, one amount, equal numbers, no amount fits: 16, 14, 17, 14, 14
- INV-2 records against 5,000 raw numbers of INV|1: 9, 10, 9, 9, 10
- INV-1 records against 5,000 raw numbers of INV|1: 16, 13, 12, 12, 11
- supplier zip import (5,000 files): 2377, 2359, 2350, 2250, 2450
- approve 4,420 records: 169, 169, 175, 170, 169
- approve 5,000 records: 175, 183, 176, 180, 177

## What the numbers mean

- **Every target is met.** The shape that missed its target on the page before VM-53 (5,000 records numbered INV-1 against 5,000 different raw numbers of one supplier that all tidy to INV|1) now takes a median of 12 ms (fastest 11, slowest 16) instead of 1,849 ms. VM-53 is the task that fixed the matcher. The test still checks the answers after the timed runs, and it passed, so this is not a fast wrong answer. The results in that shape were checked by the test as before (every INV-1 record is Unclear).
- **The other shapes of that row** take 9, 18, 16, 14 and 9 ms. They were 9, 19, 20, 13 and 11 ms before VM-53, so VM-53 did not make them slower.
- **No sudden jump with size.** From 1,000 to 20,000 records the time grows from 12 to 141 ms. Per 1,000 records it is 12, 9.4, 7.1 and 7.1 ms. The page before gave 11 to 153 ms for the same sizes. The differences are within the spread of the five runs (for example 115 to 177 ms at 20,000 records), so I claim no change in either direction.
- **Runs differ between sessions.** The INV-1 median was 3,096 ms in an earlier run with a busy desktop program and 1,849 ms in a quiet one. The 20,000 record median was 226, 197, 153 and now 141 ms in four runs. Compare numbers only from one page.
- **Matching is a small part of the import.** The 2.4 seconds of the supplier import include reading and checking 5,000 XML files, saving them, and matching 5,200 records. It is 2,333 ms on the page before and 2,359 ms now.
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
- This is one whole measurement on the VM-53 matcher. The spread between days is not known.
- The quiet-PC claim is limited: the container virtual machine and the virus scanner cannot be read per process. The watcher sees them only in the system total. About 12 to 16 CPU-seconds per interval of the total belonged to unreadable processes while the PostgreSQL container started, before the timed runs. Up to about 1.5 processors beyond the test process were in use during the import and approvals, most likely PostgreSQL itself.
- PostgreSQL ran with `fsync=off`, as in the tests. A production-like setting would make saving slower, so the import and approval numbers are not a statement about a deployed system.
