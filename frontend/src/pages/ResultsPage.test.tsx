import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api/client';
import type { Dataset, Group, Journey, Outcome, Plan, Recommendation } from '../api/types';
import { TimetableProvider } from '../components/Timetable';
import { JourneyPage } from './JourneyPage';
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

function show(address = '/plans/g/results') {
  render(
    <TimetableProvider>
      <MemoryRouter initialEntries={[address]}>
        <Routes>
          <Route path="/plans/:groupId" element={<PlanLayout />}>
            <Route path="results" element={<ResultsPage />} />
            <Route path="results/:stationId/:memberId" element={<JourneyPage />} />
          </Route>
        </Routes>
      </MemoryRouter>
    </TimetableProvider>,
  );
}

it.each<[Outcome, string]>([
  ['DATE_NOT_COVERED', 'There is no timetable for this day'],
  ['NO_SERVICE', 'No trains run while you are out'],
  ['UNREACHABLE', 'No station works for everyone'],
  ['NO_SHARED_TIME', 'You would miss each other'],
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
  await screen.findByRole('heading', { name: 'No trains run while you are out' });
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

const place = (id: string) => ({ id, name: id });
const moment = (time: string, date = '2027-01-15') => `${date}T${time}+05:30`;
const line = { id: 'L', name: 'Night Line', color: null };

function ride(from: string, to: string, departure: string, arrival: string): Journey {
  const stops = [
    { station: place(from), platform: null, arrival: departure, departure },
    { station: place(to), platform: null, arrival, departure: arrival },
  ];
  const seconds = (Date.parse(arrival) - Date.parse(departure)) / 1000;
  return {
    from: place(from),
    to: place(to),
    departure,
    arrival,
    durationSeconds: seconds,
    walkingSeconds: 0,
    waitingSeconds: 0,
    rides: [{ tripId: `${from}-${to}`, serviceDate: '2027-01-15', line, towards: place(to), stops }],
    changes: [],
  };
}

const stay = (at: string, from: string, until: string): Journey =>
  ({ from: place(at), to: place(at), departure: from, arrival: until, durationSeconds: 0, walkingSeconds: 0, waitingSeconds: 0, rides: [], changes: [] });

function meeting(start: string, end: string, startSetBy: string[], endSetBy: string[], homeward: Journey): Recommendation {
  return {
    rank: 1,
    station: place('Museum'),
    start,
    end,
    durationSeconds: (Date.parse(end) - Date.parse(start)) / 1000,
    startSetBy,
    endSetBy,
    longestReservedSeconds: 60,
    totalChanges: 0,
    itineraries: [
      { memberId: 'a', name: 'Asha', reservedSeconds: 60, outbound: ride('A', 'Museum', start, start), homeward, missedConnections: [] },
      { memberId: 'b', name: 'Bilal', reservedSeconds: 60, outbound: stay('Museum', start, start), homeward: stay('Museum', end, end), missedConnections: [] },
    ],
  };
}

it.each([
  [['a'], ['b'], 'Asha arrives at 19:30, exactly when Bilal has to leave.'],
  [['a'], ['a'], 'Asha arrives at 19:30 and has to leave again at the same moment.'],
  [['a', 'b'], ['b'], 'Asha and Bilal arrive at 19:30, exactly when Bilal has to leave.'],
])('does not call a meeting of no length a meeting (%s, %s)', async (startSetBy, endSetBy, expected) => {
  const at = moment('19:30:00');
  const closest = meeting(at, at, startSetBy, endSetBy, ride('Museum', 'A', at, moment('20:00:00')));
  vi.spyOn(api, 'plan').mockResolvedValue(plan('TOO_SHORT', { noMeeting: { closest, shortfallSeconds: 3600, blockedBy: [], suggestions: [] } }));
  show();
  expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('There is no time to meet');
  expect(screen.getAllByText((_, element) => element?.tagName === 'P' && (element.textContent ?? '').includes(expected))).toHaveLength(2);
  expect(screen.getByText('no time together')).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'Closest to a meeting: Museum' })).toBeInTheDocument();
  expect(document.body).not.toHaveTextContent(/\b0 min/);
  expect(document.body).not.toHaveTextContent('You can meet');
  expect(screen.queryByRole('button', { name: 'Accept a shorter meeting' })).toBeNull();
});

it('names the day of trains and meetings after midnight, also where a fallback is described', async () => {
  const night = '2027-01-16';
  const [start, end] = [moment('00:20:00', night), moment('00:50:00', night)];
  const homeward = ride('Museum', 'A', end, moment('01:10:00', night));
  const found = meeting(start, end, ['a'], ['a'], homeward);
  const [first] = found.itineraries;
  if (first) {
    first.missedConnections = [
      { station: place('C'), missedTripId: 'T', missedDeparture: moment('01:00:00', night), fallback: ride('C', 'A', moment('01:05:00', night), moment('01:30:00', night)) },
    ];
  }
  vi.mocked(api.readGroup).mockResolvedValue({ ...group, members: group.members.map((each) => ({ ...each, homeBy: '01:45', homeByNextDay: true })) });
  vi.spyOn(api, 'plan').mockResolvedValue(plan('FOUND', { recommendations: [found] }));
  show();
  expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Museum, 00:20 (Sat 16 Jan) to 00:50 (Sat 16 Jan)');
  expect(document.querySelector('.lead')).toHaveTextContent(/together on Saturday,? 16 January 2027\. Leave by 00:50 \(Sat 16 Jan\)/);
  expect(screen.getByText('Asha arrives last, at 00:20 (Sat 16 Jan), and has to leave first, at 00:50 (Sat 16 Jan).')).toBeInTheDocument();
  expect(screen.getByText(/Arrives 00:20 \(Sat 16 Jan\), must leave 00:50 \(Sat 16 Jan\), at the home station at 01:10 \(Sat 16 Jan\)/)).toBeInTheDocument();

  await userEvent.click(screen.getByRole('link', { name: 'Asha' }));
  await userEvent.click(await screen.findByRole('button', { name: /Going home/ }));
  expect(screen.getByRole('button', { name: /Going home/ })).toHaveTextContent('00:50 (Sat 16 Jan) – 01:10 (Sat 16 Jan)');
  const missed = screen.getByRole('region', { name: 'If a connection is missed' });
  expect(missed).toHaveTextContent('The 01:00 (Sat 16 Jan) from C');
  expect(missed).toHaveTextContent('Take the 01:05 (Sat 16 Jan) Night Line and reach A at 01:30 (Sat 16 Jan).');
});

it('does not claim more than was tried when nothing works and the timetable is incomplete', async () => {
  vi.spyOn(api, 'plan').mockResolvedValue(plan('UNREACHABLE', { complete: false }));
  show();
  expect(await screen.findByText(/a meeting may be possible although we find none/)).toBeInTheDocument();
  expect(screen.getByText(/None of these was enough, as far as we can see/)).toBeInTheDocument();
  expect(screen.queryByText(/What you see here works/)).toBeNull();
});
