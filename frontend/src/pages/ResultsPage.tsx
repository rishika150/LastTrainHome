import { ArrowLeft, ArrowRight, RefreshCw } from 'lucide-react';
import { type ReactNode, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { ApiError } from '../api/client';
import { messageFor } from '../api/messages';
import type { Itinerary, Member, MemberDetails, Plan, Recommendation, Settings, Suggestion } from '../api/types';
import { EditMemberDialog, type Proposal, SettingsDialog } from '../components/GroupDialogs';
import { LineChip } from '../components/LineChip';
import { MeetingChart } from '../components/MeetingChart';
import { Notice } from '../components/Notice';
import { SchematicMap } from '../components/SchematicMap';
import { differences, names, namesOf, whyBefore } from '../lib/explain';
import { clock, clockOn, dateOf, duration, formatDate } from '../lib/time';
import { type Calculated, usePlan } from './PlanLayout';

/** Starts a calculation when a page needs a result and there is none yet, for example after reloading. */
export function useCalculatedPlan() {
  const context = usePlan();
  const { calculated, calculating, calculationError, calculate, group } = context;
  const enough = group.members.length >= 2;
  useEffect(() => {
    if (enough && !calculated && !calculating && calculationError === null) calculate();
  }, [enough, calculated, calculating, calculationError, calculate]);
  return context;
}

export function ResultsPage() {
  const { group, calculated, outdated, calculating, calculationError, calculate } = useCalculatedPlan();
  useEffect(() => {
    document.title = 'Where to meet · Last Train Home';
  }, []);
  const [, setSearch] = useSearchParams();
  /** Shows the best station of the new result, and not one that was chosen from the old one. */
  function calculateAgain() {
    setSearch({}, { replace: true, preventScrollReset: true });
    calculate();
  }

  return (
    <div className="results-page">
      <div className="results-nav">
        <Link to=".." relative="path" className="back">
          <ArrowLeft aria-hidden /> The group
        </Link>
        {calculated && (
          <button type="button" className="button" disabled={calculating} onClick={calculateAgain}>
            <RefreshCw aria-hidden className={calculating ? 'spinning' : undefined} /> {calculating ? 'Recalculating…' : 'Recalculate'}
          </button>
        )}
      </div>

      {calculationError !== null && <CalculationProblem error={calculationError} onRetry={calculateAgain} />}
      {outdated && !calculating && (
        <Notice
          kind="warning"
          title="This result is out of date"
          action={
            <button type="button" className="button primary" onClick={calculateAgain}>
              Recalculate
            </button>
          }
        >
          <p>Someone has changed the plan since, so the meeting and trains below may no longer fit.</p>
        </Notice>
      )}

      {group.members.length < 2 && !calculated ? (
        <Notice kind="info" title="Not enough people yet">
          <p>At least two people have to join before a meeting can be planned.</p>
        </Notice>
      ) : calculated ? (
        <div className={outdated || calculating ? 'result old' : 'result'} aria-busy={calculating}>
          <Result {...calculated} current={!outdated && !calculating} onRecalculate={calculateAgain} />
        </div>
      ) : (
        calculating && <Calculating people={group.members.length} />
      )}
    </div>
  );
}

const Calculating = ({ people }: { people: number }) => (
  <div className="calculating" role="status">
    <svg viewBox="0 0 220 60" aria-hidden>
      <path d="M8 12h60l36 18h108" />
      <path d="M8 48h60l36-18h108" />
      <circle cx="104" cy="30" r="9" />
    </svg>
    <p>Comparing every station for {people} people, there and back…</p>
  </div>
);

export function CalculationProblem({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  const code = error instanceof ApiError ? error.code : '';
  const wait = code === 'TOO_MANY_REQUESTS' || code === 'PLANNER_BUSY';
  return (
    <Notice
      kind={wait ? 'warning' : 'error'}
      title={wait ? 'Please wait a moment' : 'The meeting could not be worked out'}
      action={
        code === 'STATION_NOT_IN_TIMETABLE' || code === 'TOO_FEW_MEMBERS' ? (
          <Link to=".." relative="path" className="button">
            Go to the group
          </Link>
        ) : (
          <button type="button" className="button" onClick={onRetry}>
            Try again
          </button>
        )
      }
    >
      <p>{messageFor(error)}</p>
    </Notice>
  );
}

interface ResultProps extends Calculated {
  /** Whether this still is the answer for the group as it is now. */
  current: boolean;
  onRecalculate: () => void;
}

function Result({ plan, group, current, onRecalculate }: ResultProps) {
  const [search, setSearch] = useSearchParams();
  const selected = plan.recommendations.find((each) => each.station.id === search.get('station')) ?? plan.recommendations[0];
  const incomplete = !plan.complete && (
    <Notice kind="warning" title="Part of the time is not covered">
      <p>
        Someone’s time reaches a day without a timetable, so there may be trains that we cannot see.{' '}
        {selected ? 'What you see here works, but there may be something better.' : 'So a meeting may be possible although we find none.'}
      </p>
    </Notice>
  );
  if (!selected) {
    return (
      <>
        {incomplete}
        <NoMeeting plan={plan} group={group} current={current} onRecalculate={onRecalculate} />
      </>
    );
  }

  const best = selected === plan.recommendations[0];
  const station = selected.station.name;
  return (
    <>
      {incomplete}
      <header className="verdict">
        <p className="verdict-rank">{best ? 'Best place to meet' : `Choice ${selected.rank} of ${plan.recommendations.length}`}</p>
        <h1>
          {station}, {clockOn(selected.start, plan.travelDate)} to {clockOn(selected.end, plan.travelDate)}
        </h1>
        <p className="lead">
          {duration(selected.durationSeconds)} together on {formatDate(dateOf(selected.start))}. Leave by {clockOn(selected.end, plan.travelDate)} so that everyone reaches their home station in time.
        </p>
        <nav className="journey-links" aria-label="Individual journeys">
          <span>Trains for</span>
          {selected.itineraries.map((itinerary) => (
            <Link key={itinerary.memberId} to={journeyPath(selected.station.id, itinerary.memberId)}>
              {itinerary.name} <ArrowRight aria-hidden />
            </Link>
          ))}
        </nav>
      </header>

      <Choices plan={plan} selected={selected} onSelect={(id) => setSearch({ station: id }, { replace: true, preventScrollReset: true })} />

      <section aria-labelledby="evening-heading">
        <h2 id="evening-heading">Meeting timeline</h2>
        <p>{limitText(selected, plan.travelDate)}</p>
        <MeetingChart recommendation={selected} group={group} />
      </section>

      <section aria-labelledby="map-heading">
        <h2 id="map-heading">Group routes</h2>
        <SchematicMap key={selected.station.id} itineraries={selected.itineraries} station={selected.station} />
      </section>

      <section aria-labelledby="journeys-heading">
        <h2 id="journeys-heading">Everyone’s journeys</h2>
        {plan.warnings.some((warning) => warning.code === 'ASSUMED_WALKING_TIMES') && plan.dataset.assumedWalkingSeconds !== null && (
          <p>
            Some changes have no published walking time. We assume {duration(plan.dataset.assumedWalkingSeconds)} there and mark those walks.
          </p>
        )}
        <ul className="journey-cards">
          {selected.itineraries.map((itinerary) => (
            <JourneyCard key={itinerary.memberId} itinerary={itinerary} station={selected.station.id} travelDate={plan.travelDate} />
          ))}
        </ul>
      </section>
    </>
  );
}

const journeyPath = (stationId: string, memberId: string) => `${encodeURIComponent(stationId)}/${memberId}`;

function limitText(selected: Recommendation, travelDate: string): string {
  const start = clockOn(selected.start, travelDate);
  const end = clockOn(selected.end, travelDate);
  const last = namesOf(selected, selected.startSetBy);
  const first = namesOf(selected, selected.endSetBy);
  const several = (ids: string[]) => ids.length > 1;
  if (last === first) {
    return `${last} ${several(selected.startSetBy) ? 'arrive' : 'arrives'} last, at ${start}, and ${several(selected.endSetBy) ? 'have' : 'has'} to leave first, at ${end}.`;
  }
  return (
    `${last} ${several(selected.startSetBy) ? 'arrive' : 'arrives'} last, at ${start}. ` +
    `${first} ${several(selected.endSetBy) ? 'have' : 'has'} to leave first, at ${end}.`
  );
}

/** Someone arrives at the very second when someone else, or they themselves, must leave. */
function handover(closest: Recommendation, travelDate: string): string {
  const arriving = namesOf(closest, closest.startSetBy);
  const leaving = namesOf(closest, closest.endSetBy);
  const arrive = closest.startSetBy.length > 1 ? 'arrive' : 'arrives';
  const have = closest.endSetBy.length > 1 ? 'have' : 'has';
  const at = clockOn(closest.start, travelDate);
  return arriving === leaving
    ? `${arriving} ${arrive} at ${at} and ${have} to leave again at the same moment.`
    : `${arriving} ${arrive} at ${at}, exactly when ${leaving} ${have} to leave.`;
}

/** Compares the stations side by side, so it is clear what is gained and lost with each. */
function Choices({ plan, selected, onSelect }: { plan: Plan; selected: Recommendation; onSelect: (id: string) => void }) {
  const choices = plan.recommendations;
  const [first, second] = choices;
  if (!first) return null;
  return (
    <section className="choices-section" aria-labelledby="choices-heading">
      <h2 id="choices-heading">{second ? 'Top meeting locations' : 'Only one meeting location works'}</h2>
      <ol className="choice-list">
        {choices.map((choice) => (
          <li key={choice.station.id}>
            <button type="button" aria-pressed={choice === selected} onClick={() => onSelect(choice.station.id)}>
              <span className="choice-name">
                <span className="choice-rank">{choice.rank}</span> {choice.station.name}
                {choice === first && <span className="choice-best">Best</span>}
              </span>
              <span className="choice-duration">
                <b>{duration(choice.durationSeconds)}</b> together
              </span>
              <span className="choice-time">
                {clockOn(choice.start, plan.travelDate)} – {clockOn(choice.end, plan.travelDate)}
              </span>
              <span className="choice-facts">
                <span>
                  Max. reserved travel time <b>{duration(choice.longestReservedSeconds)}</b>
                </span>
                <span>
                  Total changes <b>{choice.totalChanges}</b>
                </span>
              </span>
              <span className="choice-reason">
                {choice === first ? (
                  second ? (
                    <>
                      <b>Why it is first:</b> {whyBefore(first, second)}.
                    </>
                  ) : (
                    'No other station gives everyone the time you asked for.'
                  )
                ) : (
                  <>
                    <b>Compared with {first.station.name}:</b> {differences(first, choice).join(', ')}.
                  </>
                )}
              </span>
            </button>
          </li>
        ))}
      </ol>
      <details className="more">
        <summary>What is reserved travel time?</summary>
        <p>
          It is the part of a person’s evening that cannot be spent at the meeting: from when they are available until they arrive, and from when
          they leave until the time they must be at their home station. It includes trains, changes, waiting and any minutes to spare at the end. So it
          is never less than the journeys themselves, and equal to them only when there is no waiting for the first train and no time to spare.
        </p>
        <p>
          For example, someone is available from 18:00, arrives at 18:30, leaves at 20:00 and must be at the home station by 20:45. That reserves 30 +
          45 minutes, which is 1 h 15 min.
        </p>
        <p>
          The longest meeting always comes first. Only when two are equally long do we look at the person with the most reserved travel time, and
          prefer the station where that is less. If that is equal too, fewer changes decide.
        </p>
      </details>
    </section>
  );
}

function JourneyCard({ itinerary, station, travelDate }: { itinerary: Itinerary; station: string; travelDate: string }) {
  const missed = itinerary.missedConnections.filter((each) => each.fallback === null).length;
  const row = (label: string, journey: Itinerary['outbound']) => (
    <div className="journey-row">
      <span className="journey-label">{label}</span>
      {journey.rides.length === 0 ? (
        <span>Already there</span>
      ) : (
        <>
          <span className="journey-times">
            {clockOn(journey.departure, travelDate)} – {clockOn(journey.arrival, travelDate)}
          </span>
          <span className="line-chips">
            {journey.rides.map((ride) => (
              <LineChip key={ride.tripId} line={ride.line} />
            ))}
          </span>
          <span className="journey-length">{duration(journey.durationSeconds)}</span>
        </>
      )}
    </div>
  );
  return (
    <li>
      <h3>{itinerary.name}</h3>
      {row('There', itinerary.outbound)}
      {row('Home', itinerary.homeward)}
      {missed > 0 && (
        <p className="card-warning">
          {missed === itinerary.missedConnections.length
            ? 'If a connection on the way home is missed, no later train is in time.'
            : 'For one of the connections on the way home, no later train is in time.'}
        </p>
      )}
      <Link to={journeyPath(station, itinerary.memberId)} className="card-link">
        See {itinerary.name}’s journey <ArrowRight aria-hidden />
      </Link>
    </li>
  );
}

const REASONS: Record<Exclude<Plan['outcome'], 'FOUND' | 'TOO_SHORT'>, { title: string; text: string }> = {
  DATE_NOT_COVERED: {
    title: 'There is no timetable for this day',
    text: 'So we cannot say anything about it. Choose a day that the timetable covers.',
  },
  NO_SERVICE: {
    title: 'No trains run while you are out',
    text: 'No train starts on this day, and none from the night before or the next morning fits anyone’s times. Choose another day.',
  },
  UNREACHABLE: {
    title: 'No station works for everyone',
    text: 'There is no station that each of you can reach and still be back at your home station in time.',
  },
  NO_SHARED_TIME: {
    title: 'You would miss each other',
    text: 'There are stations that each of you can use, but never at the same time.',
  },
};

type Review = { member: Member; proposal: Proposal<MemberDetails> } | { member: null; proposal: Proposal<Settings> };

function NoMeeting({ plan, group, current, onRecalculate }: ResultProps) {
  const [review, setReview] = useState<Review | null>(null);
  const latest = usePlan().group;
  /** A proposal belongs to the group that was planned, and is refused once that has changed. */
  const basis = {
    calculatedFor: group,
    onRecalculate: () => {
      setReview(null);
      onRecalculate();
    },
  };
  const { closest, shortfallSeconds, blockedBy, suggestions } = plan.noMeeting ?? { closest: null, shortfallSeconds: null, blockedBy: [], suggestions: [] };
  const host = latest.you.role === 'HOST' && !latest.closed;
  const me = latest.members.find((member) => member.id === latest.you.memberId);
  const nameOf = (id: string) => group.members.find((member) => member.id === id)?.name ?? 'Someone';
  const minimum = duration(group.minimumMinutes * 60);
  const wholeMinutes = closest ? Math.floor(closest.durationSeconds / 60) : 0;

  let title: string;
  let text: ReactNode;
  if (plan.outcome === 'TOO_SHORT' && closest?.durationSeconds === 0) {
    title = 'There is no time to meet';
    text = (
      <>
        The closest you get is {closest.station.name}. There, {handover(closest, plan.travelDate)} That leaves <strong>no time together</strong>,
        and you asked for {minimum}.
      </>
    );
  } else if (plan.outcome === 'TOO_SHORT' && closest && shortfallSeconds !== null) {
    title = `You can meet, but not for ${minimum}`;
    text = (
      <>
        The most you can have is <strong>{duration(closest.durationSeconds)}</strong> at {closest.station.name}. That is{' '}
        <strong>{duration(shortfallSeconds)} too short</strong>.
      </>
    );
  } else {
    ({ title, text } = REASONS[plan.outcome as keyof typeof REASONS] ?? REASONS.UNREACHABLE);
  }

  return (
    <>
      <header className="verdict no-meeting">
        <h1>{title}</h1>
        <p className="lead">{text}</p>
        {/* Of two people, each would always be fine without the other, so it says nothing. */}
        {blockedBy.length > 0 && group.members.length > 2 && (
          <p>
            Without {blockedBy.length === 1 ? nameOf(blockedBy[0] ?? '') : `either ${blockedBy.map(nameOf).join(' or ')}`}, the others would have a station to
            meet at. Check the stations and times entered there first.
          </p>
        )}
      </header>

      <section aria-labelledby="help-heading">
        <h2 id="help-heading">Suggested changes</h2>
        {suggestions.length > 0 ? (
          <>
            <p>
              {suggestions.length === 1 ? 'This change' : 'Either of these changes'} makes the meeting possible. Each was checked against the timetable, and nothing
              changes until someone saves it. We try steps of 5 minutes, so a slightly smaller change may be enough.
            </p>
            <ul className="suggestions">
              {suggestions.map((suggestion) => (
                <SuggestedChange
                  key={suggestion.memberId + suggestion.change}
                  suggestion={suggestion}
                  name={nameOf(suggestion.memberId)}
                  travelDate={plan.travelDate}
                  current={current}
                  onReview={
                    me?.id === suggestion.memberId && !latest.closed
                      ? () =>
                          setReview({
                            member: me,
                            proposal: {
                              ...basis,
                              values:
                                suggestion.change === 'HOME_LATER'
                                  ? { homeBy: clock(suggestion.suggested), homeByNextDay: dateOf(suggestion.suggested) !== plan.travelDate }
                                  : { availableFrom: clock(suggestion.suggested) },
                              note: 'The suggested time is filled in. It counts only when you save.',
                            },
                          })
                      : undefined
                  }
                />
              ))}
            </ul>
          </>
        ) : plan.outcome === 'DATE_NOT_COVERED' ? null : (
          <p>
            We tried an earlier start or a later deadline for one of you at a time, by up to 30 minutes, as far as the travel day, a limit of 24 hours and
            the timetable allow. None of these was enough{plan.complete ? '' : ', as far as we can see'}. A larger change, changes by several of you or a
            different day might work.
          </p>
        )}
        <div className="buttons">
          {host && wholeMinutes >= 1 && plan.outcome === 'TOO_SHORT' && (
            <button
              type="button"
              className="button"
              disabled={!current}
              onClick={() =>
                setReview({
                  member: null,
                  proposal: {
                    ...basis,
                    values: { minimumMinutes: wholeMinutes },
                    note: `${duration(wholeMinutes * 60)} is the most that works at the moment, in whole minutes. It counts only when you save.`,
                  },
                })
              }
            >
              Accept a shorter meeting
            </button>
          )}
          <Link to=".." relative="path" className="button">
            Go to the group
          </Link>
        </div>
      </section>

      {closest && (
        <section aria-labelledby="closest-heading">
          <h2 id="closest-heading">
            {closest.durationSeconds > 0 ? 'Best available alternative' : 'Closest to a meeting'}: {closest.station.name}
          </h2>
          <p>
            {closest.durationSeconds > 0
              ? limitText(closest, plan.travelDate)
              : closest.durationSeconds === 0
                ? handover(closest, plan.travelDate)
                : `${namesOf(closest, closest.startSetBy)} can be there from ${clockOn(closest.start, plan.travelDate)}, but ${namesOf(closest, closest.endSetBy)} must already leave at ${clockOn(closest.end, plan.travelDate)}.`}
          </p>
          <MeetingChart recommendation={closest} group={group} />
        </section>
      )}

      {review &&
        (review.member ? (
          <EditMemberDialog member={review.member} proposal={review.proposal} onClose={() => setReview(null)} />
        ) : (
          <SettingsDialog proposal={review.proposal} onClose={() => setReview(null)} />
        ))}
    </>
  );
}

interface SuggestedChangeProps {
  suggestion: Suggestion;
  name: string;
  travelDate: string;
  current: boolean;
  onReview: (() => void) | undefined;
}

function SuggestedChange({ suggestion, name, travelDate, current, onReview }: SuggestedChangeProps) {
  const later = suggestion.change === 'HOME_LATER';
  return (
    <li>
      <p>
        <strong>{name}</strong> {later ? 'reaches the home station by' : 'is available from'} <strong>{clockOn(suggestion.suggested, travelDate)}</strong> instead of{' '}
        {clockOn(suggestion.original, travelDate)}
      </p>
      <p className="suggestion-result">
        Result: {duration(suggestion.durationSeconds)} together at {suggestion.station.name}, {clockOn(suggestion.start, travelDate)} to {clockOn(suggestion.end, travelDate)}.
      </p>
      {onReview ? (
        <button type="button" className="button primary" disabled={!current} onClick={onReview}>
          Review this change
        </button>
      ) : (
        <p className="hint">Only {names([name])} can change this. Ask them to edit their times.</p>
      )}
    </li>
  );
}
