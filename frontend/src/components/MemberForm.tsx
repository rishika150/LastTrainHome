import { type ReactNode, useState } from 'react';
import { ApiError } from '../api/client';
import { messageFor } from '../api/messages';
import type { MemberDetails } from '../api/types';
import { addDays, deadlineMinute, duration, formatShortDate, minutesOf, startMinute } from '../lib/time';
import { Field } from './Field';
import { Notice } from './Notice';
import { StationPicker } from './StationPicker';
import { useTimetable } from './Timetable';

export const NEW_MEMBER: MemberDetails = {
  name: '',
  originStationId: '',
  homeStationId: '',
  availableFrom: '18:00',
  homeBy: '23:00',
  homeByNextDay: false,
  maxChanges: 2,
};

/** Checks what can be known here. The backend checks everything again. */
export function memberErrors(member: MemberDetails): Record<string, string> {
  const errors: Record<string, string> = {};
  if (!member.name.trim()) errors.name = 'Enter a name that the others will recognise';
  if (!member.originStationId) errors.originStationId = 'Choose your starting station';
  if (!member.homeStationId) errors.homeStationId = 'Choose your home station';
  if (!member.availableFrom) errors.availableFrom = 'Enter the time you are available from';
  if (!member.homeBy) errors.homeBy = 'Enter the latest time to reach your home station';
  else if (deadlineMinute(member) <= startMinute(member)) {
    errors.homeBy = 'This is before you are available. If you mean the next morning, tick “The next day”';
  } else if (deadlineMinute(member) - startMinute(member) > 24 * 60) {
    errors.homeBy = 'This must be within 24 hours of being available';
  }
  return errors;
}

/** What a request said about the fields, or nothing if its problem is not about a field. */
export const fieldErrors = (error: unknown) => (error instanceof ApiError ? error.fields : {});

interface FieldsProps {
  member: MemberDetails;
  travelDate: string;
  errors: Record<string, string>;
  onChange: (member: MemberDetails) => void;
}

/** One person's journey needs. The less common ones are folded away. */
export function MemberFields({ member, travelDate, errors, onChange }: FieldsProps) {
  const { stations } = useTimetable();
  const [homeElsewhere, setHomeElsewhere] = useState(member.homeStationId !== member.originStationId);
  const set = (change: Partial<MemberDetails>) => onChange({ ...member, ...change });
  const window = deadlineMinute(member) - startMinute(member);

  return (
    <>
      <div className="field-row stack">
        <Field label="Your name" hint="A nickname others will recognise" error={errors.name}>
          {(ids) => (
            <input {...ids} type="text" maxLength={40} autoComplete="nickname" value={member.name} onChange={(event) => set({ name: event.target.value })} />
          )}
        </Field>
        <StationPicker
          label="Starting station"
          stations={stations}
          value={member.originStationId}
          error={errors.originStationId}
          onChange={(id) => set(homeElsewhere ? { originStationId: id } : { originStationId: id, homeStationId: id })}
        />
      </div>
      <label className="check">
        <input
          type="checkbox"
          checked={homeElsewhere}
          onChange={(event) => {
            setHomeElsewhere(event.target.checked);
            set({ homeStationId: event.target.checked ? '' : member.originStationId });
          }}
        />
        My home station is different
      </label>
      {homeElsewhere && (
        <StationPicker label="Home station" stations={stations} value={member.homeStationId} error={errors.homeStationId} onChange={(id) => set({ homeStationId: id })} />
      )}

      <div className="field-row">
        <Field label="Available from" error={errors.availableFrom}>
          {(ids) => <input {...ids} type="time" value={member.availableFrom} onChange={(event) => set({ availableFrom: event.target.value })} />}
        </Field>
        <Field label="At home station by" error={errors.homeBy} hint="Allow extra time to your door">
          {(ids) => (
            <input
              {...ids}
              type="time"
              value={member.homeBy}
              onChange={(event) => {
                const homeBy = event.target.value;
                // A time such as 00:30 can only mean the next morning. The date below the field shows what was understood.
                const nextDay = homeBy && member.availableFrom ? minutesOf(homeBy) <= minutesOf(member.availableFrom) : member.homeByNextDay;
                set({ homeBy, homeByNextDay: nextDay });
              }}
            />
          )}
        </Field>
      </div>
      <div className="next-day">
        <label className="check">
          <input type="checkbox" checked={member.homeByNextDay} onChange={(event) => set({ homeByNextDay: event.target.checked })} />
          The next day{travelDate && `, ${formatShortDate(addDays(travelDate, 1))}`}
        </label>
        {window > 0 && window <= 24 * 60 && (
          <p className="hint" aria-live="polite">
            {duration(window * 60)} including travel
          </p>
        )}
      </div>
      <details className="more">
        <summary>Limit on changes</summary>
        <fieldset className="choices">
          <legend>Maximum changes in each direction</legend>
          {[0, 1, 2, 3].map((count) => (
            <label key={count}>
              <input type="radio" name="maxChanges" value={count} checked={member.maxChanges === count} onChange={() => set({ maxChanges: count })} />
              <span>{count === 0 ? 'None' : count}</span>
            </label>
          ))}
        </fieldset>
      </details>
    </>
  );
}

interface FormProps {
  initial: MemberDetails;
  travelDate: string;
  submitLabel: string;
  onSubmit: (member: MemberDetails) => Promise<void>;
  intro?: ReactNode;
  /** What has to be decided before this can be saved, given what was entered so far. */
  conflict?: ((entered: MemberDetails) => ReactNode) | undefined;
}

/** Keeps what the person entered when saving fails, so they can correct it or try again. */
export function MemberForm({ initial, travelDate, submitLabel, onSubmit, intro, conflict }: FormProps) {
  const [member, setMember] = useState(initial);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const { busy, error, run } = useSubmit();

  return (
    <form
      noValidate
      onSubmit={(event) => {
        event.preventDefault();
        if (conflict) return;
        const found = memberErrors(member);
        setErrors(found);
        if (Object.keys(found).length > 0) focusFirstError(event.currentTarget);
        else run(() => onSubmit(member), (problem) => setErrors(fieldErrors(problem)));
      }}
    >
      {intro}
      {conflict && !busy ? conflict(member) : error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
      <MemberFields member={member} travelDate={travelDate} errors={errors} onChange={setMember} />
      <button type="submit" className="button primary" disabled={busy || conflict !== undefined}>
        {busy ? 'Saving…' : submitLabel}
      </button>
    </form>
  );
}

/** Runs one submission at a time, so a second click cannot send the same thing twice. */
export function useSubmit() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);

  function run(action: () => Promise<void>, onError?: (error: unknown) => void) {
    if (busy) return;
    setBusy(true);
    setError(null);
    action()
      .catch((problem: unknown) => {
        setError(problem);
        onError?.(problem);
      })
      .finally(() => setBusy(false));
  }
  return { busy, error, run };
}

export function focusFirstError(form: HTMLFormElement) {
  // The errors appear with the next render.
  requestAnimationFrame(() => form.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus());
}
