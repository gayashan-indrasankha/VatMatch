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
import { CodeScreen } from '../features/sign-in/CodeScreen';
import { DemoScreen } from '../features/sign-in/DemoScreen';
import { SignInFrame } from '../features/sign-in/SignInFrame';
import { SignInScreen } from '../features/sign-in/SignInScreen';
import { AppFrame } from './AppFrame';

export const routes: RouteObject[] = [
  {
    element: <SignInFrame />,
    children: [
      { path: '/sign-in', element: <SignInScreen /> },
      { path: '/sign-in/code', element: <CodeScreen /> },
      { path: '/demo', element: <DemoScreen /> },
    ],
  },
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
