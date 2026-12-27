import { Minus, Plus } from 'lucide-react';
import { useId, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { Itinerary, StationRef } from '../api/types';
import { names } from '../lib/explain';
import { lineColor } from '../lib/lines';
import { type Direction, layOut } from '../lib/schematic';

const ROW_GAP = 86;
const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2];
/** Below this, the names of stations would be too small to read, so the map scrolls instead. */
const SMALLEST_FIT = 0.88;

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

  // The names of stops are written at an angle above the line, so the longest one decides how much room they need.
  const slanted = useMemo(() => {
    const stops = itineraries.flatMap((each) => each[direction].rides.flatMap((ride) => ride.stops));
    return showStops ? Math.max(0, ...stops.map((stop) => stop.station.name.length)) * 5.5 : 0;
  }, [itineraries, direction, showStops]);
  const map = useMemo(() => layOut(itineraries, direction, station, ROW_GAP + slanted), [itineraries, direction, station, slanted]);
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

  const step = (by: 1 | -1) => {
    const next = by === 1 ? ZOOMS.find((each) => each > scale + 0.01) : ZOOMS.findLast((each) => each < scale - 0.01);
    if (next) setZoom(next);
  };
  const faded = (memberIds: string[]) => (highlight && !memberIds.includes(highlight) ? 'faded' : undefined);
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
          Name every stop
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
      <div className="schematic-view" ref={viewport} tabIndex={scrolls ? 0 : undefined} role="group" aria-label="Map of the journeys">
        <svg
          width={map.width * scale}
          height={(map.height + slanted + extra) * scale}
          viewBox={`0 ${-slanted} ${map.width} ${map.height + slanted + extra}`}
          role="img"
          aria-labelledby={title}
        >
          <title id={title}>{`${describe}.`}</title>
          {map.edges.map((edge) => (
            <line
              key={`${edge.line.id}-${edge.from}-${edge.y}`}
              className={faded(edge.memberIds)}
              x1={edge.from}
              x2={edge.to}
              y1={edge.y}
              y2={edge.y}
              stroke={lineColor(edge.line)}
              strokeWidth="8"
            />
          ))}
          {!showStops &&
            map.runs.map((run) => (
              <text key={`${run.line.id}-${run.from}-${run.y}`} className={`line-name ${faded(run.memberIds) ?? ''}`} x={(run.from + run.to) / 2} y={run.y - 13} textAnchor="middle">
                {run.line.name}
              </text>
            ))}
          {map.nodes.map((node) => {
            const radius = node.kind === 'meeting' ? 13 : node.kind === 'stop' ? 3.5 : 8;
            const label = node.kind === 'stop' ? showStops : true;
            return (
              <g key={`${node.station.id}-${node.x}-${node.top}`} className={[`node-${node.kind}`, faded(node.memberIds)].filter(Boolean).join(' ')}>
                <rect x={node.x - radius} y={node.top - radius} width={radius * 2} height={node.bottom - node.top + radius * 2} rx={radius} />
                {label && node.kind === 'stop' && (
                  // At the end nearer to the meeting, a station can cover the rows above, so the names lean the other way.
                  <text
                    transform={`translate(${node.x} ${node.top - 12}) rotate(${direction === 'outbound' ? 45 : -45})`}
                    textAnchor={direction === 'outbound' ? 'end' : 'start'}
                  >
                    {node.station.name}
                  </text>
                )}
                {label && node.kind !== 'stop' && (
                  <text x={node.x} y={node.bottom + radius + 16} textAnchor="middle">
                    {node.station.name}
                  </text>
                )}
                {node.people.length > 0 && (
                  <text className="people" x={node.x} y={showStops ? node.bottom + radius + 34 : node.top - radius - 9} textAnchor="middle">
                    {names(node.people)}
                  </text>
                )}
              </g>
            );
          })}
        </svg>
      </div>
      <figcaption>
        <ul className="legend" aria-label="Lines on this map">
          {map.lines.map((line) => (
            <li key={line.id}>
              <i className="key-line" style={{ background: lineColor(line) }} /> {line.name}
            </li>
          ))}
          <li>
            <i className="key-meeting" /> Meeting at {station.name}
          </li>
        </ul>
        <p className="hint">A diagram of these journeys only. Distances and directions are not to scale.</p>
      </figcaption>
    </figure>
  );
}
