import { useEffect, type ReactNode } from 'react';

/** The page title and the one h1. The honesty line is in the frame, and on the sign-in screen. */
export function Screen({ title, children }: { title: string; children?: ReactNode }) {
  useEffect(() => {
    document.title = `${title} - VatMatch`;
  }, [title]);
  return (
    <section className="space-y-3">
      <h1 className="text-xl font-semibold">{title}</h1>
      {children}
    </section>
  );
}
