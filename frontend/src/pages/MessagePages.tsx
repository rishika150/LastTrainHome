import { type ReactNode, useEffect } from 'react';
import { Link } from 'react-router';
import { ApiError } from '../api/client';
import { messageFor } from '../api/messages';

interface Props {
  title: string;
  children: ReactNode;
  action?: ReactNode;
}

/** A page that has only something to say, with a way to go on. */
export function MessagePage({ title, children, action }: Props) {
  useEffect(() => {
    document.title = `${title} · Last Train Home`;
  }, [title]);
  return (
    <div className="message-page">
      <svg viewBox="0 0 120 24" aria-hidden width="120" height="24">
        <path d="M4 12h112" stroke="currentColor" strokeWidth="5" strokeLinecap="round" />
        <circle cx="60" cy="12" r="8" fill="var(--paper)" stroke="currentColor" strokeWidth="4" />
      </svg>
      <h1>{title}</h1>
      {children}
      {action ?? (
        <Link to="/" className="button primary">
          Start a new plan
        </Link>
      )}
    </div>
  );
}

export const NotFoundPage = () => (
  <MessagePage title="There is no page here">
    <p>The address may be incomplete. If you followed an invitation, ask for the whole link.</p>
  </MessagePage>
);

export const UnexpectedErrorPage = () => (
  <main>
    <MessagePage title="Something went wrong" action={<a className="button primary" href="/">Go to the start</a>}>
      <p>This page could not be shown. Your plan is safe, and loading it again usually helps.</p>
    </MessagePage>
  </main>
);

/** Problems that end the use of a plan get their own explanation. Others can be tried again. */
export function PlanProblem({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  const code = error instanceof ApiError ? error.code : '';
  if (code === 'GROUP_EXPIRED') {
    return (
      <MessagePage title="This plan has ended">
        <p>Plans are deleted 48 hours after they are made, with everything people entered.</p>
      </MessagePage>
    );
  }
  if (code === 'NO_ACCESS' || code === 'BAD_REQUEST') {
    return (
      <MessagePage title="You are not in this plan">
        <p>
          Either you have not joined it in this browser, the host has removed you, or the plan has ended. To join, open the invitation link
          that you were sent.
        </p>
      </MessagePage>
    );
  }
  return (
    <MessagePage
      title="The plan could not be loaded"
      action={
        <button type="button" className="button primary" onClick={onRetry}>
          Try again
        </button>
      }
    >
      <p>{messageFor(error)}</p>
      {error instanceof ApiError && error.requestId && <p className="hint">Reference: {error.requestId}</p>}
    </MessagePage>
  );
}
