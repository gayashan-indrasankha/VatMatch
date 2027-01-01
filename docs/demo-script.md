# Video script: VatMatch in three minutes

All companies, invoices and people in the video are made up. VatMatch is not connected to any tax system.

## Before you record

Record it after version 1.0.0 is released, because the README in the video then says so.

1. Open [the public demo](https://vatmatch-production.graystone-9cc779eb.southeastasia.azurecontainerapps.io) once and wait until it answers, because the first visit can be slow.
2. Open two browser windows side by side or in two tabs of separate profiles. Sign in as the preparer in the first and as the approver in the second.
3. As the preparer, press "Reset the demo" and confirm. Then October 2026 is empty.
4. Close mail, chat and other tabs. Turn notifications off.

## The recording

| Time | Do | Say |
|---|---|---|
| 0:00 | Show the month September 2026 | "Sri Lanka is introducing e-invoicing, where a buyer reviews the invoices its suppliers reported. VatMatch compares them with the company's own records and explains every mismatch. It is a demo, and all data is made up." |
| 0:20 | Preparer: open the imports, upload the sample `supplier-documents.zip`, then the sample `purchases.csv`. Its button sets the month to October 2026. Check that before you press Upload | "The preparer uploads what the suppliers sent and the company's own records. Files that cannot be trusted are rejected with a reason." |
| 0:45 | Open the records of October 2026, open PV-1003 | "This record only says 126. The supplier's invoice is 26OCT_KAN_00126. VatMatch finds it as a short form, because the amounts agree too." |
| 1:05 | Open PV-1006 | "Here the amounts differ. The reason is written in plain words: a credit note was not taken off in our books." |
| 1:20 | Open PV-1008 | "This number points to one invoice and the amount to another. VatMatch does not guess. It says Unclear and shows both to a person." |
| 1:40 | Approver: reload the page, choose October 2026 in the list Month on the left, open Records and press Matched. Then press "Select all matched records", then "Approve 4 records" and confirm | "Another person approves. Either all selected records are approved or none are. If one had changed after the list was opened, nothing would be approved." |
| 2:10 | Show the month with 4 approved records and Rs 18,540.00, then the history | "The month shows what can be claimed, and the history shows who did what and when. A preparer cannot approve. The server and the database both refuse it." |
| 2:30 | Show the table "How well the matching works" in the README | "I measured four ways of matching on 320,000 made-up records. Picking the most similar invoice was wrong in about 12 percent of its matches. My rules were wrong in 0.006 percent." |
| 2:48 | Show the README | "It uses Java, Spring Boot, PostgreSQL and React. AI agents wrote most of the code. I decided what it does and how it is built. Thank you." |

## If something goes wrong

- Another visitor can reset the demo while you record. Reset it again and start from the first line.
- Check the numbers on the screen before you say them. If they are not the ones above, stop and reset.
