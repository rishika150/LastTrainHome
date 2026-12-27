import { ArrowRight, Link2 } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { api } from '../api/client';
import { messageFor } from '../api/messages';
import type { Group, MemberDetails, Settings } from '../api/types';
import { ExampleEvening } from '../components/ExampleEvening';
import { Field } from '../components/Field';
import { fieldErrors, focusFirstError, memberErrors, MemberFields, NEW_MEMBER, useSubmit } from '../components/MemberForm';
import { Notice } from '../components/Notice';
import { PlanLifetime } from '../components/PlanLifetime';
import { SettingsFields, settingsErrors } from '../components/SettingsFields';
import { useTimetable } from '../components/Timetable';
import { invitationLinks, parseInvitation } from '../lib/invitation';
import { recentPlans, rememberPlan } from '../lib/recentPlans';
import { formatShortDate } from '../lib/time';

/** The backend deletes a plan 48 hours after it was made. */
const PLAN_LIFETIME = 48 * 60 * 60 * 1000;

/** Today in Delhi, or the nearest day that the timetable covers. */
function firstDate(from: string, until: string): string {
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
  return today < from ? from : today > until ? until : today;
}

export function StartPage() {
  const [mode, setMode] = useState<'create' | 'join'>('create');
  const [plans] = useState(() => recentPlans());
  const { error, retry } = useTimetable();
  useEffect(() => {
    document.title = 'Last Train Home';
  }, []);

  return (
    <div className="start">
      <div className="start-intro">
        <h1>Where can everyone meet?</h1>
        <p className="lead">
          Find the metro station that gives your group the most time together, with a train back to every home station.
        </p>
        <ExampleEvening />
        <ol className="how">
          <li>
            <strong>Create a plan</strong> with the day and your own journey.
          </li>
          <li>
            <strong>Send the invitation link.</strong> Everyone enters their own stations and times.
          </li>
          <li>
            <strong>Compare the top meeting locations</strong> and see your trains there and back.
          </li>
        </ol>
      </div>

      <div className="start-form">
        {error !== null && (
          <Notice kind="error" action={<button type="button" className="button" onClick={retry}>Try again</button>}>
            {messageFor(error)}
          </Notice>
        )}
        {plans.length > 0 && (
          <nav className="recent" aria-label="Plans opened in this browser">
            <h2>Your plans</h2>
            <ul>
              {plans.map((plan) => (
                <li key={plan.id}>
                  <Link to={`/plans/${plan.id}`}>
                    Plan for {formatShortDate(plan.travelDate)} <ArrowRight aria-hidden />
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
        )}
        <div className="switch" role="group" aria-label="What do you want to do?">
          <button type="button" aria-pressed={mode === 'create'} onClick={() => setMode('create')}>
            Start a plan
          </button>
          <button type="button" aria-pressed={mode === 'join'} onClick={() => setMode('join')}>
            I have an invitation
          </button>
        </div>
        {mode === 'create' ? <CreateForm /> : <InvitationForm />}
      </div>
    </div>
  );
}

function CreateForm() {
  const navigate = useNavigate();
  const { dataset } = useTimetable();
  const [chosen, setChosen] = useState<Partial<Settings>>({});
  const [member, setMember] = useState<MemberDetails>(NEW_MEMBER);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const { busy, error, run } = useSubmit();
  const [expiresAt] = useState(() => Date.now() + PLAN_LIFETIME);
  /** Creating and joining are two requests. If only the second fails, trying again must not make another plan. */
  const created = useRef<Group | null>(null);

  const settings: Settings = {
    travelDate: dataset ? firstDate(dataset.coveredFrom, dataset.coveredUntil) : '',
    minimumMinutes: 60,
    bufferMinutes: 2,
    ...chosen,
  };

  async function submit() {
    if (!created.current) {
      const { group, invitationUrl } = await api.createGroup(settings);
      created.current = group;
      invitationLinks.save(group.id, invitationUrl);
      rememberPlan(group);
    } else if (JSON.stringify(settings) !== JSON.stringify(settingsOf(created.current))) {
      created.current = await api.changeSettings(created.current.id, created.current.revision, settings);
    }
    await api.join(created.current.id, member);
    await navigate(`/plans/${created.current.id}`);
  }

  return (
    <form
      noValidate
      onSubmit={(event) => {
        event.preventDefault();
        const found = { ...settingsErrors(settings, dataset), ...memberErrors(member) };
        setErrors(found);
        if (Object.keys(found).length > 0) focusFirstError(event.currentTarget);
        else run(submit, (problem) => setErrors(fieldErrors(problem)));
      }}
    >
      {error !== null && <Notice kind="error">{messageFor(error)}</Notice>}
      <section aria-labelledby="meeting-heading">
        <h2 id="meeting-heading">The meeting</h2>
        <SettingsFields settings={settings} errors={errors} onChange={setChosen} />
      </section>
      <section aria-labelledby="you-heading">
        <h2 id="you-heading">Your journey</h2>
        <MemberFields member={member} travelDate={settings.travelDate} errors={errors} onChange={setMember} />
      </section>
      <PlanLifetime travelDate={settings.travelDate} expiresAt={expiresAt} />
      <button type="submit" className="button primary wide" disabled={busy || !dataset}>
        {busy ? 'Creating your plan…' : 'Create plan and invite others'}
      </button>
    </form>
  );
}

const settingsOf = ({ travelDate, minimumMinutes, bufferMinutes }: Settings): Settings => ({ travelDate, minimumMinutes, bufferMinutes });

function InvitationForm() {
  const navigate = useNavigate();
  const [text, setText] = useState('');
  const [error, setError] = useState<string>();
  return (
    <form
      noValidate
      onSubmit={(event) => {
        event.preventDefault();
        const invitation = parseInvitation(text);
        if (invitation) void navigate(`/join#${invitation.groupId}.${invitation.secret}`);
        else {
          setError('This is not a complete invitation link. Copy all of it, including the part after the # sign');
          focusFirstError(event.currentTarget);
        }
      }}
    >
      <section>
        <h2>Join a plan</h2>
        <Field label="Invitation link" hint="The host can copy it from the plan’s page." error={error}>
          {(ids) => <input {...ids} type="text" inputMode="url" autoComplete="off" spellCheck={false} value={text} onChange={(event) => setText(event.target.value)} />}
        </Field>
      </section>
      <button type="submit" className="button primary wide">
        <Link2 aria-hidden /> Open invitation
      </button>
    </form>
  );
}
