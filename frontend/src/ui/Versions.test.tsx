import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { RecordChange, RecordVersion } from '../api/types';
import { ChangesList } from './Versions';

const before: RecordVersion = {
  supplierTin: '999100001', invoiceNumber: '26OCT_COL_00140', invoiceDate: '2026-10-12', net: '40000.00', vat: '7200.00',
  result: 'AMOUNT_DIFFERS', reason: 'AMOUNTS_DIFFER', difference: 'VAT', matchedNumber: '26OCT_COL_00140', netLeft: '40000.00', vatLeft: '7000.00',
};
const change = (after: RecordVersion): RecordChange => ({ run: 19, kind: 'RESULT_CHANGED', fileName: 'credit-notes.zip', by: 'nimal', at: '2026-11-02T09:00:00Z', before, after });

describe('ChangesList', () => {
  it('[R22] says when only the reason changed, in words, and still shows the old and the new reason', () => {
    render(<ChangesList changes={[change({ ...before, reason: 'CREDIT_NOTE_NOT_DEDUCTED' })]} />);
    expect(screen.getByText('Reason "amounts differ" became "credit note not deducted"')).toBeVisible();
  });

  it('[R22] shows both labels when the kind of difference changed, and says what the second one is', () => {
    render(<ChangesList changes={[change({ ...before, difference: 'BOTH' })]} />);
    expect(screen.getByText('in VAT')).toBeVisible();
    expect(screen.getByText('in net and VAT')).toBeVisible();
    expect(screen.getByText('became')).toBeInTheDocument();
    expect(screen.getByText('Difference in VAT became net and VAT')).toBeVisible();
  });
});
