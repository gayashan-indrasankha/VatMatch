import type { ReactNode } from 'react';
import type { Result } from '../api/types';

export type Outcome = Result | 'APPROVED';

/** Green is fine, red does not agree, amber needs a person to look. The icon and the word say which result it is. */
const LOOK: Record<Outcome, { word: string; text: string; background: string; icon: ReactNode }> = {
  MATCHED: {
    word: 'Matched',
    text: 'text-green-ink',
    background: 'bg-green-soft',
    icon: <path d="M3 8.5l3.2 3.2L13 4.8" />,
  },
  AMOUNT_DIFFERS: {
    word: 'Amount differs',
    text: 'text-red-ink',
    background: 'bg-red-soft',
    icon: <path d="M3 5.5h10M3 10.5h10M10 2.5l-4 11" />,
  },
  POSSIBLE_DUPLICATE: {
    word: 'Possible duplicate',
    text: 'text-amber-ink',
    background: 'bg-amber-soft',
    icon: <path d="M5.8 5.8h7v7h-7zM3.2 10.2v-7h7" />,
  },
  NOT_REPORTED: {
    word: 'Not reported by supplier',
    text: 'text-red-ink',
    background: 'bg-red-soft',
    icon: <path d="M3.5 3.5l9 9M12.5 3.5l-9 9" />,
  },
  UNCLEAR: {
    word: 'Unclear',
    text: 'text-amber-ink',
    background: 'bg-amber-soft',
    icon: <path d="M5.5 5.8a2.5 2.5 0 1 1 3.8 2.1c-.8.5-1.3 1-1.3 1.9M8 12.6v.2" />,
  },
  APPROVED: {
    word: 'Approved',
    text: 'text-green-ink',
    background: 'bg-green-soft',
    icon: <path d="M1.8 8.6l2.7 2.7 4.6-6M7.6 10.8l.6.5 5.9-6.6" />,
  },
};

export const resultWord = (outcome: Outcome) => LOOK[outcome].word;

function Drawing({ outcome, className }: { outcome: Outcome; className: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 16 16" className={`shrink-0 fill-none stroke-current stroke-[1.9] ${className}`} strokeLinecap="round" strokeLinejoin="round">
      {LOOK[outcome].icon}
    </svg>
  );
}

/** The icon of a result alone, in its colour, for a place where the word stands next to it. */
export function ResultIcon({ outcome }: { outcome: Outcome }) {
  return <Drawing outcome={outcome} className={`size-3.5 ${LOOK[outcome].text}`} />;
}

/** A result is always an icon and a word, never only a colour. */
export function ResultLabel({ outcome }: { outcome: Outcome }) {
  const { word, text, background } = LOOK[outcome];
  return (
    <span className={`inline-flex h-5.5 items-center gap-1 rounded px-1.5 text-xs font-semibold whitespace-nowrap ${text} ${background}`}>
      <Drawing outcome={outcome} className="size-3.5" />
      {word}
    </span>
  );
}
