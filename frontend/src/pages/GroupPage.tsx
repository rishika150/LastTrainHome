import { ArrowRight, Check, Clock3, Copy, House, Lock, LogOut, Pencil, RefreshCw, Settings2, UserPlus, UserRoundX } from 'lucide-react';
import { type ReactNode, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { api } from '../api/client';
import { messageFor } from '../api/messages';
import type { Member } from '../api/types';
import { AvailabilityChart } from '../components/AvailabilityChart';
import { ConfirmDialog, EditMemberDialog, JoinAsHostDialog, RunningLateDialog, SettingsDialog } from '../components/GroupDialogs';
import { useSubmit } from '../components/MemberForm';
import { Notice } from '../components/Notice';
import { PlanLifetime } from '../components/PlanLifetime';
import { useTimetable } from '../components/Timetable';
import { invitationLinks } from '../lib/invitation';
import { forgetPlan } from '../lib/recentPlans';
import { deadline, duration, formatDate, formatShortDate } from '../lib/time';
import { usePlan } from './PlanLayout';

const MOST_MEMBERS = 8;

type OpenDialog = 'join' | 'settings' | 'close' | 'leave' | { edit: Member } | { late: Member } | { remove: Member };

/**
 * Closing a plan, or removing someone by their ID, means the same whatever else has changed. So it can be
 * repeated with the latest revision, and overwrites nothing.
 */
const REPEATABLE = { about: () => null };

const isAbout = <K extends string>(dialog: OpenDialog | null, kind: K): dialog is Extract<OpenDialog, Record<K, Member>> =>
  typeof dialog === 'object' && dialog !== null && kind in dialog;

export function GroupPage() {
  const { group, calculated, outdated, refresh, change } = usePlan();
  const { stationName } = useTimetable();
  const navigate = useNavigate();
  const [dialog, setDialog] = useState<OpenDialog | null>(null);
  const { busy, error, run } = useSubmit();
  const host = group.you.role === 'HOST';
  const me = group.members.find((member) => member.id === group.you.memberId);
  const enough = group.members.length >= 2;
  const close = () => setDialog(null);

  useEffect(() => {
    document.title = `Plan for ${formatShortDate(group.travelDate)} · Last Train Home`;
  }, [group.travelDate]);

  return (
    <div className="group-page">
      <div className="page-head">
        <div>
          <h1>{formatDate(group.travelDate)}</h1>
          <p className="lead">
            At least {duration(group.minimumMinutes * 60)} together
            {group.bufferMinutes > 0 && `, with ${group.bufferMinutes} min extra for each change`}
          </p>
        </div>
        <div className="page-actions">
          <button type="button" className="button" disabled={busy} onClick={() => run(refresh)}>
            <RefreshCw aria-hidden className={busy ? 'spinning' : undefined} /> Refresh
          </button>
          {host && !group.closed && (
            <button type="button" className="button" onClick={() => setDialog('settings')}>
              <Settings2 aria-hidden /> Meeting settings
            </button>
          )}
        </div>
      </div>

      {error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
      <PlanLifetime travelDate={group.travelDate} expiresAt={group.expiresAt} made />
      {group.closed && (
        <Notice kind="info" title="This plan is closed">
          <p>Nobody can change it any more. You can still look at the meeting and everyone’s journeys.</p>
        </Notice>
      )}

      <div className="group-columns">
        <section aria-labelledby="people-heading" className="people">
          <div className="section-head">
            <h2 id="people-heading">Who is coming</h2>
            <p>
              {group.members.length} of {MOST_MEMBERS}
            </p>
          </div>

          {group.members.length === 0 ? (
            <p className="empty">Nobody has joined yet. Share the invitation, or add yourself.</p>
          ) : (
            <>
              <AvailabilityChart members={group.members} travelDate={group.travelDate} you={group.you.memberId} />
              <ul className="member-list">
                {group.members.map((member) => (
                  <MemberRow
                    key={member.id}
                    member={member}
                    travelDate={group.travelDate}
                    stationName={stationName}
                    you={member.id === me?.id}
                    actions={
                      !group.closed &&
                      (member.id === me?.id ? (
                        <>
                          <button type="button" className="button small" onClick={() => setDialog({ edit: member })}>
                            <Pencil aria-hidden /> Edit
                          </button>
                          <button type="button" className="button small" onClick={() => setDialog({ late: member })}>
                            <Clock3 aria-hidden /> Running late
                          </button>
                          <button type="button" className="button small quiet" onClick={() => setDialog('leave')}>
                            <LogOut aria-hidden /> Leave
                          </button>
                        </>
                      ) : (
                        host && (
                          <button type="button" className="button small quiet" onClick={() => setDialog({ remove: member })}>
                            <UserRoundX aria-hidden /> Remove<span className="visually-hidden"> {member.name}</span>
                          </button>
                        )
                      ))
                    }
                  />
                ))}
              </ul>
            </>
          )}
          {host && !me && !group.closed && group.members.length < MOST_MEMBERS && (
            <button type="button" className="button" onClick={() => setDialog('join')}>
              <UserPlus aria-hidden /> Add yourself
            </button>
          )}
        </section>

        <div className="side">
          <section className="find" aria-labelledby="find-heading">
            <h2 id="find-heading">Where to meet</h2>
            {enough ? (
              <>
                <p>
                  {outdated
                    ? 'The plan has changed since the last result, so it needs to be recalculated.'
                    : calculated
                      ? 'The last result is up to date.'
                      : `We compare every station for the ${group.members.length} of you.`}
                </p>
                <Link to="results" className="button primary wide">
                  {calculated && !outdated ? 'See where to meet' : 'Find where to meet'} <ArrowRight aria-hidden />
                </Link>
              </>
            ) : (
              <p className="waiting" role="status">
                {group.members.length === 1 ? 'One more person has to join' : 'Two people have to join'} before a meeting can be planned.
              </p>
            )}
          </section>
          {host && !group.closed && <InvitationPanel groupId={group.id} full={group.members.length >= MOST_MEMBERS} />}
          <section className="about-plan">
            <p className="hint">
              Everyone here sees these details.
              {!host && ' Only the host can change the meeting settings, invite people or close the plan.'}
            </p>
            {host && !group.closed && (
              <button type="button" className="button small quiet" onClick={() => setDialog('close')}>
                <Lock aria-hidden /> Close plan
              </button>
            )}
          </section>
        </div>
      </div>

      {isAbout(dialog, 'edit') && <EditMemberDialog member={dialog.edit} onClose={close} />}
      {isAbout(dialog, 'late') && <RunningLateDialog member={dialog.late} onClose={close} />}
      {dialog === 'join' && <JoinAsHostDialog onClose={close} />}
      {dialog === 'settings' && <SettingsDialog onClose={close} />}
      {dialog === 'close' && (
        <ConfirmDialog
          title="Close this plan?"
          text="Nobody will be able to join or change anything afterwards, and it cannot be opened again. Everyone can still see the meeting and their journeys."
          confirm="Close plan"
          onConfirm={() => change((current) => api.close(current.id, current.revision), REPEATABLE)}
          onClose={close}
        />
      )}
      {dialog === 'leave' && me && (
        <ConfirmDialog
          title="Leave this plan?"
          text={
            host
              ? 'Your details are deleted. You stay the host, so you can still manage the plan and add yourself again.'
              : 'Your details are deleted, and you can come back only with the invitation link.'
          }
          confirm="Leave plan"
          onConfirm={async () => {
            if (host) {
              await change((current) => api.removeMember(current.id, me.id, current.revision), REPEATABLE);
              return;
            }
            await change(async (current) => {
              await api.removeMember(current.id, me.id, current.revision);
              return current;
            }, REPEATABLE);
            forgetPlan(group.id);
            await navigate('/');
          }}
          onClose={close}
        />
      )}
      {isAbout(dialog, 'remove') && (
        <ConfirmDialog
          title={`Remove ${dialog.remove.name}?`}
          text="Their details are deleted and they lose access. They can join again with the invitation link, unless you make a new one."
          confirm="Remove"
          onConfirm={() => change((current) => api.removeMember(current.id, dialog.remove.id, current.revision), REPEATABLE)}
          onClose={close}
        />
      )}
    </div>
  );
}

interface MemberRowProps {
  member: Member;
  travelDate: string;
  stationName: (id: string) => string;
  you: boolean;
  actions: ReactNode;
}

function MemberRow({ member, travelDate, stationName, you, actions }: MemberRowProps) {
  const sameHome = member.originStationId === member.homeStationId;
  return (
    <li>
      <div>
        <h3>
          {member.name}
          {you && <span className="tag">You</span>}
        </h3>
        <p className="route">
          {stationName(member.originStationId)}
          {sameHome ? ' and back' : <ArrowRight aria-label="and home station" />}
          {!sameHome && stationName(member.homeStationId)}
        </p>
        <p className="limits">
          <span>
            <Clock3 aria-hidden /> from {member.availableFrom}
          </span>
          <span>
            <House aria-hidden /> at home station by {deadline(member, travelDate)}
          </span>
          <span>{member.maxChanges === 0 ? 'direct trains only' : `up to ${member.maxChanges} change${member.maxChanges === 1 ? '' : 's'}`}</span>
        </p>
      </div>
      {actions && <div className="member-actions">{actions}</div>}
    </li>
  );
}

function InvitationPanel({ groupId, full }: { groupId: string; full: boolean }) {
  const [url, setUrl] = useState(() => invitationLinks.read(groupId));
  const [copied, setCopied] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const { busy, error, run } = useSubmit();

  async function renew() {
    const { invitationUrl } = await api.replaceInvitation(groupId);
    invitationLinks.save(groupId, invitationUrl);
    setUrl(invitationUrl);
    setCopied(false);
  }

  return (
    <section className="invite" aria-labelledby="invite-heading">
      <h2 id="invite-heading">Invite others</h2>
      {full && <p>All eight places are taken. The link works again if someone leaves.</p>}
      {error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
      {url ? (
        <>
          <p>Send this link to your group. Anyone who has it can join.</p>
          <div className="copy">
            <input type="text" readOnly aria-label="Invitation link" value={url} onFocus={(event) => event.target.select()} />
            <button
              type="button"
              className="button"
              onClick={() =>
                run(async () => {
                  await navigator.clipboard.writeText(url);
                  setCopied(true);
                })
              }
            >
              {copied ? <Check aria-hidden /> : <Copy aria-hidden />} {copied ? 'Copied' : 'Copy'}
            </button>
          </div>
          <span className="visually-hidden" role="status">
            {copied ? 'Link copied' : ''}
          </span>
          <button type="button" className="link-button" onClick={() => setConfirming(true)}>
            Make a new link
          </button>
        </>
      ) : (
        <>
          <p>For safety the link is shown only in the tab where it was made. You can make a new one, and the old one will stop working.</p>
          <button type="button" className="button" disabled={busy} onClick={() => run(renew)}>
            {busy ? 'Making a link…' : 'Make a new link'}
          </button>
        </>
      )}
      {confirming && (
        <ConfirmDialog
          title="Make a new link?"
          text="The current link will stop working. People who have already joined stay in the plan."
          confirm="Make a new link"
          onConfirm={renew}
          onClose={() => setConfirming(false)}
        />
      )}
    </section>
  );
}
