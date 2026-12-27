import { Minus, Plus } from 'lucide-react';
import { useId, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { Itinerary, StationRef } from '../api/types';
import { names } from '../lib/explain';
import { lineColor } from '../lib/lines';
import { type Direction, layOut, type SchematicNode, shortNames } from '../lib/schematic';

const ROW_GAP = 78;
/** On a phone, names take two lines. */
const ROW_GAP_COMPACT = 92;
const COMPACT_BELOW = 560;
const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2];
/** Below this, the names of stations would be too small to read, so the map scrolls instead. */
const SMALLEST_FIT = 0.78;

interface Props {
  itineraries: Itinerary[];
  station: StationRef;
  /** Only this person's journey is drawn in full color. */
  highlight?: string | undefined;
  /** Shows one direction only, without the choice. */
  direction?: Direction;
}

/** Draws the journeys as lines that meet at one station. It is not to scale and says so. */
export function SchematicMap({ itineraries, station, highlight, direction: fixed }: Props) {
  const [chosen, setChosen] = useState<Direction>('outbound');
  const [showStops, setShowStops] = useState(false);
  const [zoom, setZoom] = useState<number | null>(null);
  const [available, setAvailable] = useState(0);
  const viewport = useRef<HTMLDivElement>(null);
  const title = useId();
  const direction = fixed ?? chosen;
  const compact = available > 0 && available < COMPACT_BELOW;

  // The names of stops are written at an angle above the line, so the longest one decides how much room they need.
  const slanted = useMemo(() => {
    const stops = itineraries.flatMap((each) => each[direction].rides.flatMap((ride) => ride.stops));
    return showStops ? Math.max(0, ...stops.map((stop) => stop.station.name.length)) * 5.5 : 0;
  }, [itineraries, direction, showStops]);
  const map = useMemo(
    () => layOut(itineraries, direction, station, { rowGap: (compact ? ROW_GAP_COMPACT : ROW_GAP) + slanted, compact, highlight }),
    [itineraries, direction, station, slanted, compact, highlight],
  );
  const extra = showStops ? 18 : 0;
  const fit = available ? Math.min(1.3, Math.max(SMALLEST_FIT, available / map.width)) : 1;
  const scale = zoom ?? fit;
  const scrolls = available > 0 && map.width * scale > available + 1;

  useLayoutEffect(() => {
    const element = viewport.current;
    if (!element) return;
    const measure = () => setAvailable(element.clientWidth);
    measure();
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  useLayoutEffect(() => {
    // When the map is wider than the screen, the meeting is what people want to see first.
    const element = viewport.current;
    if (element) element.scrollLeft = direction === 'outbound' ? element.scrollWidth : 0;
  }, [direction, scale, map]);

  const shown = map.nodes.filter((node) => showStops || node.kind !== 'stop').map((node) => node.station.name);
  const repeated = [...new Set(shown.filter((name, index) => shown.indexOf(name) !== index))];
  const shortened = map.nodes.filter((node) => node.people.length > 0 && shortNames(node.people, compact) !== names(node.people)).map((node) => names(node.people));

  const step = (by: 1 | -1) => {
    const next = by === 1 ? ZOOMS.find((each) => each > scale + 0.01) : ZOOMS.findLast((each) => each < scale - 0.01);
    if (next) setZoom(next);
  };
  const isFaded = (memberIds: string[]) => highlight !== undefined && !memberIds.includes(highlight);
  const faded = (name: string, memberIds: string[]) => (isFaded(memberIds) ? `${name} faded` : name);
  const describe = itineraries
    .map((itinerary) => {
      const journey = itinerary[direction];
      const lines = journey.rides.map((ride) => ride.line.name);
      return lines.length === 0
        ? `${itinerary.name} is already at ${station.name}`
        : `${itinerary.name} goes from ${journey.from.name} to ${journey.to.name} by ${lines.join(', then ')}${journey.changes.length ? `, changing at ${names(journey.changes.map((change) => change.station.name))}` : ''}`;
    })
    .join('. ');

  return (
    <figure className="schematic">
      <div className="schematic-tools">
        {!fixed && (
          <div className="switch" role="group" aria-label="Journeys to show">
            <button type="button" aria-pressed={direction === 'outbound'} onClick={() => setChosen('outbound')}>
              Going there
            </button>
            <button type="button" aria-pressed={direction === 'homeward'} onClick={() => setChosen('homeward')}>
              Going home
            </button>
          </div>
        )}
        <label className="check">
          <input type="checkbox" checked={showStops} onChange={(event) => setShowStops(event.target.checked)} />
          Show all stops
        </label>
        <div className="zoom" role="group" aria-label="Size of the map">
          <button type="button" className="icon-button" aria-label="Smaller" disabled={scale <= (ZOOMS[0] ?? 0)} onClick={() => step(-1)}>
            <Minus aria-hidden />
          </button>
          <button type="button" className="icon-button" aria-label="Larger" disabled={scale >= (ZOOMS.at(-1) ?? 2)} onClick={() => step(1)}>
            <Plus aria-hidden />
          </button>
          {zoom !== null && (
            <button type="button" className="link-button" onClick={() => setZoom(null)}>
              Fit
            </button>
          )}
        </div>
      </div>

      {/* The area scrolls when the map is wider than the page, so the keyboard must be able to reach it. */}
      {/* eslint-disable-next-line jsx-a11y/no-noninteractive-tabindex */}
      <div className={compact ? 'schematic-view compact' : 'schematic-view'} ref={viewport} tabIndex={scrolls ? 0 : undefined} role="group" aria-label="Map of the journeys">
        <svg
          width={map.width * scale}
          height={(map.height + slanted + extra) * scale}
          viewBox={`0 ${-slanted} ${map.width} ${map.height + slanted + extra}`}
          role="img"
          aria-labelledby={title}
        >
          <title id={title}>{`${describe}.`}</title>
          {/* The chosen journey is drawn last, so that nothing covers it. */}
          {[...map.edges]
            .sort((a, b) => Number(!isFaded(a.memberIds)) - Number(!isFaded(b.memberIds)))
            .map((edge) => (
              <line
                key={`${edge.line.id}-${edge.from}-${edge.y}`}
                className={faded('track', edge.memberIds)}
                x1={edge.from}
                x2={edge.to}
                y1={edge.y}
                y2={edge.y}
                stroke={lineColor(edge.line)}
              />
            ))}
          {!showStops &&
            map.runs.map((run) => (
              <text key={`${run.line.id}-${run.from}-${run.y}`} className={faded('line-name', run.memberIds)} x={(run.from + run.to) / 2} y={run.y - 12} textAnchor="middle">
                {run.line.name}
              </text>
            ))}
          {map.nodes.map((node) => (
            <g key={`${node.station.id}-${node.x}-${node.top}`} className={faded(`node-${node.kind}`, node.memberIds)}>
              {node.rows.length > 1 && <line className="same-station station-shape" x1={node.x} x2={node.x} y1={node.top} y2={node.bottom} />}
              {node.rows.map((row) => (
                <circle key={row} className="platform-mark station-shape" cx={node.x} cy={row} r={node.kind === 'stop' ? 3 : 7} />
              ))}
              {node.kind === 'meeting' ? (
                <Meeting node={node} y={map.meetingY} outbound={direction === 'outbound'} compact={compact} />
              ) : node.kind === 'stop' ? (
                showStops && (
                  // At the end nearer to the meeting, a station can cover the rows above, so the names lean the other way.
                  <text
                    transform={`translate(${node.x} ${node.top - 11}) rotate(${direction === 'outbound' ? 45 : -45})`}
                    textAnchor={direction === 'outbound' ? 'end' : 'start'}
                  >
                    {node.station.name}
                  </text>
                )
              ) : (
                <Label name={node.station.name} x={node.x} y={node.bottom + 24} compact={compact} />
              )}
              {node.kind !== 'meeting' && node.people.length > 0 && (
                // People have a level of their own above the names of lines or, with all stops, below the station.
                <text className="people" x={node.x} y={showStops ? node.bottom + 42 + 15 * (labelLines(node.station.name, compact).length - 1) : node.top - 28} textAnchor="middle">
                  {shortNames(node.people, compact)}
                </text>
              )}
            </g>
          ))}
        </svg>
      </div>
      <figcaption>
        <ul className="legend" aria-label="Lines on this map">
          {map.lines.map((line) => (
            <li key={line.id}>
              <i className="key-line" style={{ background: lineColor(line) }} /> {line.name}
            </li>
          ))}
        </ul>
        <ul className="legend" aria-label="Symbols on this map">
          <li>
            <i className="key-meeting" /> Meeting point
          </li>
          <li>
            <i className="key-end" /> {direction === 'outbound' ? 'Starting station' : 'Home station'}
          </li>
          {map.nodes.some((node) => node.kind === 'interchange') && (
            <li>
              <i className="key-interchange" /> Change of train
            </li>
          )}
          {map.nodes.some((node) => node.rows.length > 1) && (
            <li>
              <i className="key-same" /> The same station, not a line
            </li>
          )}
          {highlight !== undefined && itineraries.length > 1 && (
            <li>
              <i className="key-other" /> Other people’s routes
            </li>
          )}
        </ul>
        <p className="hint">
          Schematic of these journeys only. Not to scale and not geographic.
          {repeated.length > 0 && ` ${names(repeated)} ${repeated.length === 1 ? 'appears' : 'appear'} more than once, because routes pass on different lines.`}
        </p>
        {shortened.length > 0 && <p className="hint">Names in full: {shortened.join('; ')}.</p>}
      </figcaption>
    </figure>
  );
}

/** A target on the meeting station, with its name on the side where no line can be. */
function Meeting({ node, y, outbound, compact }: { node: SchematicNode; y: number; outbound: boolean; compact: boolean }) {
  const side = outbound ? 1 : -1;
  return (
    <>
      <circle className="meeting-mark station-shape" cx={node.x} cy={y} r="13" />
      <circle className="meeting-ring" cx={node.x} cy={y} r="6" />
      {compact ? (
        <Label name={node.station.name} x={node.x} y={y + 31} compact />
      ) : (
        <text x={node.x + side * 24} y={y + 6} textAnchor={outbound ? 'start' : 'end'}>
          {node.station.name}
        </text>
      )}
      {node.people.length > 0 && (
        <text
          className="people"
          x={compact ? node.x : node.x + side * 24}
          y={compact ? node.top - 28 : y + 24}
          textAnchor={compact ? 'middle' : outbound ? 'start' : 'end'}
        >
          {shortNames(node.people, compact)}
        </text>
      )}
    </>
  );
}

/** The name of a station, centered. On a phone it takes two lines when it has several words. */
function Label({ name, x, y, compact }: { name: string; x: number; y: number; compact: boolean }) {
  const lines = labelLines(name, compact);
  return (
    <text x={x} y={y} textAnchor="middle">
      {lines.map((line, index) => (
        <tspan key={line} x={x} dy={index === 0 ? 0 : 15}>
          {line}
        </tspan>
      ))}
    </text>
  );
}

/** On a phone, a long name is split at the space nearest to its middle. */
function labelLines(name: string, compact: boolean): string[] {
  const spaces = [...name].flatMap((letter, index) => (letter === ' ' ? [index] : []));
  if (!compact || name.length <= 9 || spaces.length === 0) return [name];
  const middle = spaces.reduce((best, each) => (Math.abs(each - name.length / 2) < Math.abs(best - name.length / 2) ? each : best));
  return [name.slice(0, middle), name.slice(middle + 1)];
}
