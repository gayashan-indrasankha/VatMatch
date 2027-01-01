import { createContext, useContext, useMemo, useState, type ReactNode } from 'react';
import { useMatch } from 'react-router';
import { isMonth } from '../ui/money';
import { useMonths } from './session';

type MonthChoice = {
  /** The month that the menu shows and that the links of Month, Records and Suppliers use. */
  month: string | undefined;
  /** Remembers a month. `null` forgets the choice, so the newest month is shown again. */
  choose: (month: string | null) => void;
};

const Choice = createContext<MonthChoice | null>(null);

/**
 * Which month the visitor looks at. An address with a real month decides. Otherwise the last month that was opened or
 * uploaded stays, as long as it still exists, and else it is the newest month. It lives as long as the signed-in frame.
 */
export function MonthChoiceProvider({ children }: { children: ReactNode }) {
  const months = useMonths();
  const inAddress = useMatch('/months/:month/*')?.params.month;
  const fromAddress = inAddress && isMonth(inAddress) ? inAddress : undefined;
  const [chosen, setChosen] = useState<string | null>(null);

  // A month in the address is remembered at once, in the same render, as React advises for state that follows a value.
  const [seen, setSeen] = useState<string | undefined>(undefined);
  if (fromAddress !== seen) {
    setSeen(fromAddress);
    if (fromAddress) setChosen(fromAddress);
  }

  const value = useMemo<MonthChoice>(() => {
    const list = months.data;
    const newest = list?.[0]?.month;
    const stillThere = chosen !== null && (list === undefined || list.some((item) => item.month === chosen));
    const month = fromAddress ?? (stillThere ? chosen : newest) ?? undefined;
    return { month, choose: setChosen };
  }, [months.data, chosen, fromAddress]);

  return <Choice.Provider value={value}>{children}</Choice.Provider>;
}

export function useMonthChoice(): MonthChoice {
  const value = useContext(Choice);
  if (!value) throw new Error('useMonthChoice needs MonthChoiceProvider');
  return value;
}
