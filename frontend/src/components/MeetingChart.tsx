import { House } from 'lucide-react';
import type { CSSProperties } from 'react';
import type { Group, Itinerary, Journey, Recommendation } from '../api/types';
import { lineColor } from '../lib/lines';
import { clockOn, deadline, deadlineMinute, duration, hourMarks, markShift, minuteOn, startMinute, timeOf } from '../lib/time';

interface Props {
  recommendation: Recommendation;
  group: Group;
}

/**
 * The evening of the whole group on one time axis: each person's trains, their time at the station
 * and the part that everyone shares.
 */
export function MeetingChart({ recommendation, group }: Props) {
  const minute = (moment: string) => minuteOn(moment, group.travelDate);
  const rows = recommendation.itineraries.flatMap((itinerary) => {
    const member = group.members.find((each) => each.id === itinerary.memberId);
    return member ? [{ itinerary, member }] : [];
  });
  const from = Math.floor(Math.min(...rows.map(({ member }) => startMinute(member))) / 15) * 15;
  const until = Math.ceil(Math.max(...rows.map(({ member }) => deadlineMinute(member))) / 15) * 15;
  const at = (value: number) => ((value - from) / (until - from)) * 100;
  const between = (start: number, end: number): CSSProperties => ({ left: `${at(start)}%`, width: `${Math.max(at(end) - at(start), 0)}%` });
  const start = minute(recommendation.start);
  const end = minute(recommendation.end);

  return (
    <div className="meeting-chart">
      <div className="chart-head" aria-hidden>
        <div className="plot">
          {end > start && (
            <span className="together-label" style={between(start, end)}>
              <b>{duration(recommendation.durationSeconds)}</b> together
            </span>
          )}
        </div>
      </div>
      <ul>
        {rows.map(({ itinerary, member }) => (
          <li key={member.id}>
            <span className="who">
              {member.name}
              <small>{limits(recommendation, itinerary)}</small>
            </span>
            <span className="plot" aria-hidden>
              {end > start && <span className="together" style={between(start, end)} />}
              <span className="window" style={between(startMinute(member), deadlineMinute(member))} />
              <span className="stay" style={between(minute(itinerary.outbound.arrival), minute(itinerary.homeward.departure))} />
              <Trains journey={itinerary.outbound} between={between} minute={minute} />
              <Trains journey={itinerary.homeward} between={between} minute={minute} />
              <span className="deadline" style={{ left: `${at(deadlineMinute(member))}%` }}>
                <House />
              </span>
            </span>
            <span className="visually-hidden">
              {`Arrives ${clockOn(itinerary.outbound.arrival, group.travelDate)}, must leave ${clockOn(itinerary.homeward.departure, group.travelDate)}, at the home station at ${clockOn(itinerary.homeward.arrival, group.travelDate)}, deadline ${deadline(member, group.travelDate)}.`}
            </span>
          </li>
        ))}
      </ul>
      <div className="axis" aria-hidden>
        <div className="plot">
          {hourMarks(from, until).map((mark) => (
            <span key={mark} style={{ left: `${at(mark)}%`, translate: markShift(at(mark)) }}>
              {timeOf(mark)}
            </span>
          ))}
        </div>
      </div>
      <ul className="legend" aria-label="What the chart shows">
        <li>
          <i className="key-train" /> On a train, in the colour of its line
        </li>
        <li>
          <i className="key-stay" /> At {recommendation.station.name}
        </li>
        <li>
          <i className="key-together" /> Everyone is there
        </li>
        <li>
          <House aria-hidden /> Home station deadline
        </li>
      </ul>
    </div>
  );
}

function limits(recommendation: Recommendation, itinerary: Itinerary): string {
  const first = recommendation.startSetBy.includes(itinerary.memberId);
  const last = recommendation.endSetBy.includes(itinerary.memberId);
  return first && last ? 'arrives last, leaves first' : first ? 'arrives last' : last ? 'must leave first' : '';
}

interface TrainsProps {
  journey: Journey;
  between: (start: number, end: number) => CSSProperties;
  minute: (moment: string) => number;
}

function Trains({ journey, between, minute }: TrainsProps) {
  return journey.rides.map((ride) => {
    const first = ride.stops[0];
    const last = ride.stops.at(-1);
    return (
      first &&
      last && (
        <span
          key={ride.tripId + first.departure}
          className="train"
          style={{ ...between(minute(first.departure), minute(last.arrival)), background: lineColor(ride.line) }}
        />
      )
    );
  });
}
