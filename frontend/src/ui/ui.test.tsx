import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Pager } from './Pager';
import css from '../index.css?raw';
import { ResultLabel, type Outcome } from './ResultLabel';
import { agree, formatCents, formatMoney, formatMonth, toCents } from './money';

describe('money', () => {
  it('adds whole cents and shows rupees with separators', () => {
    expect(formatCents(toCents('1800.00') + toCents('0.10') + toCents('0.20'))).toBe('Rs 1,800.30');
    expect(formatMoney('31204118.20')).toBe('Rs 31,204,118.20');
    expect(formatMoney('-5000.05')).toBe('Rs -5,000.05'.replace('Rs -', '-Rs '));
  });
  it('refuses text that is not an amount', () => {
    expect(() => toCents('18')).toThrow();
  });
  it('says that amounts agree up to Rs 1.00, as the matching rules do', () => {
    expect(agree('1800.00', '1799.00')).toBe(true);
    expect(agree('1799.00', '1800.00')).toBe(true);
    expect(agree('1800.00', '1798.99')).toBe(false);
  });
  it('names a month', () => {
    expect(formatMonth('2026-10')).toBe('October 2026');
  });
});

/** The colour of a token in index.css, and how well two of them can be told apart (WCAG 2.2, relative luminance). */
function luminance(token: string) {
  const hex = new RegExp(`--color-${token}: #([0-9a-f]{6});`).exec(css)?.[1];
  if (!hex) throw new Error(`index.css has no colour ${token}`);
  const [r = 0, g = 0, b = 0] = [0, 2, 4].map((at) => {
    const part = Number.parseInt(hex.slice(at, at + 2), 16) / 255;
    return part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
function contrast(one: string, other: string) {
  const [dark = 0, light = 0] = [luminance(one), luminance(other)].sort((a, b) => a - b);
  return (light + 0.05) / (dark + 0.05);
}

describe('ResultLabel', () => {
  const words: [Outcome, string, string][] = [
    ['MATCHED', 'Matched', 'green'],
    ['AMOUNT_DIFFERS', 'Amount differs', 'red'],
    ['POSSIBLE_DUPLICATE', 'Possible duplicate', 'amber'],
    ['NOT_REPORTED', 'Not reported by supplier', 'red'],
    ['UNCLEAR', 'Unclear', 'amber'],
    ['APPROVED', 'Approved', 'green'],
  ];
  it.each(words)('%s has a word, an icon and the measured colours', (outcome, word, colour) => {
    const { container } = render(<ResultLabel outcome={outcome} />);
    expect(screen.getByText(word)).toHaveClass(`text-${colour}-ink`, `bg-${colour}-soft`);
    expect(container.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
    expect(contrast(`${colour}-ink`, `${colour}-soft`)).toBeGreaterThanOrEqual(4.5);
  });
});

describe('the colours of text', () => {
  it.each([
    ['ink', 'canvas'], ['ink-2', 'canvas'], ['ink-3', 'canvas'], ['ink-2', 'line'], ['ink-3', 'teal-faint'], ['ink', 'teal-soft'], ['ink', 'red-soft'], ['ink', 'amber-soft'],
    ['blue-ink', 'red-soft'], ['ink-2', 'red-soft'], ['ink-2', 'blue-soft'],
    ['blue-ink', 'canvas'], ['blue-ink', 'blue-soft'], ['blue-ink', 'teal-faint'], ['white', 'blue-fill'], ['white', 'blue-dark'], ['white', 'red'], ['white', 'red-ink'],
    ['white', 'navy'], ['white', 'navy-2'], ['navy-ink', 'navy'], ['navy-ink', 'navy-2'],
  ])('%s on %s has a contrast of at least 4.5', (text, background) => {
    expect(contrast(text, background)).toBeGreaterThanOrEqual(4.5);
  });
});

describe('Pager', () => {
  it.each([[1, 'Page 1 of 1, 1 record'], [2, 'Page 1 of 1, 2 records'], [0, 'Page 1 of 1, 0 records']])('counts %i in the right number', (total, words) => {
    render(<Pager page={0} size={50} total={total} what="records" onPage={() => undefined} />);
    expect(screen.getByText(words)).toBeVisible();
    expect(screen.queryByRole('button')).toBeNull();
  });
  it('has buttons as soon as there is a second page', () => {
    render(<Pager page={0} size={50} total={51} what="records" onPage={() => undefined} />);
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Next page' })).toBeEnabled();
  });
});
