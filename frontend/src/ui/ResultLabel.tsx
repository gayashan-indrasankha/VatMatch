import type { ReactNode } from 'react';
import type { Result } from '../api/types';

export type Outcome = Result | 'APPROVED';

/** Text on background pairs of docs/design.md#screens. All were measured above 4.5:1. */
const LOOK: Record<Outcome, { word: string; colours: string; icon: ReactNode }> = {
  MATCHED: {
    word: 'Matched',
    colours: 'bg-green-100 text-green-800',
    icon: <path d="M3 8.5l3.2 3.2L13 4.8" />,
  },
  AMOUNT_DIFFERS: {
    word: 'Amount differs',
    colours: 'bg-amber-100 text-amber-900',
    icon: <path d="M3 5.5h10M3 10.5h10M10 2.5l-4 11" />,
  },
  POSSIBLE_DUPLICATE: {
    word: 'Possible duplicate',
    colours: 'bg-purple-100 text-purple-800',
    icon: <path d="M5.5 5.5h7v7h-7zM3.5 10.5v-7h7" />,
  },
  NOT_REPORTED: {
    word: 'Not reported by supplier',
    colours: 'bg-blue-100 text-blue-800',
    icon: <path d="M3 3l10 10M13 3L3 13" />,
  },
  UNCLEAR: {
    word: 'Unclear',
    colours: 'bg-slate-200 text-slate-800',
    icon: <path d="M6 6a2 2 0 1 1 3 1.7c-.7.4-1 .8-1 1.6M8 12v.5" />,
  },
  APPROVED: {
    word: 'Approved',
    colours: 'bg-teal-100 text-teal-800',
    icon: <path d="M2.5 8.5l2.7 2.7 3.3-4.2M8.2 11.2l.3.3L13.5 5" />,
  },
};

export const resultWord = (outcome: Outcome) => LOOK[outcome].word;

/** A result is always an icon and a word, never only a colour. */
export function ResultLabel({ outcome }: { outcome: Outcome }) {
  const { word, colours, icon } = LOOK[outcome];
  return (
    <span className={`inline-flex items-center gap-1 rounded px-2 py-0.5 text-sm font-medium ${colours}`}>
      <svg aria-hidden="true" viewBox="0 0 16 16" className="size-4 fill-none stroke-current stroke-2" strokeLinecap="round" strokeLinejoin="round">
        {icon}
      </svg>
      {word}
    </span>
  );
}
