import { Navigate } from 'react-router';
import { useMonthChoice } from '../../app/monthChoice';
import { useMe, useMonths } from '../../app/session';
import { Empty, ErrorWithRetry, Loading } from '../../ui/states';
import { Screen } from '../../ui/Screen';

/** The address `/` opens the month that is chosen, or else the newest. */
export function Home() {
  const months = useMonths();
  const approver = useMe().data?.role === 'APPROVER';
  const { month } = useMonthChoice();
  if (month) return <Navigate to={`/months/${month}`} replace />;
  return (
    <Screen title="Start">
      {months.isPending ? <Loading what="the months" /> : null}
      {months.isError ? <ErrorWithRetry what="The months" onRetry={() => void months.refetch()} /> : null}
      {months.data ? <Empty>{approver ? 'There are no records yet. A preparer uploads the purchase records.' : 'There are no records yet. Upload purchase records to start.'}</Empty> : null}
    </Screen>
  );
}
