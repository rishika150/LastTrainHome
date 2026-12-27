import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api/client';
import type { Dataset, Group, Outcome, Plan } from '../api/types';
import { TimetableProvider } from '../components/Timetable';
import { PlanLayout } from './PlanLayout';
import { ResultsPage } from './ResultsPage';

const dataset: Dataset = {
  version: 'v1',
  label: 'Simulation mode · Sample timetable',
  simulation: true,
  source: 'Test',
  feedVersion: null,
  coveredFrom: '2027-01-01',
  coveredUntil: '2027-12-31',
  importedAt: '2027-01-01T00:00:00Z',
  assumedWalkingSeconds: 180,
  notes: [],
};
const person = { originStationId: 'A', homeStationId: 'A', availableFrom: '18:00', homeBy: '22:00', homeByNextDay: false, maxChanges: 2 };
const group = {
  id: 'g',
  revision: 3,
  travelDate: '2027-01-15',
  minimumMinutes: 60,
  bufferMinutes: 2,
  closed: false,
  expiresAt: '2099-01-17T00:00:00Z',
  you: { role: 'HOST', memberId: 'a' },
  members: [
    { id: 'a', name: 'Asha', ...person },
    { id: 'b', name: 'Bilal', ...person },
  ],
} as unknown as Group;

const plan = (outcome: Outcome, change: Partial<Plan> = {}): Plan => ({
  revision: 3,
  dataset,
  travelDate: group.travelDate,
  outcome,
  complete: true,
  warnings: [],
  recommendations: [],
  noMeeting: { closest: null, shortfallSeconds: null, blockedBy: [], suggestions: [] },
  ...change,
});

beforeEach(() => {
  vi.restoreAllMocks();
  vi.spyOn(api, 'dataset').mockResolvedValue(dataset);
  vi.spyOn(api, 'stations').mockResolvedValue({ stations: [] });
  vi.spyOn(api, 'readGroup').mockResolvedValue(group);
});

function show() {
  render(
    <TimetableProvider>
      <MemoryRouter initialEntries={['/plans/g/results']}>
        <Routes>
          <Route path="/plans/:groupId" element={<PlanLayout />}>
            <Route path="results" element={<ResultsPage />} />
          </Route>
        </Routes>
      </MemoryRouter>
    </TimetableProvider>,
  );
}

it.each<[Outcome, string]>([
  ['DATE_NOT_COVERED', 'There is no timetable for this day'],
  ['NO_SERVICE', 'No trains run on this day'],
  ['UNREACHABLE', 'No station works for everyone'],
  ['NO_SHARED_TIME', 'You would just miss each other'],
])('explains %s in its own words', async (outcome, title) => {
  vi.spyOn(api, 'plan').mockResolvedValue(plan(outcome));
  show();
  expect(await screen.findByRole('heading', { name: title })).toBeVisible();
});

it('names the person whose details make every station impossible', async () => {
  vi.mocked(api.readGroup).mockResolvedValue({ ...group, members: [...group.members, { id: 'c', name: 'Chitra', ...person }] });
  vi.spyOn(api, 'plan').mockResolvedValue(
    plan('UNREACHABLE', { noMeeting: { closest: null, shortfallSeconds: null, blockedBy: ['b'], suggestions: [] } }),
  );
  show();
  expect(await screen.findByText(/Without Bilal, the others would have a station/)).toBeVisible();
});

it('warns when a missing timetable may hide something better', async () => {
  vi.spyOn(api, 'plan').mockResolvedValue(plan('NO_SHARED_TIME', { complete: false }));
  show();
  expect(await screen.findByText('Part of the time is not covered')).toBeVisible();
});

it('reads the group again only when a different one was planned', async () => {
  vi.spyOn(api, 'plan').mockResolvedValue(plan('NO_SERVICE'));
  show();
  await screen.findByRole('heading', { name: 'No trains run on this day' });
  expect(api.readGroup).toHaveBeenCalledTimes(1);

  // Someone changed the group before the next calculation started.
  vi.mocked(api.plan).mockResolvedValue(plan('UNREACHABLE', { revision: 4 }));
  vi.mocked(api.readGroup).mockResolvedValue({ ...group, revision: 4 });
  await userEvent.click(screen.getByRole('button', { name: 'Recalculate' }));
  expect(await screen.findByRole('heading', { name: 'No station works for everyone' })).toBeVisible();
  expect(api.readGroup).toHaveBeenCalledTimes(2);
  expect(screen.queryByText('This result is out of date')).toBeNull();
});

it('tries again when the group changes during the calculation, and gives up after three attempts', async () => {
  const planned = vi.spyOn(api, 'plan').mockRejectedValue(new ApiError(409, 'STALE_REVISION', ''));
  show();
  expect(await screen.findByText(/People are changing this plan at the moment/)).toBeVisible();
  expect(planned).toHaveBeenCalledTimes(3);
});

it('asks people to wait when the limit is reached', async () => {
  vi.spyOn(api, 'plan').mockRejectedValue(new ApiError(429, 'TOO_MANY_REQUESTS', 'Try again in 40 seconds'));
  show();
  expect(await screen.findByText('Please wait a moment')).toBeVisible();
  expect(screen.getByText('Try again in 40 seconds.')).toBeVisible();
});
