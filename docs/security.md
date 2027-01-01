# VatMatch: security

Written on 24 December 2026 and compared with the code on 1 January 2027. This is the threat model and the security design. Every threat marked **High** needs an automatic test that fails when its protection is taken away (Q7). The tests are named below.

VatMatch handles made-up data, but it is built as if the data were real. The most valuable things in it are:

1. **The approvals.** A wrong or forged approval would claim the wrong tax.
2. **The history.** It has to stay true, or nobody can explain a claim.
3. **The server.** It opens files from strangers, on a public address.

## Where untrusted data enters

```mermaid
flowchart TB
    F[CSV, XML or zip<br/>written by a stranger] --> B[Browser<br/>anyone on the internet]
    B -- "HTTPS, session cookie" --> S
    subgraph T [Trusted]
        S[VatMatch server] -- "TLS, password from<br/>the environment" --> D[(PostgreSQL)]
    end
    S -- "CSV download" --> E[A person's<br/>spreadsheet program]
```

Everything that crosses into the trusted box is checked there, again, whatever the screens already checked. What leaves in the CSV download is made harmless too, because it is opened by another program.

## Threats

| No. | Threat | Level | Protection | Test |
|---|---|---|---|---|
| T1 | XML that makes the server show its own files or call other addresses (XXE) | High | Any file with a DOCTYPE is refused, and external access is off ([settings](#reading-xml-safely)) | `XmlAttackTest` |
| T2 | XML that loads a DTD or schema from elsewhere | High | The same settings. VatMatch never loads a schema named in a file | `XmlAttackTest`, with a local web server that must receive no request |
| T3 | Entity bombs that fill the memory | High | The DOCTYPE is refused before anything expands | `XmlAttackTest` |
| T4 | Very deep or very large XML | High | 1 MB for each file, at most 100 levels | `XmlAttackTest` |
| T5 | Broken XML, missing or repeated fields | Medium | Each field exactly once at its path. One bad file does not stop the others | `SupplierDocumentReaderTest` |
| T6 | A small zip that unpacks to a huge size, or a zip in a zip | High | 5,000 files, 1 MB each and 100 MB in total, counted while reading. An inner zip is not opened | `ZipAttackTest` |
| T7 | File names in a zip that point outside it | High | Names are only displayed. Nothing is ever written under an uploaded name | `ZipAttackTest`, with `../`, `/` and `C:\` names |
| T8 | Very large uploads, or many at once | Medium | 20 MB for each upload. At most two uploads are unpacked and saved at the same time, and a third gets 503. The web server receives each upload into a temporary file before that, so more than two can use the temporary disk (finding 1.8 in [the findings](status/findings.md)). Every other request body, such as a sign-in, a note or an approval, is at most 256 KB (262,144 bytes), whatever its content type and whether or not it gives its length. The server stops reading once more has arrived, and answers 413 | `UploadLimitIT`, and `BodyLimitIT` for the 256 KB |
| T9 | Spreadsheet formulas hidden in the supplier list | High | A cell that starts with `=`, `+`, `-`, `@`, a tab or a line break gets a `'` in front, and every cell is quoted. A `;` needs nothing more: inside quotes it is text, also for a spreadsheet that splits cells on `;` | `SupplierListCsvTest` |
| T10 | SQL hidden in a search, filter or sort | High | Values are always parameters. Sorting picks from a fixed list and never puts text from the request into SQL | `RecordSearchIT` |
| T11 | Script hidden in a supplier name, file name or note (XSS) | High | React shows text as text, `dangerouslySetInnerHTML` is banned by the linter, and the page only runs its own scripts (CSP) | `xss.spec.ts` |
| T12 | A preparer who approves, or an approver who uploads | High | The server checks the role on every request, and the database refuses the wrong role | `RoleMatrixIT`, `DatabaseRulesIT` |
| T13 | A new endpoint that somebody forgot to protect | High | Everything is refused unless a rule allows it. The test lists every endpoint and fails if one is missing from the table below | `RoleMatrixIT` |
| T14 | Another website that sends requests as the user (CSRF) | High | Spring Security's protection for single-page apps (`csrf.spa()`), and a `SameSite=Lax` cookie | `CsrfIT` |
| T15 | A stolen or planted session | Medium | The cookie is `HttpOnly`, `Secure` and `SameSite=Lax`. A sign-in starts a new session. It ends after 30 minutes without use, and at the latest 12 hours after the sign-in. For the account, a session holds only its id and version, and every request that asks who is signed in reads the account. Only those two simple types can be read from a session value, so nothing else that is put into the session tables is ever built. The database also keeps the session id as it is, and the cookie is only its Base64 form (see the accepted risks) | `SignInIT`, `SessionIT` |
| T16 | Approving twice, approving old information, or approving during an import | High | One lock, the run number, the idempotency key and unique constraints ([design](design.md#approving-step-by-step-r13-to-r16)) | `ApprovalConcurrencyIT` |
| T17 | Changing the history, a supplier's invoice, or an approved record | High | Triggers and foreign keys refuse it, whatever the code does | `DatabaseRulesIT` |
| T18 | Error messages that show SQL, paths or stack traces | Medium | One error format with a code and a plain sentence. Details only go to the log | `ErrorFormatIT`, and `DatabaseAwayIT` for a database that is gone |
| T19 | Secrets in the repository, the image or the logs | High | Secrets come from the environment. A secret scan over the whole history runs on every pull request and on `main`. The log never has passwords, TINs, amounts, email addresses or file contents | `gitleaks` in CI, `LogContentIT` |
| T20 | A dependency or GitHub Action with a known hole, or one that was taken over | Medium | Exact versions from Spring Boot and `pom.xml`, a lock file for the screens, Dependabot alerts, a scan on every pull request and on `main`, and actions pinned to an exact commit | The scan in CI |
| T21 | Visitors who fill the public demo or upload real data | Medium | At most 50,000 records and 50,000 supplier documents, at most 50,000 rows and files that an import refused, at most 20 saved suggestions for each record, at most 50 notes for each record and 20,000 history events. At a limit the new action is refused with a message that says why: 400 for the records, documents and refused rows of a file, 507 for the notes and history events. The limit of 507 is checked before anything is carried out, so the refused request has no event, and nothing is deleted or left out of the history to make room. At the limit, a request that would only write a refusal event also gets 507. Refusal events that are written after the lock is let go can pass 20,000 only by the number of requests that run at the same moment, at most 200 by default. A reset button, a warning next to the upload button, and a fresh start when the application wakes up more than 20 hours after the last reset | `DemoLimitIT`, `DemoFullIT` for the notes and history events, and `MatcherRulesTest` and `ReviewApiIT` for the 20 suggestions |
| T22 | The page shown inside another site, or a file read as the wrong type | Low | `frame-ancestors 'none'`, `nosniff` and a strict `Referrer-Policy` | `SecurityHeadersIT` |
| T23 | Somebody who knows or guesses a password | High | A code to the mailbox of the account, limits that survive a restart, and the same answer for every kind of failure ([design](design.md#accounts-and-sign-in-step-by-step-r23-to-r27)) | `SignInCodeIT`, `SignInLimitIT` |
| T24 | A stolen, guessed or repeated code or link | High | Only hashes are saved, a code has five tries and 10 minutes, a link has 32 random bytes, and each works once, also when two requests arrive together | `SignInCodeIT`, `PasswordLinkIT` |
| T25 | Finding out who has an account | Medium | The same answer and the same work for known and unknown addresses. Email is sent outside the request | `PasswordLinkIT` |
| T26 | An account that was disabled, or whose password was stolen, with an open session or a sign-in under way | High | Every request compares the version and the state of the account. Disabling and a new password raise the version and delete pending sign-ins and links | `PeopleIT` |
| T27 | The server used to send emails to strangers | Medium | Only an administrator can invite, demo accounts can neither invite nor change a password, and links are limited | `PeopleIT`, `PasswordLinkIT` |

## Reading XML safely

These settings were tried on Java 21 with the attacks in T1 to T4. With Java's defaults, a file revealed a local file, and a DOCTYPE made the server call another address. With these settings both are refused, no request leaves the server, and it makes no difference whether the file is UTF-8 or UTF-16. The two samples are accepted.

```java
var factory = DocumentBuilderFactory.newDefaultInstance();
factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
factory.setAttribute("jdk.xml.maxElementDepth", "100");
factory.setXIncludeAware(false);
factory.setExpandEntityReferences(false);
factory.setNamespaceAware(true);
```

- There is one class that creates parsers, and a test that fails if any other class does.
- Without the depth limit, a 980 KB file with 140,000 nested elements was accepted. That is why it is there.
- Switching DTDs off in Java's other parser (StAX) is not the same. It reads a file with a DOCTYPE without complaint.

The order of checks is: size of the upload, zip or XML by its first bytes, count and size while unpacking, parser settings, the contract in [design.md](design.md#supplier-documents-r3-r4-r5), then the database. Each file is dropped after its fields are read.

## Who may do what

This table is the source for `RoleMatrixIT`. The test calls every endpoint as each kind of user: nobody, a preparer, an approver and an administrator. It asks Spring for the endpoints of all classes below `lk.vatmatch` and fails if one is missing here, which is why every one is named. Endpoints that come from libraries are in the first line, or refused by the last one.

| Endpoint | Nobody signed in | Preparer | Approver | Administrator |
|---|---|---|---|---|
| `GET /api/info`, `POST /api/login`, `POST /api/sign-in`, `POST /api/sign-in/code`, `POST /api/sign-in/resend`, the screens, `/actuator/health/**`, `/v3/api-docs/**`, `/v3/api-docs.yaml`, `/swagger-ui.html`, `/swagger-ui/**` | Yes | Yes | Yes | Yes |
| `POST /api/logout`, `GET /api/me`, `GET /api/history`, `GET /api/record-history` | 401 | Yes | Yes | Yes |
| `GET /api/months`, and below `/api/months/{month}`: `GET overview`, `suppliers`, `records`, `supplier-list`, `supplier-list.csv` | 401 | Yes | Yes | Yes |
| `GET /api/records/{id}`, `GET /api/imports`, `GET /api/imports/{id}/problems` | 401 | Yes | Yes | Yes |
| `GET /api/unrecorded-invoices`, `GET /api/waiting-credit-notes`, `GET /api/approvals/changed-later` | 401 | Yes | Yes | Yes |
| `GET /api/months/{month}/record-ids`, `POST /api/approvals` | 401 | 403 | Yes | 403 |
| `POST /api/months/{month}/purchases`, `POST /api/supplier-documents`, `POST /api/records/{id}/notes` | 401 | Yes | 403 | 403 |
| `GET /api/demo/samples`, `GET /api/demo/samples/{name}` | 401 | Yes, or 404 without demo mode | Yes, or 404 without demo mode | Yes, or 404 without demo mode |
| `POST /api/demo/reset` | 401 | Yes, or 404 without demo mode | Yes, or 404 without demo mode | 403 |
| Anything else below `/api` or `/actuator` | 401 | 403 | 403 | 403 |

- An administrator reads every screen, and does none of the work of the two roles: no import, note, approval or reset (R25). The database refuses an import or an approval in that name as well.
- A refused approval or upload because of the role is written to the history, with the user's name. A missing CSRF token is refused with its own code and is not written there, because it says nothing about the person.
- Passwords are stored as BCrypt hashes. A wrong name and a wrong password get the same answer. A password above 72 bytes is refused, because BCrypt reads no more.
- The two addresses below `/api/sign-in` are open, but they act only for the browser that has the cookie of a pending sign-in. Without it `resend` and `code` answer 401 with the code SIGN_IN_OVER.
- The API description is public on purpose, because it is part of the portfolio. It shows nothing that is not in this repository.

Every page is sent with these headers. The styles exception is not needed, because Tailwind writes a normal style sheet.

```text
Content-Security-Policy: default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'self'; form-action 'self'
X-Content-Type-Options: nosniff
Referrer-Policy: same-origin
Strict-Transport-Security: max-age=31536000
```

The page of the API description (`/swagger-ui/**`) has the same policy. Opened on staging on 1 January 2027, it listed all 26 operations, and the browser blocked one inline style of the page. So it has no looser policy.

## What the sign-in limits do not stop

The limits are in [design.md](design.md#accounts-and-sign-in-step-by-step-r23-to-r27). They are weaker than a first reading suggests:

- The windows of time are fixed, so around the end of one up to twice the number of attempts is possible.
- Guessing one password from very many network addresses has no limit. A right guess shows itself, because the answer is 202, and no access event records it. The code still stops the sign-in.
- Somebody who has a password can use up the codes or the wrong codes of its owner, hour after hour. Choosing a new password will reset this, and that comes with VM-80.
- The table of counters keeps hashes of network addresses, also those of visitors of the demo. An IPv4 address is short enough to be found again from its hash. The rows are deleted when their time is over and somebody starts a sign-in.
- People who share one network address share its limits.
- On Azure the network address comes from the setting `SERVER_FORWARD_HEADERS_STRATEGY=native`, which only `deploy/environments.json` sets. Without it everybody would have the address of the proxy, and one stranger could use up the limits of all. That a forged `X-Forwarded-For` header is ignored on the live copy has not been checked. It is checked after the release of version 1.1.

## Secrets

| Secret | Where it lives | Who can see it |
|---|---|---|
| Database passwords for staging and production, which differ | Container Apps secret, set once by Gayashan | Gayashan |
| Hash of each account's password | Container Apps secret or environment setting | Gayashan. The demo passwords are public on purpose |
| Azure sign-in for GitHub Actions | None. GitHub proves who it is with a short-lived token (OIDC) | Nobody |
| Local database password | None. `compose.yaml` has a made-up one, and that database only answers on the PC it runs on | Everybody, on purpose |

VatMatch needs no `.env` file. If somebody makes one, Git ignores it and agents may not open it. They also never print environment settings, and never put a secret in a command line. If a secret is ever committed, it is replaced first and removed from history second, because it has to be treated as known.

## What is a standard, what is a rule, and what is our choice

| Statement | Kind |
|---|---|
| Supplier documents are UBL 2.1, and the samples pass its official schema | Standard (OASIS UBL 2.1). Checked |
| Errors use RFC 9457, and CSV quoting follows RFC 4180 | Standard |
| Text contrast is at least 4.5:1 | Standard (WCAG 2.2, level AA). The browser tests check every screen with axe. No full audit is claimed |
| A buyer reviews and approves a supplier's record before claiming the VAT, one by one or 5,000 at once | Regulation, from the IRD notice of 4 May 2026 |
| Invoice numbers like `26OCT_COL_00125` and nine-digit TINs | Regulation, from the prescribed VAT invoice format of October 2026. The samples only imitate its look |
| Rs 1.00 tolerance, the matching rounds, the reason codes, LKR only, the two roles, and the file limits | VatMatch's own choices |
| The XML and CSV contracts | VatMatch's own choices. No public description of the IRD's format was found |

VatMatch is not certified, not legally reviewed and not connected to a tax system. No document, page, commit or CV line may suggest otherwise.

## Risks that are accepted for now

| Risk | Why it is acceptable |
|---|---|
| Any visitor can reset the demo while someone else uses it | It is a shared demo. The screen says so, and the history shows the reset |
| The application's database user could empty the history with `TRUNCATE` | The demo reset needs it. A real system would use a second user for that |
| Staging has the same public accounts | It has the same made-up data |
| Session ids are saved as they are. Somebody who can read the session tables, or a fresh copy of the database, can use an open session until it ends: after 30 minutes without use, at the latest 12 hours after the sign-in, or when the version of the account is raised | Somebody who can read the database could approve with an open session of an approver, which is more than reading. This is accepted because the data is made up and a session ends after at most 12 hours. A real company would store a hash of the session id. Accepted for version 1.1 on 1 January 2027 by the lead, to whom Gayashan gave these decisions |
| A month made for the purpose can keep an import busy for about a minute: 50,000 records of one supplier that all have different long numbers with many repeated groups. On the PC the matcher alone took about 30 seconds for the slowest one known ([the measured months](learn/matching.md)). A month of the same kind was written into the database of a server on the PC with the limits of staging, half a core and 1 GB, on 31 December 2026. A file of 12 more records was then uploaded, which matches the whole month again. That upload took 57 to 60 seconds when every result was new, and 40 to 43 seconds after that (three runs, [the runbook](runbook.md#the-slowest-known-month-with-the-limits-of-staging)). Other imports and approvals of the company wait up to 10 seconds meanwhile and are then refused with 503 | The numbers have to be made up to be slow, no result is wrong, the server kept running with at most 834 MiB of its 1,024 MiB, and the demo has only made-up data. The two slow months found before are fixed (VM-63). Gayashan accepted this on 31 December 2026, after seeing these numbers |

## When something is found

1. Anything High stops the release. It gets a failing test first, then the fix.
2. Medium is fixed before gate G5, or written into the table above with a reason that Gayashan accepts.
3. A security finding is never closed because an agent says it is fixed. It is closed when the test that failed passes, on the commit that will be released.
