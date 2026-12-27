import type { Member } from '../api/types';
import { addDays, deadline, deadlineMinute, formatShortDate, hourMarks, markShift, startMinute, timeOf } from '../lib/time';

interface Props {
  members: Member[];
  travelDate: string;
  you: string | null;
}

/** Shows when each person is out, on one shared time axis. */
export function AvailabilityChart({ members, travelDate, you }: Props) {
  const from = Math.floor(Math.min(...members.map(startMinute)) / 30) * 30;
  const until = Math.ceil(Math.max(...members.map(deadlineMinute)) / 30) * 30;
  const percent = (minute: number) => ((minute - from) / (until - from)) * 100;
  const position = (minute: number) => `${percent(minute)}%`;
  const overlapStart = Math.max(...members.map(startMinute));
  const overlapEnd = Math.min(...members.map(deadlineMinute));

  return (
    <figure className="availability">
      <figcaption>
        {members.length > 1 && overlapEnd > overlapStart
          ? `Everyone is out between ${timeOf(overlapStart)} and ${timeOf(overlapEnd)}${overlapEnd >= 24 * 60 ? ` (${formatShortDate(addDays(travelDate, 1))})` : ''}. Journeys have to fit in as well.`
          : members.length > 1
            ? 'There is no time when everyone is out.'
            : 'The time between leaving and reaching the home station.'}
      </figcaption>
      <div className="axis" aria-hidden>
        {hourMarks(from, until).map((minute) => (
          <span key={minute} style={{ left: position(minute), translate: markShift(percent(minute)) }}>
            {timeOf(minute)}
          </span>
        ))}
      </div>
      <ul>
        {members.map((member) => (
          <li key={member.id}>
            <span className="who">{member.id === you ? `${member.name} (you)` : member.name}</span>
            <span className="track">
              {members.length > 1 && overlapEnd > overlapStart && (
                <span className="overlap" style={{ left: position(overlapStart), right: `calc(100% - ${position(overlapEnd)})` }} />
              )}
              <span className="bar" style={{ left: position(startMinute(member)), right: `calc(100% - ${position(deadlineMinute(member))})` }} />
            </span>
            <span className="times">
              {member.availableFrom} – {deadline(member, travelDate)}
            </span>
          </li>
        ))}
      </ul>
    </figure>
  );
}
