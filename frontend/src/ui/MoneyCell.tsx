import { formatMoney } from './money';

/** An amount, aligned right, with figures of equal width. */
export function Money({ amount }: { amount: string }) {
  return <span className="block whitespace-nowrap text-right tabular-nums">{formatMoney(amount)}</span>;
}
