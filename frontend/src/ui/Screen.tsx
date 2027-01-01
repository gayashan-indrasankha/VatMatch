import { useEffect, useRef, type ReactNode } from 'react';
import { Link } from 'react-router';
import { Icon } from './icons';

type Props = {
  /** The name of the page, for the browser and for the heading. */
  title: string;
  /** How the heading looks, when it is more than the plain title. It has to read as the title. */
  heading?: ReactNode;
  /** One line below the heading, such as the run that the list comes from. */
  meta?: ReactNode;
  /** What a person can start here. It stands on the right of the heading. */
  actions?: ReactNode;
  /** The way back to the list that this page belongs to. */
  back?: { to: string; words: string };
  /** Puts the focus on the heading, for a page that takes the place of another one in front of the person. */
  focusHeading?: boolean;
  children?: ReactNode;
};

/** The page title and the one h1. The honesty line is in the frame, and on the sign-in screen. */
export function Screen({ title, heading, meta, actions, back, focusHeading = false, children }: Props) {
  const h1 = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    document.title = `${title} - VatMatch`;
  }, [title]);
  useEffect(() => {
    if (focusHeading) h1.current?.focus();
  }, [focusHeading]);
  return (
    <section>
      {back ? (
        <p className="mb-3">
          <Link to={back.to} className="inline-flex items-center gap-1 text-xs font-medium text-ink-2 underline decoration-transparent underline-offset-[3px] hover:text-blue-ink hover:decoration-blue-ink">
            <Icon name="left" className="-ml-1 size-3.5" />{back.words}
          </Link>
        </p>
      ) : null}
      <div className="mb-6 flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0 space-y-1">
          <h1 ref={h1} tabIndex={focusHeading ? -1 : undefined} className="font-display text-2xl leading-8 font-semibold text-navy tracking-[-0.01em] focus-visible:outline-none">{heading ?? title}</h1>
          {meta}
        </div>
        {actions ? <div className="flex flex-wrap items-center gap-2">{actions}</div> : null}
      </div>
      {children}
    </section>
  );
}

/** "Records, October 2026", with the month in a lighter tone. */
export function OfMonth({ what, month }: { what: string; month: string }) {
  return <>{what}, <span className="font-normal text-ink-3">{month}</span></>;
}

/** The heading of a part of a page. */
export const partHeading = 'font-display text-base font-semibold';
