import { Icon } from './icons';
import { plural } from './money';

/** Previous and next page, and where the reader is. The first page is 0, the words count from 1. One page alone needs no buttons. `what` is the plural, such as "events"; the singular drops its last letter. */
export function Pager({ page, size, total, what, onPage }: { page: number; size: number; total: number; what: string; onPage: (page: number) => void }) {
  const pages = Math.max(1, Math.ceil(total / size));
  return (
    <nav aria-label={`Pages of ${what}`} className="flex flex-wrap items-center justify-between gap-3 pt-3">
      <span className="text-xs text-ink-2 tabular-nums">Page {page + 1} of {pages}, {plural(total, what.slice(0, -1), what)}</span>
      {pages > 1 ? <span className="flex gap-2">
        <button type="button" disabled={page === 0} onClick={() => onPage(page - 1)} className="btn btn-secondary btn-small"><Icon name="left" className="-ml-1 size-3.5" />Previous page</button>
        <button type="button" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)} className="btn btn-secondary btn-small">Next page<Icon name="right" className="-mr-1 size-3.5" /></button>
      </span> : null}
    </nav>
  );
}
