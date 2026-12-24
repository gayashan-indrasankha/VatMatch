/** Money arrives as text such as "1800.00". Add it as whole cents, never as floating point. */
export function toCents(amount: string): number {
  const match = /^(-?)(\d+)\.(\d{2})$/.exec(amount);
  if (!match) throw new Error(`Not an amount with two decimals: ${amount}`);
  const cents = Number(match[2]) * 100 + Number(match[3]);
  return match[1] === '-' ? -cents : cents;
}

/** Whole cents as `Rs 1,800.00`. */
export function formatCents(cents: number): string {
  const sign = cents < 0 ? '-' : '';
  const abs = Math.abs(cents);
  const rupees = Math.floor(abs / 100).toLocaleString('en-US');
  return `${sign}Rs ${rupees}.${String(abs % 100).padStart(2, '0')}`;
}

export const formatMoney = (amount: string) => formatCents(toCents(amount));

const MONTH = /^(20\d{2})-(0[1-9]|1[0-2])$/;

/** Whether text fits the Month pattern of the contract. */
export const isMonth = (month: string) => MONTH.test(month);

/** "2026-10" as "October 2026". */
export function formatMonth(month: string): string {
  const match = MONTH.exec(month);
  if (!match) return month;
  return new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, 1)).toLocaleDateString('en-GB', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  });
}
