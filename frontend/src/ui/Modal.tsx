import { useEffect, useRef, type ReactNode } from 'react';
import { createPortal } from 'react-dom';

/** Tab and Shift+Tab go round inside the dialog, so the focus cannot reach the page behind it. */
function keepFocusInside(event: React.KeyboardEvent, box: HTMLElement | null, heading: HTMLElement | null) {
  if (!box) return;
  const items = Array.from(box.querySelectorAll<HTMLElement>('input, button, a[href], select, textarea')).filter((item) => !(item as HTMLButtonElement).disabled);
  const first = items[0];
  const last = items[items.length - 1];
  if (!first || !last) {
    event.preventDefault();
    return;
  }
  const active = document.activeElement;
  if (event.shiftKey && (active === first || active === heading)) {
    event.preventDefault();
    last.focus();
  } else if (!event.shiftKey && active === last) {
    event.preventDefault();
    first.focus();
  }
}

/**
 * A dialog over the page, with the pattern of the upload dialog: the heading takes the focus, Tab stays inside, Escape closes it
 * unless it is busy, the page behind is inert, and the focus goes back to the element that opened it.
 */
export function Modal({ title, busy = false, onClose, children }: { title: string; busy?: boolean; onClose: () => void; children: ReactNode }) {
  const heading = useRef<HTMLHeadingElement>(null);
  const box = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    // The opener is read before the page becomes inert, because a browser takes the focus away from what becomes inert.
    const opener = document.activeElement;
    const made: HTMLElement[] = [];
    for (const child of Array.from(document.body.children)) {
      if (child instanceof HTMLElement && !child.contains(box.current) && !child.hasAttribute('inert')) {
        child.setAttribute('inert', '');
        made.push(child);
      }
    }
    heading.current?.focus();
    return () => {
      // Inert goes first: a browser refuses to focus anything inside an inert part of the page.
      made.forEach((child) => { child.removeAttribute('inert'); });
      if (opener instanceof HTMLElement) opener.focus();
    };
  }, []);

  return createPortal(
    <div className="fixed inset-0 z-10 flex items-start justify-center overflow-y-auto bg-slate-900/40 p-4">
      <dialog
        ref={box}
        open
        aria-modal="true"
        aria-labelledby="modal-title"
        className="static w-full max-w-xl space-y-3 rounded border border-slate-500 bg-white p-4 text-slate-900 shadow-lg"
        onKeyDown={(event) => {
          if (event.key === 'Escape' && !busy) onClose();
          if (event.key === 'Tab') keepFocusInside(event, box.current, heading.current);
        }}
      >
        <h2 id="modal-title" ref={heading} tabIndex={-1} className="text-lg font-semibold">{title}</h2>
        {children}
      </dialog>
    </div>,
    document.body,
  );
}
