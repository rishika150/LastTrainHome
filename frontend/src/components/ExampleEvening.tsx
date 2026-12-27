/** Two rows of one evening: travel to the meeting, the visit, and travel home. Numbers are minutes after 18:00. */
const PEOPLE = [
  { name: 'Asha', there: [5, 20], home: [120, 155], limit: 165, color: '#c2413b', note: 'must leave first' },
  { name: 'Bilal', there: [15, 30], home: [135, 175], limit: 180, color: '#2c5f9e', note: 'arrives last' },
] as const;

const LEFT = 104;
const x = (minute: number) => LEFT + minute * 2.05;

/** Explains the idea with the numbers of the Park example, which the tests of the planner use as well. */
export function ExampleEvening() {
  return (
    <figure className="example">
      <figcaption>
        <strong>How the time is found</strong>
        <span>Bilal arrives last, so the meeting starts at 18:30. Asha’s train to the home station leaves first, so it ends at 20:00.</span>
      </figcaption>
      <svg
        viewBox="0 0 500 222"
        role="img"
        aria-label="Example: Asha travels from 18:05 to 18:20 and must leave at 20:00 to reach the home station by 20:45. Bilal travels from 18:15 to 18:30 and could stay until 20:15. They have from 18:30 to 20:00 together, 1 hour 30 minutes."
      >
        <rect x={x(30)} y="26" width={x(120) - x(30)} height="150" fill="var(--together)" />
        <path d={`M${x(30)} 26v150M${x(120)} 26v150`} stroke="var(--teal)" strokeWidth="1.5" />
        <path d={`M${x(30)} 6h${x(120) - x(30)}v20H${x(30)}z`} fill="var(--teal)" />
        <text x={x(75)} y="21" textAnchor="middle" className="together-text">
          1 h 30 min together
        </text>
        {PEOPLE.map((person, index) => {
          const y = 66 + index * 70;
          return (
            <g key={person.name}>
              <text x="0" y={y} className="strong">
                {person.name}
              </text>
              <text x="0" y={y + 18}>{person.note}</text>
              <path d={`M${x(0)} ${y}H${x(person.limit)}`} stroke="#8d8672" strokeWidth="2" strokeDasharray="2 5" />
              <path d={`M${x(person.there[1])} ${y}H${x(person.home[0])}`} stroke="var(--ink)" strokeWidth="5" />
              {[person.there, person.home].map(([from, until]) => (
                <rect key={from} x={x(from)} y={y - 8} width={x(until) - x(from)} height="16" rx="4" fill={person.color} />
              ))}
              <path d={`M${x(person.limit)} ${y - 13}v26`} stroke="var(--ink)" strokeWidth="2.5" />
            </g>
          );
        })}
        {[0, 30, 120, 180].map((minute) => (
          <text key={minute} x={x(minute)} y="200" textAnchor="middle" className={minute === 30 || minute === 120 ? 'strong' : undefined}>
            {`${18 + Math.floor(minute / 60)}:${String(minute % 60).padStart(2, '0')}`}
          </text>
        ))}
      </svg>
      <ul className="legend" aria-hidden>
        <li>
          <i className="key-train" /> On a train
        </li>
        <li>
          <i className="key-stay" /> At the station
        </li>
        <li>
          <i className="key-deadline" /> Home station deadline
        </li>
      </ul>
    </figure>
  );
}
