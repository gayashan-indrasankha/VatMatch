---
name: frontend-conventions
description: React, TypeScript, design and accessibility conventions for the VatMatch screens. Use when writing or reviewing anything under frontend/.
---

# Frontend conventions

**Layout.** `src/app` has the frame and the routes, `src/api` the generated types and the one place that sends requests, `src/features/<screen>` everything of one screen, `src/ui` small shared parts. A feature never imports from another feature.

**Commands.** In `frontend/`: `npm ci` first in a new worktree, `npm run dev`, `npm run check` for linter, types, tests and build, `npm run api` after `docs/api.yaml` changed. Unit and browser tests also write JUnit XML to `frontend/reports`, because `task.mjs verify` looks there for the promised tests.

**Code**
- TypeScript is strict. No `any`, no `!`, no `dangerouslySetInnerHTML`.
- Server data lives in TanStack Query. Filters, sorting and the page live in the address. Everything else is local state. No other state library.
- Money arrives as text. Turn it into whole cents before adding. Show it as `Rs 1,800.00`, aligned right, with figures of equal width.
- The server writes the sentence that explains a result. The screens never make up their own.

**Look.** Calm and dense, like an accounting tool. Colours, contrast and wireframes are in `docs/design.md#screens`. The colours and the shared classes for buttons, fields, tables, notices and dialogs are in `src/index.css`. Use those names, not the palette of Tailwind. One primary button for each screen. Results always have an icon and a word.

**Every screen**
- has four states: loading, empty with a next step, error with a retry, and data
- shows the honesty line
- works with the keyboard alone, with visible focus and real `button`, `a`, `table`, `label` and `dialog` elements
- has a page title and one `h1`

**Tests.** Use what a person sees: `getByRole` and `getByLabelText`, not class names or test ids. Made-up server answers come from MSW and have the types of the contract. Test the states and the decisions, not the markup. A test that proves a requirement starts its title with it: `[R20] shows the honesty line`.
