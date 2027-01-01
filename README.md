# VatMatch

Sri Lanka is introducing e-invoicing. A buyer then reviews and approves the invoices that its suppliers reported, before it claims the VAT back. VatMatch is a demo of that review. It compares a company's purchase records with the reported invoices, explains every mismatch, and lets an approver approve up to 5,000 matched records in one step.

**[Open the demo](https://vatmatch-production.graystone-9cc779eb.southeastasia.azurecontainerapps.io)** and sign in as the preparer or the approver with one click. The first visit can be slow, because the application sleeps when nobody uses it. Everybody uses the same demo, so another visitor can change or reset what you see.

**Status:** the features of version 1 are built and tested. A review of the whole code was done on 26 December 2026, and its High and Medium findings are fixed. Version 1.0.0 is the first release, and [the changelog](CHANGELOG.md) says what it can and cannot do.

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

These are the results of commit `b0f48ac`. They compare the methods and do not predict any real company, because the data is made up. In some records the number no longer shows which invoice is meant. VatMatch leaves those to a person, and the table does not count them as missed. If they are counted, VatMatch finds 95.49%. [All results](docs/benchmarks/matching.md) and [how they were measured](docs/quality.md#matching-evaluation-q1-q2-q6) are in the documents.

## How fast it is

Measured by hand on a development PC at commit `5acbf83`, with the median of five runs ([all numbers](docs/benchmarks/speed.md)):

| What | Median |
|---|---|
| Match 5,000 purchase records against 4,861 invoices | 36 ms |
| Import a zip of 5,000 supplier files and match them | 2,422 ms |
| Approve 5,000 matched records in one request | 175 ms |

These numbers say nothing about the copy in Azure, which has far less processor time. There, the first visit after a pause is slow, because the application and the database have to wake up.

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

VatMatch is a portfolio project by Gayashan Indrasankha. AI coding agents wrote most of the code. Gayashan decided what it does, how it is built and when it may be released. A leading agent checked the steps in between and reported them to Gayashan.

Each task had its own branch and pull request. A script checked that its tests ran and that it changed only its own files, and a separate reviewer agent read the pull requests before they were merged. One, which changed only documents, was merged without that review. At the end, three reviewers read the whole code base. They found 1 High, 6 Medium and 21 Low findings, which are listed in [the findings](docs/status/findings.md) with the task that each one was given to and with the ones that stay open.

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
