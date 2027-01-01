# Speed measurement (Q3)

Measured by hand with `./mvnw -B -ntp verify -Pspeed` in `backend/`. Each row ran twice to warm up and then five times. The test is `backend/src/test/java/lk/vatmatch/speed/SpeedIT.java`. After the timed runs it checks the answers, so a fast wrong answer fails. It does not check a target, and it is not part of CI.

| | |
|---|---|
| Commit | 5acbf83327762d792fdc39ed60f08879eb770c22, no uncommitted changes |
| Date | 2027-01-01 |
| Computer | Intel Core i7-12650H (10 cores, 16 logical processors), 15.7 GB, Windows 11 Home 10.0.26300 |
| Java | 21.0.13 (Eclipse Adoptium), default heap limit |
| PostgreSQL | 18.7 in Docker 29.9.2, with `fsync=off`, started by Testcontainers |
| Seed | 31001 for the generated months (typical profile) |

## Load during the run

The CPU load was sampled about every 3 seconds, for each process. In the 20 seconds before the build the total was 2 to 6 percent. While the tests ran it was 6 to 29 percent, and apart from Java and the database's virtual machine the listed processes together used less than one of the 16 processors. Some processes were not listed, and in one sample they used up to about 1.3 processors. Coding assistant sessions, a MongoDB service and some desktop programs stayed open. The virus scanner used up to about one processor when the build started, before the application had started.

This is the second run of the day, and it was decided before it ran that it would be the published one. The first was spoiled by the measuring itself: a waiting loop kept starting processes, and the virus scanner used more than one processor while the build and the database started. Its medians differed from the ones below by at most 40 ms for the import and 2 ms for every other row.

## Results

| What | Detail | Median ms | Fastest ms | Slowest ms | Target | Met |
|---|---|---|---|---|---|---|
| Matching alone | 1,000 records, 966 invoices | 15 | 12 | 16 | no sudden jump | yes |
| Matching alone | 5,000 records, 4,861 invoices | 36 | 35 | 46 | under 1,000 ms | yes |
| Matching alone | 10,000 records, 9,754 invoices | 58 | 56 | 65 | no sudden jump | yes |
| Matching alone | 20,000 records, 19,340 invoices | 111 | 104 | 129 | no sudden jump | yes |
| Matching alone | 5,000 records of one supplier, one amount, numbers equal to the invoices | 8 | 7 | 8 | under 1,000 ms | yes |
| Matching alone | the same, numbers that fit no invoice | 32 | 25 | 42 | under 1,000 ms | yes |
| Matching alone | the same, each number one changed letter from one invoice | 29 | 25 | 34 | under 1,000 ms | yes |
| Matching alone | the same, equal numbers, no amount fits | 15 | 12 | 19 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-2, against 5,000 raw numbers that all tidy to INV\|1 | 14 | 11 | 18 | under 1,000 ms | yes |
| Matching alone | 5,000 records numbered INV-1, against the same invoices | 20 | 16 | 25 | under 1,000 ms | yes |
| Import and match supplier files through the API | one zip of 5,000 files, 5,200 purchase records uploaded before | 2,422 | 2,202 | 2,976 | under 15,000 ms | yes |
| Approve through the API | 5,000 matched records, one request | 175 | 175 | 179 | under 2,000 ms | yes |
| Approve through the API (extra) | 4,420 matched records left by the import above | 173 | 168 | 181 | none | not applicable |

## What to keep in mind

- This is one session on one PC. Compare numbers only within it. The rows with numbers that fit no invoice, with one changed letter, with INV-2 and with INV-1 are slower than in the measurement of commit 1e7c3ce (9 to 18 ms then, 14 to 32 ms now), and the larger generated months are faster. The matching code changed in between, and the two causes, code and session, were not separated.
- `fsync=off` makes saving faster than a deployed database would be, so the import and approval times say nothing about a deployed system.
- The generated months of the matching rows take credit notes off the invoice amounts beforehand. The import row uses the real files, credit notes included.
