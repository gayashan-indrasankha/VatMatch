# VatMatch

Before a company can claim back the VAT on a purchase, its own records and the invoices its suppliers reported have to agree. VatMatch compares the two, explains every mismatch, and lets an approver approve up to 5,000 safe records in one step.

**Status: in development.** The application runs on a development PC, and the features of version 1 are built and tested. It has no public address yet. A review of the whole code and the first release are still to come.

## What it does

- **Imports files.** It reads purchase records from a CSV file, and supplier invoices and credit notes from XML, up to 5,000 files in one zip. A file it cannot trust is rejected with the reason.
- **Compares the records.** Each purchase record gets one result, with the reason in plain words: Matched, Amount differs, Possible duplicate, Not reported by supplier, or Unclear. A doubtful case goes to a person and is never matched by guessing.
- **Approves in bulk.** Either all selected records are approved or none are. If one of them changed after the approver opened the list, nothing is approved, and the screen shows which record and why.
- **Keeps a history.** It shows who imported, wrote a note, approved or was refused, and when.

One person prepares the records and another one approves them. The database enforces this too, not only the screens.

## How well the matching works

Four ways of matching were compared on 320,000 made-up purchase records with known answers.

| Method | True matches found | Wrong among its automatic matches |
|---|---|---|
| Exactly the same number and amounts | 49.14% | 0.000% |
| The same number after tidying it, and nearly the same amounts | 81.68% | 0.000% |
| The most similar invoice | 95.20% | 11.879% |
| **VatMatch's rules** | **98.30%** | **0.006%** |

These are the results of commit `661af7a`. They compare the methods and do not predict any real company, because the data is made up. In some records the number no longer shows which invoice is meant. VatMatch leaves those to a person, and the table does not count them as missed. If they are counted, VatMatch finds 95.49%. [All results](docs/benchmarks/matching.md) and [how they were measured](docs/quality.md#matching-evaluation-q1-q2-q6) are in the documents.

## Start it on your own computer

You need Java 21, Node 24 and Docker.

1. Start the database, in the main folder:

   ```text
   docker compose up -d
   ```

2. Start the server, in `backend/`. In Windows PowerShell, write `.\mvnw.cmd` instead of `./mvnw`:

   ```text
   ./mvnw spring-boot:run
   ```

3. Start the screens, in `frontend/`, in a second terminal:

   ```text
   npm ci
   npm run dev
   ```

4. Open <http://localhost:5173> and sign in as the preparer or the approver with one click. A sample month is already there.

## How it was made

VatMatch is a portfolio project by Gayashan Indrasankha. AI coding agents wrote most of the code. Gayashan decided what it does, how it is built and when it is good enough.

It is one application with a Java 21 and Spring Boot server, a PostgreSQL database, and screens in React and TypeScript. GitHub Actions checks every pull request before it is merged. Depending on what changed, it runs the server, screen and browser tests, and it looks for secrets and for libraries with known security holes.

| Read | For |
|---|---|
| [Requirements](docs/requirements.md) | What it must do, and what it leaves out |
| [Design](docs/design.md) | How matching and approving work, the database, the API and the screens |
| [Decisions](docs/decisions.md) | Why it is built like this |
| [Security](docs/security.md) | What could go wrong on purpose, and what stops it |
| [Quality](docs/quality.md) | How it is tested and measured |
| [All documents](docs/README.md) | The plan and everything else |

## About the data

VatMatch was inspired by the e-invoicing system that Sri Lanka is introducing. All companies, invoices and people in it are made up. It is not connected to or affiliated with the Inland Revenue Department, any other tax system or any company.
