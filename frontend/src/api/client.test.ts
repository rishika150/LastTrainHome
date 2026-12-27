import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { api, type ApiError } from './client';

const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status });
const answers: (() => Response | Promise<Response>)[] = [];
const fetched = vi.fn<(url: string, options: RequestInit) => Promise<Response>>(async () => {
  const answer = answers.shift();
  if (!answer) throw new Error('Unexpected request');
  return answer();
});
const headers = (call: number) => fetched.mock.calls[call]?.[1].headers as Record<string, string>;
const failure = (promise: Promise<unknown>) => promise.then(() => null, (error: unknown) => error as ApiError);

beforeEach(() => vi.stubGlobal('fetch', fetched));
afterEach(() => {
  vi.unstubAllGlobals();
  fetched.mockClear();
  answers.length = 0;
  document.cookie = 'XSRF-TOKEN=; max-age=0';
});

/** The backend answers /csrf with the token, and with a cookie that holds it. */
const token = (value: string) => () => {
  document.cookie = `XSRF-TOKEN=${value}`;
  return json(200, { token: value });
};

it('gets a token before the first change, and sends it with the revision', async () => {
  answers.push(token('one'), () => json(200, {}));
  await api.close('g', 7);
  expect(fetched.mock.calls.map(([url]) => url)).toEqual(['/api/csrf', '/api/groups/g/close']);
  expect(headers(1)).toMatchObject({ 'X-XSRF-TOKEN': 'one', 'If-Match': '"7"' });
});

it('repeats a change once with a new token when the old one was refused', async () => {
  document.cookie = 'XSRF-TOKEN=old';
  const refusal = () => json(403, { code: 'CSRF_TOKEN_INVALID' });
  answers.push(refusal, token('new'), refusal);
  expect((await failure(api.close('g', 1)))?.code).toBe('CSRF_TOKEN_INVALID');
  expect(fetched).toHaveBeenCalledTimes(3);
  expect(headers(2)['X-XSRF-TOKEN']).toBe('new');
});

it('uses the token that the backend names, even when the page still sees an older cookie', async () => {
  document.cookie = 'XSRF-TOKEN=stale';
  answers.push(() => json(403, { code: 'CSRF_TOKEN_INVALID' }), () => json(200, { token: 'sent' }), () => json(200, {}));
  await api.close('g', 1);
  expect(headers(2)['X-XSRF-TOKEN']).toBe('sent');
});

it('does not repeat a change that was refused for another reason', async () => {
  document.cookie = 'XSRF-TOKEN=one';
  answers.push(() => json(403, { code: 'HOST_ONLY', detail: 'Only the host can do this' }));
  expect(await failure(api.close('g', 1))).toMatchObject({ code: 'HOST_ONLY', message: 'Only the host can do this' });
  expect(fetched).toHaveBeenCalledTimes(1);
});

it('gives forms the names of the fields that were refused', async () => {
  answers.push(() => json(400, { code: 'INVALID_REQUEST', fields: [{ field: 'member.name', message: 'Too long' }] }));
  expect((await failure(api.dataset()))?.fields).toEqual({ name: 'Too long' });
});

it('tells a lost connection from a backend that is not running', async () => {
  answers.push(
    () => Promise.reject(new TypeError('Failed to fetch')),
    () => new Response('Bad gateway', { status: 502 }),
  );
  expect((await failure(api.dataset()))?.code).toBe('NETWORK');
  expect((await failure(api.dataset()))?.code).toBe('UNAVAILABLE');
});
