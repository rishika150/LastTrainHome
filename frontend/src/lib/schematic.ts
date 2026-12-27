import type { Itinerary, Journey, Line, StationRef } from '../api/types';

/**
 * Lays out the journeys of a group as a diagram of lines that meet at one station.
 *
 * Seen from the meeting, the journeys form a tree. Journeys that share their last trains share those
 * branches. Every person's first or last station gets its own row, and a station where branches join
 * is drawn as a capsule across their rows. So lines never cross, and labels have room of their own.
 */

export type Direction = 'outbound' | 'homeward';

export interface SchematicNode {
  station: StationRef;
  kind: 'meeting' | 'end' | 'interchange' | 'stop';
  x: number;
  /** The first and last row that the station covers. */
  top: number;
  bottom: number;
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
  width: number;
  height: number;
}

const STOP_GAP = 34;
/** Names of up to about 18 letters fit side by side at this distance. */
const NAMED_GAP = 132;
export const MARGIN = { x: 74, y: 46 };

interface Branch {
  station: StationRef;
  line: Line | null;
  children: Branch[];
  people: string[];
  memberIds: string[];
}

export function layOut(itineraries: Itinerary[], direction: Direction, meeting: StationRef, rowGap: number): Schematic {
  const root: Branch = { station: meeting, line: null, children: [], people: [], memberIds: [] };
  for (const itinerary of itineraries) add(root, itinerary, direction);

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
      people: branch.people,
      memberIds: branch.memberIds,
    };
    nodes.push(node);
    if (branch.children.length === 0) {
      node.top = node.bottom = rows++ * rowGap;
      return node;
    }
    const placed = branch.children.map((child) => {
      const run = [child];
      let last = child;
      while (kindOf(last, root) === 'stop' && last.children[0]) {
        last = last.children[0];
        run.push(last);
      }
      const gap = Math.max(STOP_GAP, NAMED_GAP / run.length);
      const end = place(last, distance + gap * run.length);
      run.slice(0, -1).forEach((stop, index) => {
        nodes.push({ station: stop.station, kind: 'stop', x: distance + gap * (index + 1), top: end.top, bottom: end.top, people: [], memberIds: stop.memberIds });
      });
      run.forEach((stop, index) => {
        if (stop.line) edges.push({ line: stop.line, from: distance + gap * index, to: distance + gap * (index + 1), y: end.top, memberIds: stop.memberIds });
      });
      if (child.line) runs.push({ line: child.line, from: distance, to: end.x, y: end.top, memberIds: child.memberIds });
      return end;
    });
    node.top = placed[0]?.top ?? 0;
    node.bottom = placed.at(-1)?.top ?? 0;
    return node;
  }

  place(root, 0);
  const longest = Math.max(...nodes.map((node) => node.x));
  // People travel from left to right in both directions, so the meeting is on the right on the way there.
  const x = (distance: number) => MARGIN.x + (direction === 'outbound' ? longest - distance : distance);
  const flip = <T extends { from: number; to: number; y: number }>(each: T): T => {
    const ends = [x(each.from), x(each.to)].sort((a, b) => a - b) as [number, number];
    return { ...each, from: ends[0], to: ends[1], y: each.y + MARGIN.y };
  };
  const lines = new Map(edges.map((edge) => [edge.line.id, edge.line]));
  return {
    nodes: nodes.map((node) => ({ ...node, x: x(node.x), top: node.top + MARGIN.y, bottom: node.bottom + MARGIN.y })),
    edges: edges.map(flip),
    // A line that continues through a station needs its name only once.
    runs: runs.filter((run) => !runs.some((before) => before.to === run.from && before.y === run.y && before.line.id === run.line.id)).map(flip),
    lines: [...lines.values()],
    width: longest + MARGIN.x * 2,
    height: Math.max(rows - 1, 0) * rowGap + MARGIN.y * 2,
  };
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
