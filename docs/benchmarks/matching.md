# Matching evaluation

This is the final run.

| | |
|---|---|
| Commit | 661af7a7d53f4c5b3633eb6c809490e34720bfa4 |
| Plan | full: 64 months of 5,000 records, seeds 9001 to 9064 |
| Records | 320000 |
| Java | 21.0.13 Eclipse Adoptium |
| Computer | Windows 11 10.0, amd64, 16 processors, 4022 MB heap limit |

## Q1 and Q2, all months together

| | Measured | Asked | Met |
|---|---|---|---|
| Q1 wrong matches | 16 in 269264 automatic matches, 0.006% | at most 0.100% | yes |
| Q1 highest real rate that fits (95%) | 0.009% | at most 0.100% | yes |
| Second recall, not asked, with the hard case in the denominator | 266614 of 279219, 95.49% | none | not applicable |
| Q2 recall | 266614 of 271216, 98.30% | at least 97% | yes |

## All four methods, all months together

| Method | Automatic | Correct | Wrong | Wrong rate | Highest real rate (95%) | Recall | Recall that counts the hard case too | Unclear | Amount differs | Possible duplicate | Nothing found |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Exact | 135580 | 135580 | 0 | 0.000% | 0.002% | 49.14% | 47.73% | 0 | 0 | 0 | 184420 |
| Normalized | 224155 | 224155 | 0 | 0.000% | 0.001% | 81.68% | 79.34% | 0 | 0 | 0 | 95845 |
| Broad heuristic | 300169 | 264512 | 35657 | 11.879% | 11.977% | 95.20% | 93.79% | 0 | 0 | 0 | 19831 |
| VatMatch's rules | 269264 | 269248 | 16 | 0.006% | 0.009% | 98.30% | 95.49% | 18322 | 14691 | 2821 | 14902 |

## Column Clean

| Method | Automatic | Correct | Wrong | Wrong rate | Highest real rate (95%) | Recall | Recall that counts the hard case too | Unclear | Amount differs | Possible duplicate | Nothing found |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Exact | 51487 | 51487 | 0 | 0.000% | 0.006% | 68.28% | 67.92% | 0 | 0 | 0 | 28513 |
| Normalized | 71371 | 71371 | 0 | 0.000% | 0.004% | 94.69% | 94.18% | 0 | 0 | 0 | 8629 |
| Broad heuristic | 77980 | 74570 | 3410 | 4.373% | 4.495% | 98.69% | 98.42% | 0 | 0 | 0 | 2020 |
| VatMatch's rules | 75102 | 75101 | 1 | 0.001% | 0.006% | 99.65% | 99.12% | 1199 | 1212 | 230 | 2257 |

## Column Typical

| Method | Automatic | Correct | Wrong | Wrong rate | Highest real rate (95%) | Recall | Recall that counts the hard case too | Unclear | Amount differs | Possible duplicate | Nothing found |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Exact | 37523 | 37523 | 0 | 0.000% | 0.008% | 53.39% | 52.44% | 0 | 0 | 0 | 42477 |
| Normalized | 59483 | 59483 | 0 | 0.000% | 0.005% | 84.88% | 83.37% | 0 | 0 | 0 | 20517 |
| Broad heuristic | 75418 | 67632 | 7786 | 10.324% | 10.508% | 95.74% | 94.88% | 0 | 0 | 0 | 4582 |
| VatMatch's rules | 69153 | 69152 | 1 | 0.001% | 0.007% | 98.78% | 97.03% | 3173 | 3125 | 505 | 4044 |

## Column Messy

| Method | Automatic | Correct | Wrong | Wrong rate | Highest real rate (95%) | Recall | Recall that counts the hard case too | Unclear | Amount differs | Possible duplicate | Nothing found |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Exact | 27638 | 27638 | 0 | 0.000% | 0.011% | 41.53% | 40.06% | 0 | 0 | 0 | 52362 |
| Normalized | 50514 | 50514 | 0 | 0.000% | 0.006% | 76.67% | 73.95% | 0 | 0 | 0 | 29486 |
| Broad heuristic | 73913 | 62533 | 11380 | 15.396% | 15.617% | 93.56% | 91.83% | 0 | 0 | 0 | 6087 |
| VatMatch's rules | 64267 | 64260 | 7 | 0.011% | 0.020% | 97.87% | 94.40% | 5741 | 4805 | 864 | 4323 |

## Column Very messy

| Method | Automatic | Correct | Wrong | Wrong rate | Highest real rate (95%) | Recall | Recall that counts the hard case too | Unclear | Amount differs | Possible duplicate | Nothing found |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Exact | 18932 | 18932 | 0 | 0.000% | 0.016% | 29.02% | 27.27% | 0 | 0 | 0 | 61068 |
| Normalized | 42787 | 42787 | 0 | 0.000% | 0.007% | 67.47% | 63.40% | 0 | 0 | 0 | 37213 |
| Broad heuristic | 72858 | 59777 | 13081 | 17.954% | 18.190% | 92.04% | 89.29% | 0 | 0 | 0 | 7142 |
| VatMatch's rules | 60742 | 60735 | 7 | 0.012% | 0.022% | 96.58% | 90.75% | 8209 | 5549 | 1222 | 4278 |

## Results for each case

The number of records of each case that got each result, all months together.

### Exact

| Case | Records | Matched | Amount differs | Possible duplicate | Not reported or nothing found | Unclear | Matched wrongly |
|---|---|---|---|---|---|---|---|
| Same number | 166431 | 133276 | 0 | 0 | 33155 | 0 | 0 |
| Written differently | 55090 | 0 | 0 | 0 | 55090 | 0 | 0 |
| Shortened | 36107 | 0 | 0 | 0 | 36107 | 0 | 0 |
| One slip | 13588 | 0 | 0 | 0 | 13588 | 0 | 0 |
| Two slips or unrelated | 8003 | 0 | 0 | 0 | 8003 | 0 | 0 |
| Wrong net, VAT or both | 10366 | 0 | 0 | 0 | 10366 | 0 | 0 |
| Credit note not deducted | 4459 | 0 | 0 | 0 | 4459 | 0 | 0 |
| Entered twice | 5268 | 2304 | 0 | 0 | 2964 | 0 | 0 |
| Under the wrong supplier | 4378 | 0 | 0 | 0 | 4378 | 0 | 0 |
| Not reported by the supplier | 16310 | 0 | 0 | 0 | 16310 | 0 | 0 |

### Normalized

| Case | Records | Matched | Amount differs | Possible duplicate | Not reported or nothing found | Unclear | Matched wrongly |
|---|---|---|---|---|---|---|---|
| Same number | 166431 | 166431 | 0 | 0 | 0 | 0 | 0 |
| Written differently | 55090 | 55090 | 0 | 0 | 0 | 0 | 0 |
| Shortened | 36107 | 0 | 0 | 0 | 36107 | 0 | 0 |
| One slip | 13588 | 0 | 0 | 0 | 13588 | 0 | 0 |
| Two slips or unrelated | 8003 | 0 | 0 | 0 | 8003 | 0 | 0 |
| Wrong net, VAT or both | 10366 | 0 | 0 | 0 | 10366 | 0 | 0 |
| Credit note not deducted | 4459 | 0 | 0 | 0 | 4459 | 0 | 0 |
| Entered twice | 5268 | 2634 | 0 | 0 | 2634 | 0 | 0 |
| Under the wrong supplier | 4378 | 0 | 0 | 0 | 4378 | 0 | 0 |
| Not reported by the supplier | 16310 | 0 | 0 | 0 | 16310 | 0 | 0 |

### Broad heuristic

| Case | Records | Matched | Amount differs | Possible duplicate | Not reported or nothing found | Unclear | Matched wrongly |
|---|---|---|---|---|---|---|---|
| Same number | 166431 | 166431 | 0 | 0 | 0 | 0 | 0 |
| Written differently | 55090 | 55090 | 0 | 0 | 0 | 0 | 0 |
| Shortened | 36107 | 24743 | 0 | 0 | 11364 | 0 | 1461 |
| One slip | 13588 | 13577 | 0 | 0 | 11 | 0 | 195 |
| Two slips or unrelated | 8003 | 4055 | 0 | 0 | 3948 | 0 | 362 |
| Wrong net, VAT or both | 10366 | 10363 | 0 | 0 | 3 | 0 | 10363 |
| Credit note not deducted | 4459 | 4435 | 0 | 0 | 24 | 0 | 4435 |
| Entered twice | 5268 | 4980 | 0 | 0 | 288 | 0 | 2346 |
| Under the wrong supplier | 4378 | 2301 | 0 | 0 | 2077 | 0 | 2301 |
| Not reported by the supplier | 16310 | 14194 | 0 | 0 | 2116 | 0 | 14194 |

### VatMatch's rules

| Case | Records | Matched | Amount differs | Possible duplicate | Not reported or nothing found | Unclear | Matched wrongly |
|---|---|---|---|---|---|---|---|
| Same number | 166431 | 166431 | 0 | 0 | 0 | 0 | 0 |
| Written differently | 55090 | 55090 | 0 | 0 | 0 | 0 | 0 |
| Shortened | 36107 | 35937 | 0 | 0 | 0 | 170 | 0 |
| One slip | 13588 | 9156 | 0 | 0 | 0 | 4432 | 0 |
| Two slips or unrelated | 8003 | 0 | 0 | 0 | 5 | 7998 | 0 |
| Wrong net, VAT or both | 10366 | 0 | 10361 | 5 | 0 | 0 | 0 |
| Credit note not deducted | 4459 | 0 | 4330 | 0 | 0 | 129 | 0 |
| Entered twice | 5268 | 2634 | 0 | 2634 | 0 | 0 | 0 |
| Under the wrong supplier | 4378 | 0 | 0 | 21 | 3 | 4354 | 0 |
| Not reported by the supplier | 16310 | 16 | 0 | 161 | 14894 | 1239 | 16 |

## The hard case: two slips or an unrelated number

| Method | Records | Matched right | Matched wrong | Unclear, right invoice suggested | Unclear, not suggested | Other result | Recall that counts them too |
|---|---|---|---|---|---|---|---|
| Exact | 8003 | 0 | 0 | 0 | 0 | 8003 | 47.73% |
| Normalized | 8003 | 0 | 0 | 0 | 0 | 8003 | 79.34% |
| Broad heuristic | 8003 | 3693 | 362 | 0 | 0 | 3948 | 93.79% |
| VatMatch's rules | 8003 | 0 | 0 | 7998 | 0 | 5 | 95.49% |

## Entered twice

Pairs where one record is matched and the other is a Possible duplicate.

| Method | Pairs | One matched, one duplicate |
|---|---|---|
| Exact | 2634 | 0 |
| Normalized | 2634 | 0 |
| Broad heuristic | 2634 | 0 |
| VatMatch's rules | 2634 | 2634 |

## Wrong matches of VatMatch's rules, for each reason

| Reason | Wrong matches |
|---|---|
| SAME_NUMBER | 0 |
| SHORT_NUMBER | 0 |
| MISTYPED_NUMBER | 16 |

MISTYPED_NUMBER is round 3 of docs/design.md: a record with a number one slip away from a real invoice, with amounts within Rs 1.00. The design says that one slip is weak evidence. A record that the supplier did not report can be matched this way to another invoice, and this is the known weakness of the rules.

## Always true, for VatMatch's rules

| Check | Breaks found in 64 months |
|---|---|
| One result for each record | 0 |
| No invoice matched twice | 0 |
| The same answer in any order | 0 |
| Approving half changes nothing else | 0 |

## How to read this

- All methods compare with the amounts left on the invoice after credit notes.
- A match to the invoice of the right answer is correct for the cases Same number, Written differently, Shortened, One slip, Two slips or unrelated, and Entered twice. Every other automatic match is wrong.
- Recall counts only the records whose right answer is a match. The column about the hard case also counts the records where a person decides.
- Records entered twice are in neither recall. Their right answer is one match and one Possible duplicate, and the section Entered twice shows them.
- In the second recall a correct suggestion does not count as found. Only an automatic match to the right invoice does. How often the right invoice was suggested is in the hard-case table.
- The calendar month goes round the year over the 64 months, one month after the other, starting in January 2026.
- The 95% limit is the exact one-sided limit for the number of wrong matches that were seen.
- These rates of mistakes are made up by a generator. They compare methods and do not predict any real company.
