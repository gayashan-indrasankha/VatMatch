# VatMatch: learning it and explaining it

Draft 2, 24 December 2026. The goal is that Gayashan can explain, change and defend VatMatch without help. Agents write most of the code, so understanding it is separate work with its own time: about an hour a day, plus the days after the release.

**The rule:** nothing goes on the CV or into an interview that Gayashan cannot explain on a whiteboard.

## What interviewers will probably ask about

Taken from job adverts that were read for this plan. They change, so read the current one before applying.

| Company | What the advert asked for | Where VatMatch shows it |
|---|---|---|
| Thomson Reuters / Pagero, Colombo, Java developer (a senior post, no longer open) | Java, object orientation and design patterns, relational databases and SQL, Docker, CI/CD, unit tests, test-driven development, code reviews | The matching package, the approval SQL, the pipeline, the pull requests |
| Pagero, Colombo, integration consultant | XML, e-invoices, customers' file formats, protocols and APIs, test automation | The UBL reader, the attack tests, credit notes |
| LSEG, Colombo, engineering intern (closed in September 2026) | Java or C++, backend, unit, component and end-to-end tests, curiosity about data | The evaluation, the three kinds of tests |
| Kaizens, full-stack intern (posted on 14 November 2026) | React or Angular, Java, SQL, REST, authentication, AWS or Azure, code reviews and tests | The screens, the API, sign-in, the Azure address |

Scala and microservices were named by Thomson Reuters too. VatMatch has neither. The honest answer is why one application was enough, and what would have to be true to split it.

## Learn these five parts well

Each gets a note in `docs/learn/`, written with the task and checked against the real code. Read it, then do the exercise by hand, without an agent.

| No. | Part | Be able to explain | Exercise |
|---|---|---|---|
| 1 | **Matching** (VM-05, VM-07) | Why three rounds, why round 3 is stricter, why a used invoice still matters, why order never changes the result. How invoices are looked up instead of compared, and what that saves | Work out PV-1004 and PV-1008 on paper. Then let two slips count as one, see which test fails, and undo it |
| 2 | **Approving** (VM-20, VM-22) | What could go wrong with two approvers, a retry and an import at the same time. Why one lock, why `READ COMMITTED`, what the run number and the key are for, and why `REPEATABLE READ` is wrong here | Open two `psql` windows. Hold the lock in one and approve in the other. Then remove the lock from the code, and watch C3 fail |
| 3 | **Reading XML** (VM-10) | What an external entity can do, why every DOCTYPE is refused, why the parser needs a depth limit, why a zip cannot be trusted about its own size | Write a harmless attack file yourself and see it refused. Switch the protection off, see it read, and switch it on again |
| 4 | **Importing** (VM-12, VM-13) | One transaction from file to results, why uploading twice changes nothing, how a late credit note changes a result, why results are deleted before they are inserted | Upload a credit note before its invoice, and explain each row in the database |
| 5 | **The evaluation** (VM-25) | Precision and recall in plain words, why the broad method finds more and is still worse, what "no mistake in 3,000" does and does not show, why the seeds are held out | Change one rate in the generator, predict which method suffers, and run it |

## Know enough about these

| Part | One sentence to start from |
|---|---|
| Object orientation | "`InvoiceNumber` hides how numbers are tidied, so nobody can compare two raw texts by mistake." |
| Design patterns | "The four matching methods are a Strategy, because the evaluation runs all of them on the same data." |
| Database design | "The foreign key carries the word MATCHED, so the database itself refuses an approval of anything else." |
| REST | "A repeated approval with the same key returns 200 and the first answer, a new one returns 201." |
| Spring Security | "Everything is refused unless a rule allows it, and a test calls every endpoint as every role." |
| React | "Filters live in the address and data lives in the query cache, so there is almost no state left to get wrong." |
| CI/CD | "The image that was tested on staging is the one that goes live, byte for byte." |
| Azure | "It sleeps when nobody uses it. That makes it free, and the first visit slow." |

## Day by day

| Day | About an hour |
|---|---|
| 1 | Read the examples in [the design](../design.md#2-compare-two-numbers). Tidy ten invoice numbers by hand |
| 2 | Part 1: the note, the exercise, and the twelve worked examples |
| 3 | Part 3, and import the sample files yourself |
| 4 | Part 2. This is the most valuable hour of the week |
| 5 | Parts 4 and 5 |
| 6 | Follow one approval from the button to the table row, with a debugger |
| 7 | Practice: 30 minutes of `/explain quiz me`, then the three stories below, spoken aloud |
| After | Once a week, one part again. Change something small by hand each time, with its own pull request |

## Three stories to be able to tell

Two minutes each: the situation, the problem, what was decided and why, and what the result was. Fill them with what really happened.

1. **"How do you make bulk approval safe?"** Two people, one list, and data that changes underneath. Start from the timeline in [the design](../design.md#approving-step-by-step-r13-to-r16).
2. **"Tell me about a decision with a trade-off."** A person's decision instead of an automatic match. More work, fewer wrong claims, and a number that shows both.
3. **"How did you work with AI?"** What was decided by Gayashan, how the work was split, which mistakes the checks caught, one time an agent was wrong, and what Gayashan changed because of it. Write these down when they happen, in [decisions.md](../decisions.md) or in a gate's message.

## Questions to practise

- What happens if the approver's browser loses the connection right after the click?
- Why not a version number on each record?
- A supplier sends the same invoice number twice with different amounts. What now?
- Your method found 97% of the matches. Where are the others, and who sees them?
- How do you know that a test really tests something?
- What would you change first for a company with a million invoices a month?
- What would you do differently if you started again?
- Which part was written by AI, and how do you know that it is right?
- Show me something you changed yourself.

## What to say, and what not to say

| Say | Do not say |
|---|---|
| "I decided the scope, the rules and the trade-offs, directed AI coding agents that wrote most of the code, checked the proof at each gate, and can explain every part of the core." | "I wrote all of this by hand." |
| "Inspired by the national e-invoicing system that Sri Lanka is introducing." | "Works with the IRD", "compliant", "certified" |
| "Made-up data, 300,000 records, results in the repository." Only once VM-25 has run | Any number from the trials in [review.md](review.md), or one without a commit behind it |
| "A public demo on Azure." | "Production-ready", "enterprise-grade", "used by" |
| "Reads a small part of UBL 2.1, checked against the official schema in tests." | "Supports UBL", "Peppol", "Pagero integration" |

GitHub shows Gayashan as the author, because the work was done with Gayashan's account and under Gayashan's direction. If somebody asks who typed the code, the true answer is above. It is a good answer, because planning, checking and explaining are the parts that are hard to hand over.

**A line for the CV**, to be completed with measured numbers after the release:

> VatMatch: a web app that checks purchase records against suppliers' XML invoices and approves thousands in one safe step. Java 21, Spring Boot, PostgreSQL, React, Docker, GitHub Actions, Azure. Compared four matching methods on [n] made-up records: [x] wrong matches in 1,000 and [y]% found. Built by directing AI coding agents, with [n] automatic tests and a review of every change.
