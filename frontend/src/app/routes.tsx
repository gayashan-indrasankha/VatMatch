import { Navigate, type RouteObject } from 'react-router';
import { ChangedLaterScreen } from '../features/changed-later/ChangedLaterScreen';
import { SuppliersScreen } from '../features/suppliers/SuppliersScreen';
import { ImportsScreen } from '../features/imports/ImportsScreen';
import { HistoryScreen } from '../features/history/HistoryScreen';
import { Home } from '../features/month/Home';
import { MonthScreen } from '../features/month/MonthScreen';
import { NotInYourRecordsScreen } from '../features/unrecorded/NotInYourRecordsScreen';
import { RecordScreen } from '../features/record/RecordScreen';
import { RecordsScreen } from '../features/records/RecordsScreen';
import { SignInScreen } from '../features/sign-in/SignInScreen';
import { AppFrame } from './AppFrame';

export const routes: RouteObject[] = [
  { path: '/sign-in', element: <SignInScreen /> },
  {
    element: <AppFrame />,
    children: [
      { index: true, element: <Home /> },
      { path: '/months/:month', element: <MonthScreen /> },
      { path: '/months/:month/records', element: <RecordsScreen /> },
      { path: '/months/:month/records/:id', element: <RecordScreen /> },
      { path: '/months/:month/suppliers', element: <SuppliersScreen /> },
      { path: '/months/:month/changed-later', element: <ChangedLaterScreen /> },
      { path: '/unrecorded', element: <NotInYourRecordsScreen /> },
      { path: '/imports', element: <ImportsScreen /> },
      { path: '/history', element: <HistoryScreen /> },
      { path: '*', element: <Navigate to="/" replace /> },
    ],
  },
];
