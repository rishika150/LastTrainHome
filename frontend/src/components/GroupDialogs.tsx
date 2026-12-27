import { useState } from 'react';
import { api } from '../api/client';
import { messageFor } from '../api/messages';
import type { Group, Member, MemberDetails, Settings } from '../api/types';
import { usePlan } from '../pages/PlanLayout';
import { deadlineMinute, startMinute, timeOf } from '../lib/time';
import { Dialog } from './Dialog';
import { fieldErrors, focusFirstError, MemberForm, NEW_MEMBER, useSubmit } from './MemberForm';
import { Notice } from './Notice';
import { SettingsFields, settingsErrors } from './SettingsFields';
import { useTimetable } from './Timetable';

/** Someone else joining or changing their own times does not affect these. */
const detailsIn = (memberId: string) => (group: Group) => group.members.find((member) => member.id === memberId);

const detailsOf = ({ name, originStationId, homeStationId, availableFrom, homeBy, homeByNextDay, maxChanges }: MemberDetails): MemberDetails => ({
  name,
  originStationId,
  homeStationId,
  availableFrom,
  homeBy,
  homeByNextDay,
  maxChanges,
});

interface MemberDialogProps {
  member: Member;
  onClose: () => void;
  /** Details to start with instead of the saved ones, for example from a suggestion. */
  proposed?: Partial<MemberDetails>;
  note?: string;
}

export function EditMemberDialog({ member, proposed, note, onClose }: MemberDialogProps) {
  const { group, change } = usePlan();
  return (
    <Dialog title="Your journey" onClose={onClose}>
      <MemberForm
        initial={{ ...detailsOf(member), ...proposed }}
        travelDate={group.travelDate}
        submitLabel="Save changes"
        intro={note && <Notice kind="info">{note}</Notice>}
        onSubmit={async (details) => {
          await change((current) => api.changeMember(current.id, member.id, current.revision, details), detailsIn(member.id));
          onClose();
        }}
      />
    </Dialog>
  );
}

/** A host can manage a plan without taking part, and add themselves later. */
export function JoinAsHostDialog({ onClose }: { onClose: () => void }) {
  const { group, change } = usePlan();
  return (
    <Dialog title="Add yourself" onClose={onClose}>
      <MemberForm
        initial={NEW_MEMBER}
        travelDate={group.travelDate}
        submitLabel="Join plan"
        onSubmit={async (details) => {
          await change((current) => api.join(current.id, details));
          onClose();
        }}
      />
    </Dialog>
  );
}

const DELAYS = [5, 10, 15, 20, 30, 45, 60];

export function RunningLateDialog({ member, onClose }: { member: Member; onClose: () => void }) {
  const { change } = usePlan();
  const [delay, setDelay] = useState(10);
  const { busy, error, run } = useSubmit();
  const minute = startMinute(member) + delay;
  const possible = minute < 24 * 60 && minute < deadlineMinute(member);

  return (
    <Dialog title="Running late" onClose={onClose}>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          run(async () => {
            await change(
              (current) => api.changeMember(current.id, member.id, current.revision, { ...detailsOf(member), availableFrom: timeOf(minute) }),
              detailsIn(member.id),
            );
            onClose();
          });
        }}
      >
        {error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
        <fieldset className="choices">
          <legend>How late are you?</legend>
          {DELAYS.map((minutes) => (
            <label key={minutes}>
              <input type="radio" name="delay" checked={delay === minutes} onChange={() => setDelay(minutes)} />
              <span>{minutes} min</span>
            </label>
          ))}
        </fieldset>
        <p aria-live="polite">
          {possible ? (
            <>
              You would be available from <strong>{timeOf(minute)}</strong> instead of {member.availableFrom}.
            </>
          ) : (
            'That leaves no time before you must be at your home station. Change your deadline first.'
          )}
        </p>
        <button type="submit" className="button primary" disabled={busy || !possible}>
          {busy ? 'Saving…' : 'Save new time'}
        </button>
      </form>
    </Dialog>
  );
}

export function SettingsDialog({ proposed, note, onClose }: { proposed?: Partial<Settings>; note?: string; onClose: () => void }) {
  const { group, change } = usePlan();
  const { dataset } = useTimetable();
  const [settings, setSettings] = useState<Settings>({
    travelDate: group.travelDate,
    minimumMinutes: group.minimumMinutes,
    bufferMinutes: group.bufferMinutes,
    ...proposed,
  });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const { busy, error, run } = useSubmit();
  return (
    <Dialog title="Meeting settings" onClose={onClose}>
      <form
        noValidate
        onSubmit={(event) => {
          event.preventDefault();
          const found = settingsErrors(settings, dataset);
          setErrors(found);
          if (Object.keys(found).length > 0) focusFirstError(event.currentTarget);
          else {
            run(
              async () => {
                await change((current) => api.changeSettings(current.id, current.revision, settings));
                onClose();
              },
              (problem) => setErrors(fieldErrors(problem)),
            );
          }
        }}
      >
        {note && <Notice kind="info">{note}</Notice>}
        {error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
        <SettingsFields settings={settings} errors={errors} onChange={setSettings} />
        <button type="submit" className="button primary" disabled={busy}>
          {busy ? 'Saving…' : 'Save settings'}
        </button>
      </form>
    </Dialog>
  );
}

interface ConfirmProps {
  title: string;
  text: string;
  confirm: string;
  onConfirm: () => Promise<void>;
  onClose: () => void;
}

export function ConfirmDialog({ title, text, confirm, onConfirm, onClose }: ConfirmProps) {
  const { busy, error, run } = useSubmit();
  return (
    <Dialog title={title} onClose={onClose}>
      {error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
      <p>{text}</p>
      <div className="buttons">
        <button
          type="button"
          className="button danger"
          disabled={busy}
          onClick={() =>
            run(async () => {
              await onConfirm();
              onClose();
            })
          }
        >
          {busy ? 'One moment…' : confirm}
        </button>
        <button type="button" className="button" onClick={onClose}>
          Cancel
        </button>
      </div>
    </Dialog>
  );
}
