import type { Dataset, Settings } from '../api/types';
import { duration, formatDate } from '../lib/time';
import { Field } from './Field';
import { useTimetable } from './Timetable';

const COMMON_LENGTHS = [30, 60, 90, 120];

export function settingsErrors(settings: Settings, dataset: Dataset | null): Record<string, string> {
  const errors: Record<string, string> = {};
  if (!settings.travelDate) errors.travelDate = 'Choose the day you want to meet';
  else if (dataset && (settings.travelDate < dataset.coveredFrom || settings.travelDate > dataset.coveredUntil)) {
    errors.travelDate = `The timetable covers ${formatDate(dataset.coveredFrom)} to ${formatDate(dataset.coveredUntil)}. Choose a day in between`;
  }
  if (!Number.isInteger(settings.minimumMinutes) || settings.minimumMinutes < 1 || settings.minimumMinutes > 720) {
    errors.minimumMinutes = 'Enter a whole number of minutes from 1 to 720';
  }
  return errors;
}

interface Props {
  settings: Settings;
  errors: Record<string, string>;
  onChange: (settings: Settings) => void;
}

/** What the host decides for everyone. */
export function SettingsFields({ settings, errors, onChange }: Props) {
  const { dataset, error } = useTimetable();
  const set = (change: Partial<Settings>) => onChange({ ...settings, ...change });
  const minutes = settings.minimumMinutes;

  return (
    <>
      <div className="settings-row">
        <Field label="Day" error={errors.travelDate} hint={settings.travelDate ? formatDate(settings.travelDate) : !dataset && error === null ? 'Loading the timetable…' : undefined}>
          {(ids) => (
            <input {...ids} type="date" min={dataset?.coveredFrom} max={dataset?.coveredUntil} value={settings.travelDate} onChange={(event) => set({ travelDate: event.target.value })} />
          )}
        </Field>
        <Field
          label="Minimum meeting duration (minutes)"
          error={errors.minimumMinutes}
          hint={minutes > 60 && minutes <= 720 && !COMMON_LENGTHS.includes(minutes) ? duration(minutes * 60) : undefined}
        >
          {(ids) => (
            <input
              {...ids}
              type="number"
              inputMode="numeric"
              min={1}
              max={720}
              value={Number.isNaN(minutes) ? '' : minutes}
              onChange={(event) => set({ minimumMinutes: event.target.valueAsNumber })}
            />
          )}
        </Field>
      </div>
      <div className="quick" role="group" aria-label="Common durations">
        {COMMON_LENGTHS.map((length) => (
          <button key={length} type="button" aria-pressed={minutes === length} onClick={() => set({ minimumMinutes: length })}>
            {duration(length * 60)}
          </button>
        ))}
      </div>
      <details className="more">
        <summary>Extra time for each change</summary>
        <Field label="Minutes added to every change" error={errors.bufferMinutes} hint="It comes on top of the walk between platforms, and applies to everyone.">
          {(ids) => (
            <select {...ids} value={settings.bufferMinutes} onChange={(event) => set({ bufferMinutes: Number(event.target.value) })}>
              {Array.from({ length: 11 }, (_, count) => (
                <option key={count} value={count}>
                  {count === 0 ? 'None' : count}
                </option>
              ))}
            </select>
          )}
        </Field>
      </details>
    </>
  );
}
