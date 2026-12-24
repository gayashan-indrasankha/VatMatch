import { Navigate, type RouteObject, useParams } from 'react-router';
import { Home } from '../features/month/Home';
import { SignInScreen } from '../features/sign-in/SignInScreen';
import { Placeholder } from '../ui/Placeholder';
import { formatMonth } from '../ui/money';
import { AppFrame } from './AppFrame';

function ForMonth({ name }: { name: string }) {
  const { month = '' } = useParams();
  return <Placeholder title={`${name}, ${formatMonth(month)}`} />;
}

export const routes: RouteObject[] = [
  { path: '/sign-in', element: <SignInScreen /> },
  {
    element: <AppFrame />,
    children: [
      { index: true, element: <Home /> },
      { path: '/months/:month', element: <ForMonth name="Month" /> },
      { path: '/months/:month/records', element: <ForMonth name="Records" /> },
      { path: '/months/:month/records/:id', element: <ForMonth name="Record" /> },
      { path: '/months/:month/suppliers', element: <ForMonth name="Suppliers" /> },
      { path: '/unrecorded', element: <Placeholder title="Not in your records" /> },
      { path: '/imports', element: <Placeholder title="Imports" /> },
      { path: '/history', element: <Placeholder title="History" /> },
      { path: '*', element: <Navigate to="/" replace /> },
    ],
  },
];
