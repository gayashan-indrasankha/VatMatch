import type { ReactNode } from 'react';
import { HonestyLine } from './HonestyLine';

/** The line above every page (R20). In demo mode it also has the button that resets everything. */
export function Strip({ children }: { children?: ReactNode }) {
  return (
    <div className="on-navy z-30 flex min-h-9 items-center justify-between gap-4 border-b border-navy-line px-5 py-1.5 text-2xs lg:sticky lg:top-0 lg:h-9">
      <HonestyLine />
      {children}
    </div>
  );
}
