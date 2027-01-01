import type { ReactNode } from 'react';

/** Line drawings on a grid of 16. They are for the eye only, so each one stands next to a word. */
const DRAWING = {
  month: <path d="M2.5 4.5a1 1 0 0 1 1-1h9a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1h-9a1 1 0 0 1-1-1zM2.5 6.8h11M5.3 2v2.6M10.7 2v2.6" />,
  records: <path d="M2.5 3.5h11M2.5 6.5h11M2.5 9.5h11M2.5 12.5h7" />,
  suppliers: <path d="M2.5 13.5v-8l4.5-3v11M7 6.5l6.5 2v5M1.5 13.5h13M4.7 7v.1M4.7 9.8v.1M10.2 10.6v.1" />,
  unrecorded: <path d="M9.5 2h-5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h7a1 1 0 0 0 1-1V5zM9.3 2.2V5.2h3M6 9.6h4" />,
  imports: <path d="M8 10V2.5M5 5.3l3-3 3 3M2.5 9.5v3a1 1 0 0 0 1 1h9a1 1 0 0 0 1-1v-3" />,
  history: <path d="M2.3 8a5.7 5.7 0 1 0 1.9-4.2L2.5 5.3M2.5 2.3v3h3M8 5v3.2l2.2 1.3" />,
  search: <path d="M7 11.5a4.5 4.5 0 1 0 0-9 4.5 4.5 0 0 0 0 9zM10.3 10.3l3.2 3.2" />,
  left: <path d="M9.8 3.8 5.6 8l4.2 4.2" />,
  right: <path d="M6.2 3.8 10.4 8l-4.2 4.2" />,
  download: <path d="M8 2.5V10M5 7.2l3 3 3-3M2.8 13.3h10.4" />,
  file: <path d="M9.5 2h-5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h7a1 1 0 0 0 1-1V5zM9.3 2.2V5.2h3" />,
} satisfies Record<string, ReactNode>;

export type IconName = keyof typeof DRAWING;

export function Icon({ name, className = 'size-4' }: { name: IconName; className?: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 16 16" className={`shrink-0 fill-none stroke-current stroke-[1.4] ${className}`} strokeLinecap="round" strokeLinejoin="round">
      {DRAWING[name]}
    </svg>
  );
}

/** The mark of VatMatch: a V whose two arms are the two sides that have to meet. */
export function Mark({ className = 'size-7' }: { className?: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 32 32" className={`shrink-0 ${className}`}>
      <rect width="32" height="32" rx="7" className="fill-blue" />
      <path d="M6.5 8h5.6l4 11.4-2.7 6.1z" className="fill-white" />
      <path d="M25.5 8h-5.6l-6.5 17.5h5.2z" fill="#a9cdfb" />
    </svg>
  );
}

const SIGN = {
  same: <path d="M3.5 6h9M3.5 10h9" />,
  accepted: <path d="M3.2 6.6c1.6-1.7 3.2-1.5 4.8-.5s3.2 1.2 4.8-.5M3.2 10.9c1.6-1.7 3.2-1.5 4.8-.5s3.2 1.2 4.8-.5" />,
  different: <path d="M3.5 6h9M3.5 10h9M10.2 2.8l-4.4 10.4" />,
  nothing: <path d="M5 8h6" />,
};

export type Comparison = keyof typeof SIGN;

/** Equal, nearly equal, not equal, or a dash when nothing is compared, between the two sides. Both values stand next to it, so it is hidden from a screen reader. */
export function Sign({ of, className = 'size-4' }: { of: Comparison; className?: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 16 16" className={`shrink-0 fill-none stroke-current stroke-[1.7] ${className}`} strokeLinecap="round" strokeLinejoin="round">
      {SIGN[of]}
    </svg>
  );
}
