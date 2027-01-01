import { useEffect, useRef } from 'react';
import { partHeading } from '../../ui/Screen';

type Props = {
  to: string;
  code: string;
  /** What "Use this code" will do, when the page has not said it yet. */
  explanation?: string;
  /** Whether the button is the main one of the page. */
  primary: boolean;
  busy: boolean;
  onUse: () => void;
  /** Moves the focus to this part when it appears, and brings all of it into sight. */
  takeFocus?: boolean;
};

/**
 * Nothing is sent to a demo account, so the code is shown as the email that a person would have got.
 * The words are those of the email that the server sends.
 */
export function DemoEmail({ to, code, explanation, primary, busy, onUse, takeFocus = false }: Props) {
  const part = useRef<HTMLElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    if (!takeFocus) return;
    heading.current?.focus({ preventScroll: true });
    // The button below the email is what the person came for, and focus alone would show the heading only.
    // The test environment has no scrolling, hence the question mark.
    part.current?.scrollIntoView?.({ block: 'nearest' });
  }, [takeFocus, code]);
  return (
    <section ref={part} aria-labelledby="mail-title" className="mt-8 scroll-mb-4">
      <h2 id="mail-title" ref={heading} tabIndex={-1} className={`${partHeading} focus-visible:outline-none`}>The email that would have been sent</h2>
      <div className="mt-3 rounded-lg border border-line">
        <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5 border-b border-line px-4 py-2.5 text-xs">
          <dt className="text-ink-3">To</dt>
          <dd className="wrap-anywhere">{to}</dd>
          <dt className="text-ink-3">Subject</dt>
          <dd>Your VatMatch code</dd>
        </dl>
        <div className="space-y-2.5 px-4 py-3">
          <p>Your code to sign in to VatMatch is <strong className="font-mono text-base font-semibold">{code}</strong></p>
          <p>It works once, within 10 minutes.</p>
          <p>Do not give the code to anyone.</p>
          <p>If you did not try to sign in, somebody else may know your password. Nobody can sign in with it without this code. Tell your administrator.</p>
        </div>
      </div>
      <button type="button" onClick={onUse} disabled={busy} aria-describedby={explanation ? 'mail-use' : undefined} className={`btn mt-3 h-10 w-full ${primary ? 'btn-primary' : 'btn-secondary'}`}>
        Use this code
      </button>
      {explanation ? <p id="mail-use" className="mt-1.5 text-xs text-ink-2">{explanation}</p> : null}
    </section>
  );
}
