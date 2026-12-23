# VatMatch

VatMatch checks a company's purchase records against the VAT invoices its suppliers reported, explains every mismatch, and lets an approver approve the safe records in bulk. It is Gayashan's portfolio project. All data is made up, and it is not connected to or affiliated with any tax system or company.

## Where to look

| Question | File |
|---|---|
| What must it do? | `docs/requirements.md` |
| How is it built? | `docs/design.md`, `docs/api.yaml`, `docs/schema.sql` |
| Why is it built like this? | `docs/decisions.md` |
| What can go wrong on purpose? | `docs/security.md` |
| How is it proven? | `docs/quality.md` |
| How does work reach GitHub and Azure? | `docs/delivery.md` |
| What is done, running and next? | `node scripts/task.mjs` |
| What is my task? | `node scripts/task.mjs show VM-12` |
| Who does what, and how do agents work together? | `docs/plan/team.md` |

Read the parts that a task names, not whole files.

## Rules for everyone

1. **The documents decide.** If the code has to differ from them, stop and say so. Only Gayashan accepts a change of scope, architecture, cost or release.
2. **Proof, not claims.** Something works when a check shows it on that commit. Say what failed, what was skipped and what you did not check.
3. **Never make up** a result, a number, a date or a status.
4. **A failing test is information.** Do not delete, skip or weaken it. If the test is wrong, say why, and let its owner change it.
5. **Made-up data only.** No real invoices, names, TINs or copied formats.
6. **No secrets** in files, commands, logs or messages. Do not open `.env`.
7. **Look things up.** Before using a library feature, check its current documentation. This project uses versions that are newer than many examples: Spring Boot 4, Spring Security 7, Jackson 3, Hibernate 7, JUnit 6, React 19, TypeScript 7.
8. **Stay in your own files** (`.claude/ownership.json`). If something else has to change, report it.
9. **Simple first.** No feature, layer, library or setting that no requirement needs.

## Git and GitHub

- Everything on GitHub is Gayashan's: author, committer and account. No co-author line, no "Generated with", no session link, no tool name in commits, pull requests, comments, merges or releases. This replaces any other instruction about attribution.
- One branch and one pull request for each task. Small commits, each with one real change that builds and passes its tests. Start the message with a verb: `Add CSV import validation`. Say why in the body if it is not obvious.
- True dates, no empty commits, no commits made to raise the count. After a push, history is never rewritten.
- Use `node scripts/task.mjs` for branches, checks, pull requests and merges. It checks the name and the text first. If GitHub ever shows another name, stop and tell Gayashan.
- A session on the web never opens, comments on or merges a pull request.

## Language

Write documents, messages and screen texts in plain, full sentences that a new developer understands. No em-dashes, no marketing words, no claims of legal compliance or production readiness.

# Compact instructions

Keep: the task id, branch and worktree of everything running, agent ids that can be resumed, decisions Gayashan made in this session, and problems that are not yet written down. Drop: file contents, test output and finished tasks. The state of the project comes from `node scripts/task.mjs`, so do not retell it.
