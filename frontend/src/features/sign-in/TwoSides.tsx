import { Sign, type Comparison } from '../../ui/icons';

/** Records of the sample files (docs/design.md, worked examples): what the books say, how it compares, and what the supplier reported. */
const PAIRS: [string, string, Comparison, string, string][] = [
  ['26OCT_COL_00125', '1,800.00', 'same', '1,800.00', '26OCT_COL_00125'],
  ['126', '1,440.00', 'accepted', '1,440.00', '26OCT_KAN_00126'],
  ['26OCT_COL_00113', '10,800.00', 'accepted', '10,800.00', '26OCT_COL_00131'],
  ['26OCT_COL_00150', '2,970.00', 'different', '2,700.00', '26OCT_COL_00150'],
  ['26OCT_COL_00200', '2,250.00', 'nothing', '', ''],
];

/** The picture next to the form: the work of VatMatch in five lines. It repeats what the screens say, so a screen reader skips it. */
export function TwoSides() {
  return (
    <div aria-hidden="true" className="hidden flex-col justify-center px-12 py-12 on-navy lg:flex xl:px-20">
      <div className="mx-auto w-full max-w-2xl">
        <p className="max-w-xl font-display text-white text-[2rem] leading-10 font-semibold tracking-[-0.015em] text-balance">Check your purchase records against the VAT invoices your suppliers reported.</p>
        <div className="mt-12 grid grid-cols-[minmax(0,1fr)_2.75rem_minmax(0,1fr)] text-sm tabular-nums">
          <p className="border-b border-navy-control pb-2 font-semibold text-white">Your books</p>
          <p className="border-b border-navy-control" />
          <p className="border-b border-navy-control pb-2 text-right font-semibold text-white">Suppliers</p>
          {PAIRS.map(([number, vat, sign, theirVat, theirNumber]) => {
            const off = sign === 'different';
            const line = `flex h-11 items-center justify-between gap-3 border-b border-navy-line ${off ? 'bg-red-soft text-ink' : 'text-white'}`;
            return (
              <div key={number} className="contents">
                <p className={`${line} ${off ? 'rounded-l pl-3 -ml-3' : ''}`}><span className="font-mono text-[0.8125rem]">{number}</span><span>{vat}</span></p>
                <p className={`flex h-11 items-center justify-center border-b border-navy-line ${off ? 'bg-red-soft text-red' : sign === 'nothing' ? 'text-navy-ink' : 'text-teal'}`}><Sign of={sign} className="size-5" /></p>
                <p className={`${line} ${off ? 'rounded-r pr-3 -mr-3' : ''}`}><span>{theirVat}</span><span className="font-mono text-[0.8125rem]">{theirNumber}</span>{sign === 'nothing' ? <span className="text-navy-ink">Not reported</span> : null}</p>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
