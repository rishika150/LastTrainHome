import type { Itinerary, Journey, Line, StationRef } from '../api/types';
import { names } from './explain';

/**
 * Lays out the journeys of a group as a diagram of lines that meet at one station.
 *
 * Seen from the meeting, the journeys form a tree. Journeys that share their last trains share those
 * branches. Every person's first or last station gets its own row, and a station where branches join
 * has a marker on each of their rows with a connector between them. So lines never cross, and labels
 * have room of their own.
 */

export type Direction = 'outbound' | 'homeward';

export interface SchematicNode {
  station: StationRef;
  kind: 'meeting' | 'end' | 'interchange' | 'stop';
  x: number;
  /** The first and last row that the station covers. */
  top: number;
  bottom: number;
  /** Where lines arrive. */
  rows: number[];
  /** People who start or finish here. */
  people: string[];
  memberIds: string[];
}

export interface SchematicEdge {
  line: Line;
  from: number;
  to: number;
  y: number;
  memberIds: string[];
}

export interface SchematicRun {
  line: Line;
  from: number;
  to: number;
  y: number;
  memberIds: string[];
}

export interface Schematic {
  nodes: SchematicNode[];
  edges: SchematicEdge[];
  /** Stretches of one line between two named stations, for writing the line's name. */
  runs: SchematicRun[];
  lines: Line[];
  /** The row where the meeting itself is marked. */
  meetingY: number;
  width: number;
  height: number;
}

const STOP_GAP = 34;
/** Names of up to about 18 letters fit side by side at this distance, or on two lines at the shorter one. */
const NAMED_GAP = 132;
const NAMED_GAP_COMPACT = 104;
const MARGIN_Y = 46;
/** Letters of people's names that fit above a station. */
const LONGEST_LABEL = 17;
const LONGEST_LABEL_COMPACT = 13;

interface Options {
  rowGap: number;
  /** For narrow screens: stations are closer, and the name of the meeting is below it and not beside it. */
  compact?: boolean;
  /** The person whose journey matters most. The meeting is marked on their row. */
  highlight?: string | undefined;
}

interface Branch {
  station: StationRef;
  line: Line | null;
  children: Branch[];
  people: string[];
  memberIds: string[];
}

export function layOut(
  itineraries: Itinerary[],
  direction: Direction,
  meeting: StationRef,
  { rowGap, compact = false, highlight }: Options,
): Schematic {
  const namedGap = compact ? NAMED_GAP_COMPACT : NAMED_GAP;
  const root: Branch = { station: meeting, line: null, children: [], people: [], memberIds: [] };
  // Below the last row there is room for the name of the meeting, so the chosen person comes last there.
  const ordered = compact ? [...itineraries].sort((a, b) => Number(a.memberId === highlight) - Number(b.memberId === highlight)) : itineraries;
  for (const itinerary of ordered) add(root, itinerary, direction);

  const nodes: SchematicNode[] = [];
  const edges: SchematicEdge[] = [];
  const runs: SchematicRun[] = [];
  let rows = 0;

  function place(branch: Branch, distance: number): SchematicNode {
    const node: SchematicNode = {
      station: branch.station,
      kind: kindOf(branch, root),
      x: distance,
      top: 0,
      bottom: 0,
      rows: [],
      people: branch.people,
      memberIds: branch.memberIds,
    };
    nodes.push(node);
    if (branch.children.length === 0) {
      node.top = node.bottom = rows++ * rowGap;
      node.rows = [node.top];
      return node;
    }
    const placed = branch.children.map((child) => {
      const run = [child];
      let last = child;
      while (kindOf(last, root) === 'stop' && last.children[0]) {
        last = last.children[0];
        run.push(last);
      }
      const gap = Math.max(STOP_GAP, namedGap / run.length);
      const end = place(last, distance + gap * run.length);
      run.slice(0, -1).forEach((stop, index) => {
        nodes.push({ station: stop.station, kind: 'stop', x: distance + gap * (index + 1), top: end.top, bottom: end.top, rows: [end.top], people: [], memberIds: stop.memberIds });
      });
      run.forEach((stop, index) => {
        if (stop.line) edges.push({ line: stop.line, from: distance + gap * index, to: distance + gap * (index + 1), y: end.top, memberIds: stop.memberIds });
      });
      if (child.line) runs.push({ line: child.line, from: distance, to: end.x, y: end.top, memberIds: child.memberIds });
      return end;
    });
    node.top = placed[0]?.top ?? 0;
    node.bottom = placed.at(-1)?.top ?? 0;
    node.rows = placed.map((child) => child.top);
    return node;
  }

  const center = place(root, 0);
  const chosen = nodes.find((node) => node.kind !== 'meeting' && highlight !== undefined && node.memberIds.includes(highlight) && center.rows.includes(node.top));
  const meetingRow = compact ? center.bottom : (chosen?.top ?? center.rows[Math.floor((center.rows.length - 1) / 2)] ?? 0);

  const longest = Math.max(...nodes.map((node) => node.x));
  const outer = compact ? 52 : 74;
  // Beside the meeting there is only its name, so no line or label can be in the way.
  const beside = compact ? 52 : Math.max(outer, 36 + meeting.name.length * 9.5);
  // People travel from left to right in both directions, so the meeting is on the right on the way there.
  const x = (distance: number) => (direction === 'outbound' ? outer : beside) + (direction === 'outbound' ? longest - distance : distance);
  const flip = <T extends { from: number; to: number; y: number }>(each: T): T => {
    const ends = [x(each.from), x(each.to)].sort((a, b) => a - b) as [number, number];
    return { ...each, from: ends[0], to: ends[1], y: each.y + MARGIN_Y };
  };
  const lines = new Map(edges.map((edge) => [edge.line.id, edge.line]));
  return {
    nodes: nodes.map((node) => ({ ...node, x: x(node.x), top: node.top + MARGIN_Y, bottom: node.bottom + MARGIN_Y, rows: node.rows.map((row) => row + MARGIN_Y) })),
    edges: edges.map(flip),
    // A line that continues through a station needs its name only once.
    runs: runs.filter((run) => !runs.some((before) => before.to === run.from && before.y === run.y && before.line.id === run.line.id)).map(flip),
    lines: [...lines.values()],
    meetingY: meetingRow + MARGIN_Y,
    width: longest + outer + beside,
    height: Math.max(rows - 1, 0) * rowGap + MARGIN_Y * 2 + (compact ? 18 : 0),
  };
}

/** Who starts or finishes at a station, cut so that it fits on the map. */
export function shortNames(people: string[], compact: boolean): string {
  const text = names(people);
  const longest = compact ? LONGEST_LABEL_COMPACT : LONGEST_LABEL;
  return text.length > longest ? `${text.slice(0, longest - 1).trimEnd()}…` : text;
}

function add(root: Branch, itinerary: Itinerary, direction: Direction) {
  let branch = root;
  branch.memberIds.push(itinerary.memberId);
  for (const { station, line } of awayFromMeeting(itinerary[direction], direction)) {
    let next = branch.children.find((child) => child.station.id === station.id && child.line?.id === line.id);
    if (!next) {
      next = { station, line, children: [], people: [], memberIds: [] };
      branch.children.push(next);
    }
    next.memberIds.push(itinerary.memberId);
    branch = next;
  }
  branch.people.push(itinerary.name);
}

/** The stations of a journey in order from the meeting, each with the line that joins it to the one before. */
function awayFromMeeting(journey: Journey, direction: Direction): { station: StationRef; line: Line }[] {
  const steps = journey.rides.flatMap((ride) =>
    ride.stops.slice(1).map((stop, index) => ({ from: ride.stops[index]?.station ?? stop.station, to: stop.station, line: ride.line })),
  );
  return direction === 'homeward'
    ? steps.map(({ to, line }) => ({ station: to, line }))
    : steps.reverse().map(({ from, line }) => ({ station: from, line }));
}

function kindOf(branch: Branch, root: Branch): SchematicNode['kind'] {
  if (branch === root) return 'meeting';
  if (branch.people.length > 0) return 'end';
  const [only, ...others] = branch.children;
  return others.length > 0 || only?.line?.id !== branch.line?.id ? 'interchange' : 'stop';
}
