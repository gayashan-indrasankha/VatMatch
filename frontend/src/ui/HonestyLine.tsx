/** The sentence of R20. Every screen shows it. */
export const HONESTY_LINE = 'Made-up data. Not connected to any tax system. Not affiliated with the IRD.';
/** The upload screens add this one. */
export const UPLOAD_HONESTY_LINE = 'Upload made-up data only. Other visitors can see what you upload.';

export function HonestyLine() {
  return <p className="text-sm text-slate-700">{HONESTY_LINE}</p>;
}
