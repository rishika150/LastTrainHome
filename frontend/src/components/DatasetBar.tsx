import { useState } from 'react';
import { formatDate } from '../lib/time';
import { Dialog } from './Dialog';
import { useTimetable } from './Timetable';

/** Says on every page which timetable is used, and that a simulation is not for travelling. */
export function DatasetBar() {
  const { dataset, error } = useTimetable();
  const [open, setOpen] = useState(false);
  if (!dataset) {
    // Takes its place from the start, so that the page does not move when the timetable has loaded.
    return error === null ? <div className="dataset-bar">Loading the timetable…</div> : null;
  }

  return (
    <aside className={dataset.simulation ? 'dataset-bar simulation' : 'dataset-bar'} aria-label="Timetable in use">
      <strong>{dataset.label}</strong>
      {dataset.simulation && <span className="purpose">For demonstration only. Do not use for actual travel.</span>}
      <button type="button" className="link-button" onClick={() => setOpen(true)}>
        Details<span className="visually-hidden"> about this timetable</span>
      </button>
      {open && (
        <Dialog title="About this timetable" onClose={() => setOpen(false)}>
          <dl className="facts">
            <dt>Kind</dt>
            <dd>{dataset.simulation ? 'Simulation. It does not describe a live service' : 'Scheduled timetable. It does not show delays'}</dd>
            <dt>Source</dt>
            <dd>{dataset.source}</dd>
            <dt>Covers</dt>
            <dd>
              {formatDate(dataset.coveredFrom)} to {formatDate(dataset.coveredUntil)}
            </dd>
            <dt>Version</dt>
            <dd>
              {dataset.feedVersion && `${dataset.feedVersion}, `}
              <code>{dataset.version}</code>
            </dd>
          </dl>
          <h3>What the times leave out</h3>
          <ul>
            {dataset.assumedWalkingSeconds !== null && (
              <li>
                Where the timetable gives no walking time between two trains, {Math.round(dataset.assumedWalkingSeconds / 60)} minutes are
                assumed. Those walks are marked “assumed”.
              </li>
            )}
            <li>Walking between a station’s entrance and its platforms is not included, so allow extra time for it.</li>
            <li>Every time refers to trains running exactly to the timetable.</li>
          </ul>
        </Dialog>
      )}
    </aside>
  );
}
