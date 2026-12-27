/** The bodies of the backend's API. Times are ISO 8601 with the offset of Asia/Kolkata. */

export interface Dataset {
  version: string;
  label: string;
  simulation: boolean;
  source: string;
  feedVersion: string | null;
  coveredFrom: string;
  coveredUntil: string;
  importedAt: string;
  assumedWalkingSeconds: number | null;
  notes: string[];
}

export interface StationRef {
  id: string;
  name: string;
}

export interface Settings {
  travelDate: string;
  minimumMinutes: number;
  bufferMinutes: number;
}

/** Local times such as "18:30" on the travel date, or on the next day for homeBy if homeByNextDay is set. */
export interface MemberDetails {
  name: string;
  originStationId: string;
  homeStationId: string;
  availableFrom: string;
  homeBy: string;
  homeByNextDay: boolean;
  maxChanges: number;
}

export interface Member extends MemberDetails {
  id: string;
}

export interface Group extends Settings {
  id: string;
  closed: boolean;
  revision: number;
  expiresAt: string;
  timeZone: string;
  you: { role: 'HOST' | 'MEMBER'; memberId: string | null };
  members: Member[];
}

export interface InvitedGroup {
  group: Group;
  invitationUrl: string;
}

export interface InvitationPreview extends Settings {
  placesLeft: number;
  expiresAt: string;
  visibility: string;
}

export interface Line {
  id: string;
  name: string;
  color: string | null;
}

export interface Stop {
  station: StationRef;
  platform: string | null;
  arrival: string;
  departure: string;
}

export interface Ride {
  tripId: string;
  line: Line;
  towards: StationRef;
  serviceDate: string;
  stops: Stop[];
}

export interface Change {
  station: StationRef;
  walkingSeconds: number;
  waitingSeconds: number;
  walkAssumed: boolean;
}

export interface Journey {
  from: StationRef;
  to: StationRef;
  departure: string;
  arrival: string;
  durationSeconds: number;
  walkingSeconds: number;
  waitingSeconds: number;
  rides: Ride[];
  changes: Change[];
}

export interface MissedConnection {
  station: StationRef;
  missedTripId: string;
  missedDeparture: string;
  fallback: Journey | null;
}

export interface Itinerary {
  memberId: string;
  name: string;
  reservedSeconds: number;
  outbound: Journey;
  homeward: Journey;
  missedConnections: MissedConnection[];
}

export interface Recommendation {
  rank: number;
  station: StationRef;
  start: string;
  end: string;
  durationSeconds: number;
  startSetBy: string[];
  endSetBy: string[];
  longestReservedSeconds: number;
  totalChanges: number;
  itineraries: Itinerary[];
}

export interface Suggestion {
  memberId: string;
  change: 'AVAILABLE_EARLIER' | 'HOME_LATER';
  original: string;
  suggested: string;
  station: StationRef;
  start: string;
  end: string;
  durationSeconds: number;
}

export type Outcome = 'FOUND' | 'DATE_NOT_COVERED' | 'NO_SERVICE' | 'UNREACHABLE' | 'NO_SHARED_TIME' | 'TOO_SHORT';

export interface Plan {
  revision: number;
  dataset: Dataset;
  travelDate: string;
  outcome: Outcome;
  complete: boolean;
  warnings: { code: 'SIMULATION' | 'ASSUMED_WALKING_TIMES' | 'INCOMPLETE_COVERAGE'; message: string }[];
  recommendations: Recommendation[];
  noMeeting: {
    closest: Recommendation | null;
    shortfallSeconds: number | null;
    blockedBy: string[];
    suggestions: Suggestion[];
  } | null;
}
