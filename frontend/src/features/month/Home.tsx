import { Navigate } from 'react-router';
import { useMonths } from '../../app/session';
import { Empty, ErrorWithRetry, Loading } from '../../ui/states';
import { Screen } from '../../ui/Screen';

/** The address `/` opens the newest month. */
export function Home() {
  const months = useMonths();
  const newest = months.data?.[0];
  if (newest) return <Navigate to={`/months/${newest.month}`} replace />;
  return (
    <Screen title="Start">
      {months.isPending ? <Loading what="the months" /> : null}
      {months.isError ? <ErrorWithRetry what="The months" onRetry={() => void months.refetch()} /> : null}
      {months.data ? <Empty>There are no records yet. Upload purchase records to start.</Empty> : null}
    </Screen>
  );
}
