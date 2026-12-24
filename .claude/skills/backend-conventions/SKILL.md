---
name: backend-conventions
description: Java, Spring Boot, SQL and test conventions for the VatMatch backend. Use when writing or reviewing anything under backend/.
---

# Backend conventions

**Layout.** Root package `lk.vatmatch`. Packages and what they may use are in `docs/design.md#parts-of-the-application`, and `ArchitectureTest` checks it. A package shows others only what they need. Everything else is package-private.

**Commands.** In `backend/`: `./mvnw -B -ntp test` for fast tests, `./mvnw -B -ntp verify` for everything (Docker must run), `./mvnw spotless:apply` before each commit, `./mvnw test -Dtest=XmlAttackTest` for one class. On Windows, Git Bash runs `./mvnw` too.

**Code**
- Records for values, constructor injection, no Lombok, no field injection, no `Optional` parameters.
- Names from the requirements: purchase record, supplier invoice, run, result, reason. Do not invent synonyms.
- Money is `BigDecimal` with two decimals. Compare with `compareTo`. In JSON it is text such as `"1800.00"`.
- Get the time from an injected `Clock`. Nothing may depend on the default time zone or locale of the computer.
- Comments say why, not what.

**Database**
- Flyway owns the tables, and Hibernate only validates them. `docs/schema.sql` always equals the result of all migrations, and `SchemaDocumentIT` compares them.
- Importing, approving and resetting take the lock on the `company` row first and read afterwards.
- Up to 5,000 rows are written with one SQL statement or in batches, never one by one.
- `spring.jpa.open-in-view` is off. Read models are queries that return records, not entities.

**API**
- `docs/api.yaml` is the contract. If it is wrong, report it. Do not let the code differ.
- Every error is a `ProblemDetail` with a `code` from the contract and a sentence a user understands.

**Tests**
- `*Test` needs no Docker, `*IT` uses the shared PostgreSQL container. Never H2.
- Names say the rule: `refusesTheWholeRequestWhenOneRecordChanged`.
- Tag each test with what it proves: `@Tag("R13")`, `@Tag("T1")`.
- Never `Thread.sleep`. To test two requests at once, wait until `pg_stat_activity` shows the second one waiting for a lock.
- Mock only the clock and failures that are hard to cause.
