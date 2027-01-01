# Changelog

## 1.0.0

The first release, prepared on 1 January 2027. [Open the demo](https://vatmatch-production.graystone-9cc779eb.southeastasia.azurecontainerapps.io).

### What it can do

- Import a month of purchase records from CSV, and supplier invoices and credit notes from XML, up to 5,000 files in one zip. A file or row that cannot be trusted is rejected with the reason.
- Give every purchase record one result with a reason in plain words: Matched, Amount differs, Possible duplicate, Not reported by supplier, or Unclear. Doubtful cases go to a person.
- Approve up to 5,000 matched records in one step. Either all are approved or none are, and an approval based on old information is refused.
- Keep a history of imports, notes, approvals and refusals, and of earlier versions of a record.
- Let a visitor try both roles with made-up data, sample files and a reset.

### What it cannot do

- It is not connected to a tax system, makes no payments and does not read PDF files.
- It does not handle debit notes, foreign currencies, invoices without VAT, more than one buying company, or one invoice split over several purchase records.
- An approval cannot be undone. A later credit note is pointed out instead.
- It is a demo with public accounts and made-up data. To keep it running, the demo accepts at most 50,000 purchase records, 50,000 supplier documents, 50,000 rows and files that an import refused, 50 notes for a record and 20,000 history events.
- A reset deletes what visitors did and loads the sample month again. It also happens by itself when the application starts more than 20 hours after the last reset.
- A month that was made up to be slow can keep an import busy for about a minute. Other imports, approvals and, in the demo, notes wait up to 10 seconds and may then have to be tried again.
- The first visit after a pause is slow. The accepted risks are in [the security page](docs/security.md).

### Measured numbers

- [How well the matching works](docs/benchmarks/matching.md)
- [How fast it is](docs/benchmarks/speed.md)
