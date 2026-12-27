import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { ApiError, addNote } from '../../api/client';
import type { Decision } from '../../api/types';
import { DECISION_WORD } from '../../ui/Versions';

const DECISIONS: Decision[] = ['ASKED_SUPPLIER', 'FIXING_OUR_BOOKS', 'NO_ACTION', 'OTHER'];
const MAX = 500;

/** What the server said, in words for the person. A note never changes a result, so nothing else is affected. */
function failure(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 409) return 'The note was not saved. This record is Matched now, so there is nothing to decide. Reload the record to see its result.';
    if (error.status === 403) {
      if (error.problem?.code === 'WRONG_ROLE') return 'The note was not saved. Only a preparer can write notes, and your role is another.';
      if (error.problem?.code === 'CSRF_TOKEN_MISSING') return 'The note was not saved. The security token of this page is missing or has expired. Reload the page and try again.';
      return 'The note was not saved. The server refused it.';
    }
    if (error.status === 404) return 'The note was not saved. This record was removed by a later upload.';
    // The generated types do not list a 503 for notes yet, so it is read by the status of the error and not by a type.
    if (error.status === 503) return `Another change is running. The note was not saved. Try again ${error.retryAfter ? `in ${error.retryAfter} seconds` : 'in a moment'}.`;
    if (error.status === 507) return `The note was not saved. ${error.problem?.detail ?? 'The demo is full.'} A reset of the demo empties it.`;
    if (error.status === 400) return 'The note was not saved. The server did not accept the decision or the comment. Check both and save again.';
  }
  return 'The note could not be saved. Nothing was changed. Try again.';
}

/** The form to write a note (R21). Only a preparer sees it, and only for a record that is not Matched. */
export function NoteForm({ recordId }: { recordId: number }) {
  const client = useQueryClient();
  const [decision, setDecision] = useState<Decision | ''>('');
  const [comment, setComment] = useState('');
  const [saved, setSaved] = useState(false);
  const [missing, setMissing] = useState(false);

  const save = useMutation({
    mutationFn: () => addNote(recordId, { decision: decision as Decision, ...(comment.trim() ? { note: comment.trim() } : {}) }),
    onSuccess: async () => {
      setDecision('');
      setComment('');
      setSaved(true);
      await Promise.all([
        client.invalidateQueries({ queryKey: ['record', recordId] }),
        client.invalidateQueries({ queryKey: ['record-history'] }),
        client.invalidateQueries({ queryKey: ['history'] }),
        client.invalidateQueries({ queryKey: ['records'] }),
      ]);
    },
  });

  const needsComment = decision === 'OTHER' && comment.trim() === '';
  return (
    <form
      aria-label="Write a note"
      className="space-y-2 rounded border border-slate-300 p-3 text-sm"
      onSubmit={(event) => {
        event.preventDefault();
        setSaved(false);
        if (decision === '' || needsComment) {
          setMissing(true);
          return;
        }
        setMissing(false);
        save.mutate();
      }}
    >
      <fieldset className="space-y-1">
        <legend className="font-medium">What did you decide?</legend>
        {DECISIONS.map((value) => (
          <label key={value} className="mr-4 inline-flex items-center gap-1">
            <input type="radio" name="decision" value={value} checked={decision === value} onChange={() => { setDecision(value); setSaved(false); }} />
            {DECISION_WORD[value]}
          </label>
        ))}
      </fieldset>
      <label className="flex flex-col gap-0.5">
        <span>Comment{decision === 'OTHER' ? ' (needed for Other)' : ' (optional)'}</span>
        <textarea value={comment} maxLength={MAX} rows={2} onChange={(event) => setComment(event.target.value)} className="rounded border border-slate-500 bg-white px-2 py-1" />
        <span className="text-slate-700">{comment.length} of {MAX} characters. A note never changes the result and never makes a record approvable.</span>
      </label>
      {missing ? <p role="alert" className="font-medium text-red-900">{decision === '' ? 'Choose what you decided before you save.' : 'Write a comment, because you chose Other.'}</p> : null}
      {save.isError ? <p role="alert" className="font-medium text-red-900">{failure(save.error)}</p> : null}
      {saved ? <p role="status" className="font-medium text-green-900">The note was saved.</p> : null}
      <button type="submit" disabled={save.isPending} className="rounded bg-blue-800 px-3 py-1 font-medium text-white hover:bg-blue-900 disabled:bg-slate-500">
        {save.isPending ? 'Saving...' : 'Save the note'}
      </button>
    </form>
  );
}
