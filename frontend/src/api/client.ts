import type { Dataset, Group, InvitationPreview, InvitedGroup, MemberDetails, Plan, Settings, StationRef } from './types';

/** A request that did not succeed. The code is the backend's, or NETWORK or UNAVAILABLE. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly fields: Record<string, string> = {},
    readonly requestId?: string,
  ) {
    super(message);
  }
}

interface Options {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  revision?: number;
  signal?: AbortSignal | undefined;
}

export async function request<T>(path: string, options: Options = {}): Promise<T> {
  const change = (options.method ?? 'GET') !== 'GET';
  let response = await send(path, options, change ? await csrfToken() : undefined);
  if (change && response.status === 403 && (await problem(response.clone())).code === 'CSRF_TOKEN_INVALID') {
    // The cookie was cleared or replaced, for example in another tab. Nothing was changed, so one repeat is safe.
    response = await send(path, options, await csrfToken(true));
  }
  if (!response.ok) {
    throw await problem(response);
  }
  return response.status === 204 ? (undefined as T) : ((await response.json()) as T);
}

async function send(path: string, { method = 'GET', body, revision, signal }: Options, token?: string): Promise<Response> {
  const headers: Record<string, string> = {};
  if (token) headers['X-XSRF-TOKEN'] = token;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (revision !== undefined) headers['If-Match'] = `"${revision}"`;
  try {
    return await fetch(`/api${path}`, {
      method,
      headers,
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
      ...(signal ? { signal } : {}),
    });
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error;
    throw new ApiError(0, 'NETWORK', 'The server could not be reached');
  }
}

/** The backend puts the token in a cookie, and expects its value back in a header. */
async function csrfToken(renew = false): Promise<string> {
  const known = readCookie('XSRF-TOKEN');
  if (known && !renew) return known;
  const response = await send('/csrf', {});
  if (!response.ok) throw await problem(response);
  // Not from the cookie: Firefox can show a page an older one than it sends.
  return ((await response.json()) as { token: string }).token;
}

function readCookie(name: string): string | undefined {
  return document.cookie
    .split('; ')
    .find((cookie) => cookie.startsWith(`${name}=`))
    ?.slice(name.length + 1);
}

async function problem(response: Response): Promise<ApiError> {
  try {
    const body = (await response.json()) as {
      code?: string;
      detail?: string;
      requestId?: string;
      fields?: { field: string; message: string }[];
    };
    if (body.code) {
      // A nested field arrives as "member.name", and forms know it as "name".
      const fields = Object.fromEntries((body.fields ?? []).map(({ field, message }) => [field.split('.').at(-1) ?? field, message]));
      return new ApiError(response.status, body.code, body.detail ?? '', fields, body.requestId);
    }
  } catch {
    // Not from the backend. A proxy answers like this when the backend is not running.
  }
  return new ApiError(response.status, 'UNAVAILABLE', 'The server is not available');
}

const group = (id: string) => `/groups/${encodeURIComponent(id)}`;

export const api = {
  dataset: (signal?: AbortSignal) => request<Dataset>('/dataset', { signal }),
  stations: (signal?: AbortSignal) => request<{ stations: StationRef[] }>('/stations?limit=500', { signal }),
  createGroup: (settings: Settings) =>
    request<InvitedGroup>('/groups', { method: 'POST', body: settings }),
  readGroup: (id: string, signal?: AbortSignal) => request<Group>(group(id), { signal }),
  previewInvitation: (id: string, invitation: string, signal?: AbortSignal) =>
    request<InvitationPreview>(`${group(id)}/invitation/preview`, { method: 'POST', body: { invitation }, signal }),
  join: (id: string, member: MemberDetails, invitation?: string) =>
    request<Group>(`${group(id)}/members`, { method: 'POST', body: invitation ? { invitation, member } : { member } }),
  changeMember: (id: string, memberId: string, revision: number, member: MemberDetails) =>
    request<Group>(`${group(id)}/members/${memberId}`, { method: 'PUT', body: member, revision }),
  removeMember: (id: string, memberId: string, revision: number) =>
    request<undefined>(`${group(id)}/members/${memberId}`, { method: 'DELETE', revision }),
  changeSettings: (id: string, revision: number, settings: Settings) =>
    request<Group>(`${group(id)}/settings`, { method: 'PUT', body: settings, revision }),
  close: (id: string, revision: number) => request<Group>(`${group(id)}/close`, { method: 'POST', revision }),
  replaceInvitation: (id: string) => request<{ invitationUrl: string }>(`${group(id)}/invitation`, { method: 'POST' }),
  plan: (id: string, signal?: AbortSignal) =>
    request<Plan>(`${group(id)}/recommendations`, { method: 'POST', signal }),
};
