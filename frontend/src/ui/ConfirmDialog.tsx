import { useEffect, useRef, type ReactNode } from 'react';

/**
 * A real dialog. Escape closes it and focus returns to the button that opened it,
 * because showModal() and close() of the browser do both.
 */
export function ConfirmDialog(props: {
  open: boolean;
  title: string;
  confirmLabel: string;
  busy?: boolean;
  error?: string | undefined;
  onConfirm: () => void;
  onCancel: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const { open, onCancel } = props;

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="dialog-title"
      onClose={onCancel}
      className="m-auto w-[min(32rem,calc(100vw-2rem))] rounded-lg border border-slate-400 p-5 backdrop:bg-slate-900/50"
    >
      <h2 id="dialog-title" className="text-lg font-semibold">
        {props.title}
      </h2>
      <div className="mt-2 space-y-2">{props.children}</div>
      {props.error ? (
        <p role="alert" className="mt-2 text-red-800">
          {props.error}
        </p>
      ) : null}
      <div className="mt-4 flex justify-end gap-2">
        <button type="button" onClick={onCancel} className="rounded border border-slate-500 px-3 py-1.5 hover:bg-slate-100">
          Cancel
        </button>
        <button
          type="button"
          disabled={props.busy}
          onClick={props.onConfirm}
          className="rounded bg-blue-800 px-3 py-1.5 font-medium text-white hover:bg-blue-900 disabled:opacity-60"
        >
          {props.busy ? 'Working...' : props.confirmLabel}
        </button>
      </div>
    </dialog>
  );
}
