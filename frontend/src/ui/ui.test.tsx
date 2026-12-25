import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Pager } from './Pager';
import { ResultLabel, type Outcome } from './ResultLabel';
import { formatCents, formatMoney, formatMonth, toCents } from './money';

describe('money', () => {
  it('adds whole cents and shows rupees with separators', () => {
    expect(formatCents(toCents('1800.00') + toCents('0.10') + toCents('0.20'))).toBe('Rs 1,800.30');
    expect(formatMoney('31204118.20')).toBe('Rs 31,204,118.20');
    expect(formatMoney('-5000.05')).toBe('Rs -5,000.05'.replace('Rs -', '-Rs '));
  });
  it('refuses text that is not an amount', () => {
    expect(() => toCents('18')).toThrow();
  });
  it('names a month', () => {
    expect(formatMonth('2026-10')).toBe('October 2026');
  });
});

describe('ResultLabel', () => {
  const words: [Outcome, string, string, string][] = [
    ['MATCHED', 'Matched', 'text-green-800', 'bg-green-100'],
    ['AMOUNT_DIFFERS', 'Amount differs', 'text-amber-900', 'bg-amber-100'],
    ['POSSIBLE_DUPLICATE', 'Possible duplicate', 'text-purple-800', 'bg-purple-100'],
    ['NOT_REPORTED', 'Not reported by supplier', 'text-blue-800', 'bg-blue-100'],
    ['UNCLEAR', 'Unclear', 'text-slate-800', 'bg-slate-200'],
    ['APPROVED', 'Approved', 'text-teal-800', 'bg-teal-100'],
  ];
  it.each(words)('%s has a word, an icon and the measured colours', (outcome, word, text, background) => {
    const { container } = render(<ResultLabel outcome={outcome} />);
    expect(screen.getByText(word)).toHaveClass(text, background);
    expect(container.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
  });
});

describe('Pager', () => {
  it.each([[1, 'Page 1 of 1, 1 record'], [2, 'Page 1 of 1, 2 records'], [0, 'Page 1 of 1, 0 records']])('counts %i in the right number', (total, words) => {
    render(<Pager page={0} size={50} total={total} what="records" onPage={() => undefined} />);
    expect(screen.getByText(words)).toBeVisible();
  });
});
