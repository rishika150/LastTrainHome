import { useState } from 'react';
import { api } from '../api/client';
import { messageFor } from '../api/messages';
import type { Group, Member, MemberDetails, Settings } from '../api/types';
import { usePlan } from '../pages/PlanLayout';
import { deadline, deadlineMinute, duration, formatDate, startMinute, timeOf } from '../lib/time';
import { Dialog } from './Dialog';
import { type Difference, EditConflict, InView, OutdatedProposal } from './EditConflict';
import { fieldErrors, focusFirstError, MemberForm, NEW_MEMBER, useSubmit } from './MemberForm';
import { Notice } from './Notice';
import { SettingsFields, settingsErrors } from './SettingsFields';
import { useTimetable } from './Timetable';
import { useEdit } from './useEdit';

const memberIn = (group: Group, memberId: string) => group.members.find((member) => member.id === memberId);

/** The date belongs to someone's times. Someone else joining or changing their own times does not. */
const detailsIn = (memberId: string) => (group: Group) => [memberIn(group, memberId), group.travelDate];

const detailsOf = ({ name, originStationId, homeStationId, availableFrom, homeBy, homeByNextDay, maxChanges }: MemberDetails): MemberDetails => ({
  name,
  originStationId,
  homeStationId,
  availableFrom,
  homeBy,
  homeByNextDay,
  maxChanges,
});

const settingsOf = ({ travelDate, minimumMinutes, bufferMinutes }: Settings): Settings => ({ travelDate, minimumMinutes, bufferMinutes });

/** Compares every entry under the name that its field has. */
function differencesBetween<T>(labels: [string, (values: T) => string][], saved: T, entered: T): Difference[] {
  return labels
    .map(([label, text]) => ({ label, saved: text(saved), entered: text(entered) }))
    .filter((each) => each.saved !== each.entered);
}

/** A change that was calculated for one revision of the group, and is worth nothing for another. */
export interface Proposal<T> {
  values: Partial<T>;
  note: string;
  calculatedFor: Group;
  onRecalculate: () => void;
}

const revisionOf = (group: Group) => group.revision;

const NoLongerThere = () => (
  <InView>
    <Notice kind="warning" title="You are no longer in this plan">
      <p>You left it somewhere else, so this cannot be saved here.</p>
    </Notice>
  </InView>
);

interface MemberDialogProps {
  member: Member;
  onClose: () => void;
  proposal?: Proposal<MemberDetails>;
}

export function EditMemberDialog({ member, proposal, onClose }: MemberDialogProps) {
  const { group } = usePlan();
  const { stationName } = useTimetable();
  const { conflict, save, acceptLatest } = useEdit(proposal ? revisionOf : detailsIn(member.id), proposal?.calculatedFor);
  const [initial, setInitial] = useState<{ version: number; details: MemberDetails }>({ version: 0, details: { ...detailsOf(member), ...proposal?.values } });
  const latest = memberIn(group, member.id);

  function decide(entered: MemberDetails) {
    if (!latest) return <NoLongerThere />;
    if (proposal) return <OutdatedProposal onRecalculate={proposal.onRecalculate} />;
    const labels: [string, (values: MemberDetails) => string][] = [
      ['Your name', (values) => values.name],
      ['Starting station', (values) => stationName(values.originStationId)],
      ['Home station', (values) => stationName(values.homeStationId)],
      ['Available from', (values) => values.availableFrom],
      ['At home station by', (values) => deadline(values, group.travelDate)],
      ['Maximum changes', (values) => String(values.maxChanges)],
    ];
    return (
      <EditConflict
        title="Your details were changed while you were editing"
        differences={differencesBetween(labels, latest, entered)}
        saved="Use the saved details"
        onKeep={acceptLatest}
        onUseSaved={() => {
          setInitial({ version: initial.version + 1, details: detailsOf(latest) });
          acceptLatest();
        }}
      />
    );
  }

  return (
    <Dialog title="Your journey" onClose={onClose}>
      <MemberForm
        key={initial.version}
        initial={initial.details}
        travelDate={group.travelDate}
        submitLabel="Save changes"
        intro={proposal && !conflict && <Notice kind="info">{proposal.note}</Notice>}
        conflict={conflict ? decide : undefined}
        onSubmit={async (details) => {
          await save((current) => api.changeMember(current.id, member.id, current.revision, details));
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

export function RunningLateDialog({ member: opened, onClose }: { member: Member; onClose: () => void }) {
  const { group } = usePlan();
  const { basis, conflict, save, acceptLatest } = useEdit(detailsIn(opened.id));
  const [delay, setDelay] = useState(10);
  const { busy, error, run } = useSubmit();
  const member = memberIn(basis, opened.id) ?? opened;
  const latest = memberIn(group, opened.id);
  const minute = startMinute(member) + delay;
  const possible = minute < 24 * 60 && minute < deadlineMinute(member);

  return (
    <Dialog title="Running late" onClose={onClose}>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          run(async () => {
            await save((current) => api.changeMember(current.id, member.id, current.revision, { ...detailsOf(member), availableFrom: timeOf(minute) }));
            onClose();
          });
        }}
      >
        {conflict && !busy ? (
          latest ? (
            <InView>
              <Notice
                kind="warning"
                title="Your details were changed meanwhile"
                action={
                  <button type="button" className="button" onClick={acceptLatest}>
                    Continue with the saved times
                  </button>
                }
              >
                <p>
                  On {formatDate(group.travelDate)} you are now available from {latest.availableFrom}, and at your home station by{' '}
                  {deadline(latest, group.travelDate)}.
                </p>
              </Notice>
            </InView>
          ) : (
            <NoLongerThere />
          )
        ) : (
          error !== null && <Notice kind="error">{messageFor(error)}</Notice>
        )}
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
        <button type="submit" className="button primary" disabled={busy || conflict || !possible}>
          {busy ? 'Saving…' : 'Save new time'}
        </button>
      </form>
    </Dialog>
  );
}

const SETTING_LABELS: [string, (values: Settings) => string][] = [
  ['Day', (values) => (values.travelDate ? formatDate(values.travelDate) : 'no day')],
  ['Minimum meeting duration', (values) => duration(values.minimumMinutes * 60)],
  ['Extra time for each change', (values) => duration(values.bufferMinutes * 60)],
];

export function SettingsDialog({ proposal, onClose }: { proposal?: Proposal<Settings>; onClose: () => void }) {
  const { group } = usePlan();
  const { dataset } = useTimetable();
  const { conflict, save, acceptLatest } = useEdit(proposal ? revisionOf : settingsOf, proposal?.calculatedFor);
  const [settings, setSettings] = useState<Settings>({ ...settingsOf(group), ...proposal?.values });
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
                await save((current) => api.changeSettings(current.id, current.revision, settings));
                onClose();
              },
              (problem) => setErrors(fieldErrors(problem)),
            );
          }
        }}
      >
        {proposal && !conflict && <Notice kind="info">{proposal.note}</Notice>}
        {conflict && !busy ? (
          proposal ? (
            <OutdatedProposal onRecalculate={proposal.onRecalculate} />
          ) : (
            <EditConflict
              title="The settings were changed while you were editing"
              differences={differencesBetween(SETTING_LABELS, group, settings)}
              saved="Use the saved settings"
              onKeep={acceptLatest}
              onUseSaved={() => {
                setSettings(settingsOf(group));
                setErrors({});
                acceptLatest();
              }}
            />
          )
        ) : (
          error !== null && <Notice kind="error">{messageFor(error)}</Notice>
        )}
        <SettingsFields settings={settings} errors={errors} onChange={setSettings} />
        <button type="submit" className="button primary" disabled={busy || conflict}>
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
