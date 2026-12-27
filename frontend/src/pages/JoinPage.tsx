import { Users } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router';
import { api, ApiError } from '../api/client';
import { messageFor } from '../api/messages';
import type { InvitationPreview } from '../api/types';
import { MemberForm, NEW_MEMBER } from '../components/MemberForm';
import { PlanLifetime } from '../components/PlanLifetime';
import { parseInvitation } from '../lib/invitation';
import { recentPlans, rememberPlan } from '../lib/recentPlans';
import { duration, formatDate } from '../lib/time';
import { MessagePage, NotFoundPage } from './MessagePages';

export function JoinPage() {
  const invitation = parseInvitation(useLocation().hash);
  if (!invitation) return <NotFoundPage />;
  return <Invitation key={invitation.secret} {...invitation} />;
}

function Invitation({ groupId, secret }: { groupId: string; secret: string }) {
  const navigate = useNavigate();
  const [preview, setPreview] = useState<InvitationPreview | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);
  const [known] = useState(() => recentPlans().some((plan) => plan.id === groupId));
  const [standing, setStanding] = useState<'checking' | 'member' | 'visitor'>(known ? 'checking' : 'visitor');

  useEffect(() => {
    document.title = 'Join a plan · Last Train Home';
    const abort = new AbortController();
    async function load() {
      if (known) {
        // Someone who opens the link again is taken to the plan, unless they have left it.
        const group = await api.readGroup(groupId, abort.signal).catch(() => null);
        if (abort.signal.aborted) return;
        setStanding(group ? 'member' : 'visitor');
        if (group) return;
      }
      setPreview(await api.previewInvitation(groupId, secret, abort.signal));
      setError(null);
    }
    load().catch((problem: unknown) => {
      if (!abort.signal.aborted) setError(problem);
    });
    return () => abort.abort();
  }, [groupId, secret, known, attempt]);

  if (standing === 'member') return <Navigate to={`/plans/${groupId}`} replace />;
  if (error !== null) return <InvitationProblem error={error} onRetry={() => setAttempt((count) => count + 1)} />;
  if (!preview) return <p className="loading" role="status">Opening the invitation…</p>;
  if (preview.placesLeft === 0) return <FullPage />;

  return (
    <div className="narrow">
      <h1>Join this plan</h1>
      <p className="lead">
        Meeting on <strong>{formatDate(preview.travelDate)}</strong> for at least <strong>{duration(preview.minimumMinutes * 60)}</strong>.
      </p>
      <p className="visibility">
        <Users aria-hidden />
        <span>{preview.visibility}.</span>
      </p>
      <PlanLifetime travelDate={preview.travelDate} expiresAt={preview.expiresAt} made />
      <MemberForm
        initial={NEW_MEMBER}
        travelDate={preview.travelDate}
        submitLabel="Join plan"
        onSubmit={async (details) => {
          rememberPlan(await api.join(groupId, details, secret));
          // Replacing the address removes the secret from the browser's history.
          await navigate(`/plans/${groupId}`, { replace: true });
        }}
      />
    </div>
  );
}

const FullPage = () => (
  <MessagePage title="This plan is full">
    <p>Eight people have joined, which is the most a plan can hold. If someone leaves, this link will work again.</p>
  </MessagePage>
);

function InvitationProblem({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  switch (error instanceof ApiError ? error.code : '') {
    case 'INVITATION_INVALID':
      return (
        <MessagePage title="This invitation does not work any more">
          <p>The host may have made a new link, or the plan has ended. Ask the host for the latest link.</p>
        </MessagePage>
      );
    case 'GROUP_EXPIRED':
      return (
        <MessagePage title="This plan has ended">
          <p>Plans are deleted after 48 hours. You can start a new one and invite the others.</p>
        </MessagePage>
      );
    case 'GROUP_CLOSED':
      return (
        <MessagePage title="This plan is closed">
          <p>The host has closed it, so nobody else can join.</p>
        </MessagePage>
      );
    default:
      return (
        <MessagePage title="The invitation could not be opened" action={<button type="button" className="button primary" onClick={onRetry}>Try again</button>}>
          <p>{messageFor(error)}</p>
        </MessagePage>
      );
  }
}
