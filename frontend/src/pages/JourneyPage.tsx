import { ArrowLeft, Footprints, Hourglass } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import type { Change, Itinerary, Journey, Member, MissedConnection, Ride } from '../api/types';
import { LineChip } from '../components/LineChip';
import { Notice } from '../components/Notice';
import { SchematicMap } from '../components/SchematicMap';
import { changesText, stopsText } from '../lib/explain';
import { lineColor } from '../lib/lines';
import { clockOn, dateOf, deadline, duration, formatShortDate, secondsToSpare } from '../lib/time';
import { CalculationProblem, useCalculatedPlan } from './ResultsPage';

export function JourneyPage() {
  const { stationId, memberId } = useParams();
  const { group, calculated, outdated, calculating, calculationError, calculate } = useCalculatedPlan();
  const [direction, setDirection] = useState<'outbound' | 'homeward'>('outbound');
  const navigate = useNavigate();
  const recommendation = calculated?.plan.recommendations.find((each) => each.station.id === stationId);
  const itinerary = recommendation?.itineraries.find((each) => each.memberId === memberId);
  const title = itinerary ? `${itinerary.name}’s journey` : 'Journey';

  useEffect(() => {
    document.title = `${title} · Last Train Home`;
  }, [title]);

  const back = (
    <Link to={`/plans/${group.id}/results${stationId ? `?station=${encodeURIComponent(stationId)}` : ''}`} className="back">
      <ArrowLeft aria-hidden /> Where to meet
    </Link>
  );
  if (!calculated) {
    return (
      <div className="journey-page">
        {back}
        {calculationError !== null ? (
          <CalculationProblem error={calculationError} onRetry={calculate} />
        ) : (
          <p className="loading" role="status">{calculating ? 'Working out the journeys…' : 'There is no result yet.'}</p>
        )}
      </div>
    );
  }
  const { plan } = calculated;
  const member = calculated.group.members.find((each) => each.id === memberId);
  if (!recommendation || !itinerary || !member) {
    return (
      <div className="journey-page">
        {back}
        <Notice kind="info" title="This journey is not part of the latest result">
          <p>The plan has probably changed since this address was opened.</p>
        </Notice>
      </div>
    );
  }

  const go = (station: string, person: string) =>
    void navigate(`/plans/${group.id}/results/${encodeURIComponent(station)}/${person}`, { replace: true });
  const journey = itinerary[direction];

  return (
    <div className="journey-page">
      {back}
      {outdated && (
        <Notice kind="warning" title="This journey is out of date" action={<button type="button" className="button" disabled={calculating} onClick={calculate}>{calculating ? 'Recalculating…' : 'Recalculate'}</button>}>
          <p>Someone has changed the plan since it was worked out.</p>
        </Notice>
      )}
      <div className="page-head">
        <h1>{title}</h1>
        <div className="selectors">
          <label>
            Person
            <select value={itinerary.memberId} onChange={(event) => go(recommendation.station.id, event.target.value)}>
              {recommendation.itineraries.map((each) => (
                <option key={each.memberId} value={each.memberId}>
                  {each.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            Meeting at
            <select value={recommendation.station.id} onChange={(event) => go(event.target.value, itinerary.memberId)}>
              {plan.recommendations.map((each) => (
                <option key={each.station.id} value={each.station.id}>
                  {each.station.name}
                </option>
              ))}
            </select>
          </label>
        </div>
      </div>

      <div className="switch large" role="group" aria-label="Direction">
        <button type="button" aria-pressed={direction === 'outbound'} onClick={() => setDirection('outbound')}>
          Going there <span>{times(itinerary.outbound, plan.travelDate)}</span>
        </button>
        <button type="button" aria-pressed={direction === 'homeward'} onClick={() => setDirection('homeward')}>
          Going home <span>{times(itinerary.homeward, plan.travelDate)}</span>
        </button>
      </div>

      <div className="journey-columns">
        <div>
          <JourneySummary journey={journey} />
          {direction === 'homeward' && <Deadline journey={journey} member={member} travelDate={plan.travelDate} />}
          <JourneySteps journey={journey} travelDate={plan.travelDate} />
          {direction === 'homeward' && <MissedConnections itinerary={itinerary} member={member} travelDate={plan.travelDate} complete={plan.complete} />}
        </div>
        <aside aria-label="Map of this journey">
          {journey.rides.length > 0 && (
            <SchematicMap key={direction + itinerary.memberId} itineraries={recommendation.itineraries} station={recommendation.station} direction={direction} highlight={itinerary.memberId} />
          )}
        </aside>
      </div>
    </div>
  );
}

const times = (journey: Journey, travelDate: string) =>
  journey.rides.length === 0 ? 'no travel' : `${clockOn(journey.departure, travelDate)} – ${clockOn(journey.arrival, travelDate)}`;

function JourneySummary({ journey }: { journey: Journey }) {
  if (journey.rides.length === 0) {
    return <p className="lead">No train is needed. {journey.from.name} is where the meeting is.</p>;
  }
  return (
    <dl className="journey-summary">
      <div>
        <dt>Total journey time</dt>
        <dd>{duration(journey.durationSeconds)}</dd>
      </div>
      <div>
        <dt>Changes</dt>
        <dd>{changesText(journey.changes.length)}</dd>
      </div>
      {journey.changes.length > 0 && (
        <>
          <div>
            <dt>Walking</dt>
            <dd>{duration(journey.walkingSeconds)}</dd>
          </div>
          <div>
            <dt>Waiting</dt>
            <dd>{duration(journey.waitingSeconds)}</dd>
          </div>
        </>
      )}
    </dl>
  );
}

function Deadline({ journey, member, travelDate }: { journey: Journey; member: Member; travelDate: string }) {
  const spare = secondsToSpare(journey.arrival, member, travelDate);
  if (journey.rides.length === 0) return null;
  return (
    <p className="deadline-line">
      At {journey.to.name}, the home station, at <strong>{clockOn(journey.arrival, travelDate)}</strong>, {spare === 0 ? 'exactly at the deadline' : <strong>{duration(spare)} before the deadline</strong>} of{' '}
      {deadline(member, travelDate)}.
    </p>
  );
}

function JourneySteps({ journey, travelDate }: { journey: Journey; travelDate: string }) {
  return (
    <ol className="steps">
      {journey.rides.map((ride, index) => {
        const change = journey.changes[index];
        return (
          <li key={ride.tripId}>
            <RideStep ride={ride} travelDate={travelDate} />
            {change && <ChangeStep change={change} />}
          </li>
        );
      })}
    </ol>
  );
}

function RideStep({ ride, travelDate }: { ride: Ride; travelDate: string }) {
  const first = ride.stops[0];
  const last = ride.stops.at(-1);
  if (!first || !last) return null;
  const between = ride.stops.slice(1, -1);
  const platform = (name: string | null) => name && <span className="platform">Platform {name.replace(/^platform\s+/i, '')}</span>;
  // A train after midnight can belong to the evening before, and that is how a station lists it.
  const otherDay = ride.serviceDate !== dateOf(first.departure);
  return (
    <div className="ride" style={{ '--line': lineColor(ride.line) } as React.CSSProperties}>
      <div className="ride-stop">
        <time dateTime={first.departure}>{clockOn(first.departure, travelDate)}</time>
        <strong>{first.station.name}</strong>
        {platform(first.platform)}
      </div>
      <div className="ride-middle">
        <p>
          <LineChip line={ride.line} icon /> towards {ride.towards.name}
        </p>
        {otherDay && <p className="hint">Part of the {formatShortDate(ride.serviceDate)} timetable</p>}
        <details>
          <summary>
            {stopsText(ride.stops.length - 1)}, {duration((Date.parse(last.arrival) - Date.parse(first.departure)) / 1000)}
          </summary>
          {between.length > 0 && (
            <ul>
              {between.map((stop) => (
                <li key={stop.station.id}>
                  <time dateTime={stop.arrival}>{clockOn(stop.arrival, travelDate)}</time> {stop.station.name}
                </li>
              ))}
            </ul>
          )}
          <p className="hint">Timetable reference: {ride.tripId}</p>
        </details>
      </div>
      <div className="ride-stop">
        <time dateTime={last.arrival}>{clockOn(last.arrival, travelDate)}</time>
        <strong>{last.station.name}</strong>
        {platform(last.platform)}
      </div>
    </div>
  );
}

const ChangeStep = ({ change }: { change: Change }) => (
  <div className="change">
    <p>
      <strong>Change at {change.station.name}</strong>
    </p>
    <p>
      <Footprints aria-hidden /> {duration(change.walkingSeconds)} walk
      {change.walkAssumed && <span className="tag assumed">assumed</span>}
    </p>
    <p>
      <Hourglass aria-hidden /> {duration(change.waitingSeconds)} wait
    </p>
  </div>
);

function MissedConnections({ itinerary, member, travelDate, complete }: { itinerary: Itinerary; member: Member; travelDate: string; complete: boolean }) {
  if (itinerary.missedConnections.length === 0) return null;
  return (
    <section className="missed" aria-labelledby="missed-heading">
      <h2 id="missed-heading">If a connection is missed</h2>
      <ul>
        {itinerary.missedConnections.map((missed) => (
          <Missed key={missed.missedTripId} missed={missed} home={itinerary.homeward.to.name} member={member} travelDate={travelDate} />
        ))}
      </ul>
      <p className="hint">
        This compares timetables only. It does not say how likely a delay is.
        {!complete && ' Someone’s time reaches a day without a timetable, so there may be later trains that we cannot see.'}
      </p>
    </section>
  );
}

function Missed({ missed, home, member, travelDate }: { missed: MissedConnection; home: string; member: Member; travelDate: string }) {
  const { fallback } = missed;
  return (
    <li className={fallback ? 'has-fallback' : 'no-fallback'}>
      <p>
        The <strong>{clockOn(missed.missedDeparture, travelDate)}</strong> from <strong>{missed.station.name}</strong>
      </p>
      {fallback ? (
        <p>
          Take the {clockOn(fallback.departure, travelDate)} {fallback.rides.map((ride) => ride.line.name).join(', then ')} and reach {fallback.to.name} at{' '}
          <strong>{clockOn(fallback.arrival, travelDate)}</strong>. That is still in time for {deadline(member, travelDate)}.
        </p>
      ) : (
        <p>
          <strong>No later train reaches {home} by {deadline(member, travelDate)}.</strong> This connection has to work.
        </p>
      )}
    </li>
  );
}
