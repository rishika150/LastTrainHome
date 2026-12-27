import type { Itinerary, Journey, Line, Recommendation, Ride } from './api/types';

/** Small journeys for tests. Stations are named by one letter, and each hop takes five minutes. */

const place = (id: string) => ({ id, name: `Station ${id}` });
const at = (minute: number) =>
  `2027-01-15T${String(18 + Math.floor(minute / 60)).padStart(2, '0')}:${String(minute % 60).padStart(2, '0')}:00+05:30`;

export const line = (id: string): Line => ({ id, name: `${id} Line`, color: null });

/** journey('red:ABC', 'blue:CD') rides the red line from A to C and then the blue one to D. */
export function journey(...parts: string[]): Journey {
  let minute = 0;
  const rides = parts.map((part): Ride => {
    const [id = '', stations = ''] = part.split(':');
    const stops = [...stations].map((station, index) => ({
      station: place(station),
      platform: null,
      arrival: at(minute + index * 5),
      departure: at(minute + index * 5),
    }));
    minute += stops.length * 5;
    return { tripId: `${id}-1`, line: line(id), towards: place('Z'), serviceDate: '2027-01-15', stops };
  });
  const first = rides[0]?.stops[0];
  const last = rides.at(-1)?.stops.at(-1);
  if (!first || !last) throw new Error('A journey needs a ride');
  return {
    from: first.station,
    to: last.station,
    departure: first.departure,
    arrival: last.arrival,
    durationSeconds: 0,
    walkingSeconds: 0,
    waitingSeconds: 0,
    rides,
    changes: [],
  };
}

export const itinerary = (name: string, outbound: Journey, homeward = outbound): Itinerary => ({
  memberId: name,
  name,
  reservedSeconds: 0,
  outbound,
  homeward,
  missedConnections: [],
});

export const recommendation = (change: Partial<Recommendation> = {}): Recommendation => ({
  rank: 1,
  station: place('M'),
  start: at(30),
  end: at(120),
  durationSeconds: 5400,
  startSetBy: [],
  endSetBy: [],
  longestReservedSeconds: 3600,
  totalChanges: 2,
  itineraries: [],
  ...change,
});
