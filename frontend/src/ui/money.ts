/** Money arrives as text such as "1800.00". Add it as whole cents, never as floating point. */
export function toCents(amount: string): number {
  const match = /^(-?)(\d+)\.(\d{2})$/.exec(amount);
  if (!match) throw new Error(`Not an amount with two decimals: ${amount}`);
  const cents = Number(match[2]) * 100 + Number(match[3]);
  return match[1] === '-' ? -cents : cents;
}

/** Do two amounts agree within Rs 1.00? This is the tolerance of the matching rules, "2. Compare two numbers" in docs/design.md. */
export const agree = (one: string, other: string) => Math.abs(toCents(one) - toCents(other)) <= 100;

/** Is something left on an invoice? Without it no amount agrees, not even one of a few cents. */
export const somethingLeft = (net: string, vat: string) => toCents(net) > 0 && toCents(vat) > 0;

/** Whole cents as `Rs 1,800.00`. */
export function formatCents(cents: number): string {
  const sign = cents < 0 ? '-' : '';
  const abs = Math.abs(cents);
  const rupees = Math.floor(abs / 100).toLocaleString('en-US');
  return `${sign}Rs ${rupees}.${String(abs % 100).padStart(2, '0')}`;
}

export const formatMoney = (amount: string) => formatCents(toCents(amount));

/** A whole number with thousands separators, as `4,412`. */
export const formatCount = (n: number) => n.toLocaleString('en-US');

const MONTH_NAMES = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** "2026-10-05" as "5 Oct 2026". Anything else is shown as it came. */
export function formatDate(date: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(date);
  const name = match ? MONTH_NAMES[Number(match[2]) - 1] : undefined;
  return match && name ? `${Number(match[3])} ${name} ${match[1]}` : date;
}

/** A moment as "31 Oct 2026, 10:00 UTC". The offset of the text is respected, so the time is right whatever the server wrote. */
export function formatDateTime(moment: string): string {
  const date = new Date(moment);
  if (Number.isNaN(date.getTime())) return moment;
  const utc = date.toISOString();
  return `${formatDate(utc)}, ${utc.slice(11, 16)} UTC`;
}

/** "1 file" or "3 files". */
export const plural = (n: number, one: string, many: string) => `${formatCount(n)} ${n === 1 ? one : many}`;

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
