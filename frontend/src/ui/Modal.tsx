import { useEffect, useRef, type ReactNode } from 'react';
import { createPortal } from 'react-dom';

/**
 * Tab and Shift+Tab go round inside the dialog, so the focus cannot reach the page behind it. The focus may be on an element that Tab does not
 * visit (the heading, or a message with tabindex -1). From there, Tab goes to the next element after it and Shift+Tab to the one before it.
 */
function keepFocusInside(event: React.KeyboardEvent, box: HTMLElement | null) {
  if (!box) return;
  const tabbable = Array.from(box.querySelectorAll<HTMLElement>('input, button, a[href], select, textarea, [tabindex]')).filter(
    (item) => !(item as HTMLButtonElement).disabled && item.tabIndex >= 0,
  );
  const first = tabbable[0];
  const last = tabbable[tabbable.length - 1];
  if (!first || !last) {
    event.preventDefault();
    return;
  }
  const active = document.activeElement;
  if (!(active instanceof HTMLElement) || !box.contains(active)) {
    event.preventDefault();
    (event.shiftKey ? last : first).focus();
    return;
  }
  const isBefore = (item: HTMLElement) => item !== active && Boolean(item.compareDocumentPosition(active) & Node.DOCUMENT_POSITION_FOLLOWING);
  const isAfter = (item: HTMLElement) => item !== active && !isBefore(item);
  const target = event.shiftKey ? (tabbable.filter(isBefore).pop() ?? last) : (tabbable.find(isAfter) ?? first);
  // Inside the list the browser already goes to the right place. Anywhere else, the trap chooses.
  if (!tabbable.includes(active) || (event.shiftKey ? active === first : active === last)) {
    event.preventDefault();
    target.focus();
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
          if (event.key === 'Tab') keepFocusInside(event, box.current);
        }}
      >
        <h2 id="modal-title" ref={heading} tabIndex={-1} className="text-lg font-semibold">{title}</h2>
        {children}
      </dialog>
    </div>,
    document.body,
  );
}
