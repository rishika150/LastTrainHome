import { ApiError } from './client';

/** What to tell a person, and what they can do about it. Codes that are not listed use the backend's own sentence. */
const MESSAGES: Record<string, string> = {
  NETWORK: 'We could not reach the server. Check your connection and try again. Nothing you entered is lost.',
  UNAVAILABLE: 'The service is not available right now. Try again in a minute. Nothing you entered is lost.',
  TIMETABLE_UNAVAILABLE: 'The timetable is not available right now, so nothing can be planned. Try again in a few minutes.',
  STALE_REVISION: 'Someone changed this plan while you were editing. The latest version is loaded now. Check your entries and save again.',
  GROUP_FULL: 'This plan already has eight people, which is the most it can hold.',
  NAME_TAKEN: 'Someone in this plan already uses that name. Choose another so people can tell you apart.',
  CSRF_TOKEN_INVALID: 'Your browser did not send what we need to accept a change. Allow cookies for this site, reload the page and try again.',
  INVITATION_INVALID: 'This invitation does not work any more. Ask the host for a new link.',
  INVALID_REQUEST: 'Some entries need attention. They are marked below.',
};

export function messageFor(error: unknown): string {
  if (error instanceof ApiError) {
    return MESSAGES[error.code] ?? (error.message ? `${error.message.replace(/\.$/, '')}.` : 'Something went wrong.');
  }
  return 'Something went wrong on this page. Reload it and try again.';
}
