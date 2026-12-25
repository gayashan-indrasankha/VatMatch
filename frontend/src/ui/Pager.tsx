import { plural } from './money';

const button = 'rounded border border-slate-500 px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500';

/** Previous and next page, and where the reader is. The first page is 0, the words count from 1. `what` is the plural, such as "events"; the singular drops its last letter. */
export function Pager({ page, size, total, what, onPage }: { page: number; size: number; total: number; what: string; onPage: (page: number) => void }) {
  const pages = Math.max(1, Math.ceil(total / size));
  return (
    <nav aria-label={`Pages of ${what}`} className="flex flex-wrap items-center gap-3 text-sm">
      <button type="button" disabled={page === 0} onClick={() => onPage(page - 1)} className={button}>Previous page</button>
      <span>Page {page + 1} of {pages}, {plural(total, what.slice(0, -1), what)}</span>
      <button type="button" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)} className={button}>Next page</button>
    </nav>
  );
}
