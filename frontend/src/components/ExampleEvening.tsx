/** Explains the idea with the numbers of the Park example, which the tests of the planner use as well. */
export function ExampleEvening() {
  return (
    <figure className="example">
      <svg viewBox="0 0 440 176" role="img" aria-label="Example: Asha reaches Park at 18:20 and must leave at 20:00. Bilal arrives at 18:30 and can stay until 20:15. They have from 18:30 to 20:00 together.">
        <rect x="136" y="30" width="180" height="112" fill="var(--together)" />
        <path d="M136 30v112M316 30v112" stroke="var(--teal)" strokeWidth="2" strokeDasharray="3 4" />
        <text x="226" y="20" textAnchor="middle" className="strong">1 h 30 min together</text>
        <text x="0" y="66" className="strong">Asha</text>
        <text x="0" y="118" className="strong">Bilal</text>
        <g fill="none" strokeWidth="8" strokeLinecap="round">
          <path d="M86 61h30M316 61h70" stroke="#c2413b" />
          <path d="M106 113h30M346 113h80" stroke="#2c5f9e" />
          <path d="M116 61h200M136 113h210" stroke="var(--ink)" strokeWidth="2" />
        </g>
        <g fill="var(--surface)" stroke="var(--ink)" strokeWidth="3">
          <circle cx="116" cy="61" r="6" />
          <circle cx="316" cy="61" r="6" />
          <circle cx="136" cy="113" r="6" />
          <circle cx="346" cy="113" r="6" />
        </g>
        <text x="136" y="164" textAnchor="middle">18:30</text>
        <text x="316" y="164" textAnchor="middle">20:00</text>
      </svg>
      <figcaption>
        <strong>An example.</strong> Bilal arrives last, so they start at 18:30. Asha’s train home leaves first, so they finish at 20:00.
      </figcaption>
    </figure>
  );
}
