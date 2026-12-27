import '@fontsource-variable/overpass';
import './styles/base.css';
import './styles/forms.css';
import './styles/group.css';
import './styles/results.css';
import './styles/journey.css';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter, RouterProvider } from 'react-router';
import { App } from './App';
import { GroupPage } from './pages/GroupPage';
import { JoinPage } from './pages/JoinPage';
import { JourneyPage } from './pages/JourneyPage';
import { NotFoundPage, UnexpectedErrorPage } from './pages/MessagePages';
import { PlanLayout } from './pages/PlanLayout';
import { ResultsPage } from './pages/ResultsPage';
import { StartPage } from './pages/StartPage';

const router = createBrowserRouter([
  {
    element: <App />,
    errorElement: <UnexpectedErrorPage />,
    children: [
      { index: true, element: <StartPage /> },
      { path: 'join', element: <JoinPage /> },
      {
        path: 'plans/:groupId',
        element: <PlanLayout />,
        children: [
          { index: true, element: <GroupPage /> },
          { path: 'results', element: <ResultsPage /> },
          { path: 'results/:stationId/:memberId', element: <JourneyPage /> },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]);

const root = document.getElementById('root');
if (root) {
  createRoot(root).render(
    <StrictMode>
      <RouterProvider router={router} />
    </StrictMode>,
  );
}
