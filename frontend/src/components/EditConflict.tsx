import { type ReactNode, useEffect, useRef } from 'react';
import { Notice } from './Notice';

/** On a phone, someone who has just pressed Save is at the other end of the form. */
export function InView({ children }: { children: ReactNode }) {
  const element = useRef<HTMLDivElement>(null);
  useEffect(() => {
    // Without braces, the promise that Chromium returns here would be taken for a clean-up function.
    element.current?.scrollIntoView({ block: 'nearest' });
  }, []);
  return <div ref={element}>{children}</div>;
}

/** One entry, as it is saved now and as it is in the form. */
export interface Difference {
  label: string;
  saved: string;
  entered: string;
}

interface Props {
  title: string;
  differences: Difference[];
  onKeep: () => void;
  onUseSaved: () => void;
  saved: string;
}

/** Shown when the thing being edited was changed elsewhere. Nothing is saved until the person decides. */
export const EditConflict = ({ title, differences, onKeep, onUseSaved, saved }: Props) => (
  <InView>
    <Notice
      kind="warning"
      title={title}
      action={
        <div className="buttons">
          <button type="button" className="button" onClick={onKeep}>
            Keep what I entered
          </button>
          <button type="button" className="button" onClick={onUseSaved}>
            {saved}
          </button>
        </div>
      }
    >
      {differences.length > 0 ? (
        <ul>
          {differences.map(({ label, saved: now, entered }) => (
            <li key={label}>
              {label}: {now} is saved, and you have {entered}
            </li>
          ))}
        </ul>
      ) : (
        <p>What you entered is the same as what is saved now.</p>
      )}
      <p>If you keep your entries, saving replaces the other change with them. You can still edit them first.</p>
    </Notice>
  </InView>
);

/** Shown when a proposal no longer belongs to the group as it is now. */
export const OutdatedProposal = ({ onRecalculate }: { onRecalculate: () => void }) => (
  <InView>
    <Notice
      kind="warning"
      title="This is out of date"
      action={
        <button type="button" className="button primary" onClick={onRecalculate}>
          Recalculate
        </button>
      }
    >
      <p>The plan has changed since this was calculated, so it may no longer help. Nothing was saved.</p>
    </Notice>
  </InView>
);
