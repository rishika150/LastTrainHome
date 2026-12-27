// Groups that are created, joined, planned, changed and planned again, with valid credentials.
// scripts/load-test.sh starts the application and runs this.
import http from 'k6/http';
import { sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const API = `${__ENV.API_URL}/api`;
const SECONDS = Number(__ENV.STAGE_SECONDS || 30);
const LEVELS = (__ENV.LEVELS || '1,2,4,8,16').split(',').map(Number);
const LIMITED = __ENV.LIMITED === 'true';

// The travel dates and buffers decide how much groups have in common. Most people keep the default buffer.
const DATES = ['2027-01-15', '2027-01-16', '2027-01-17', '2027-01-18', '2027-01-19'];
const ACTIONS = ['create', 'join', 'read', 'update', 'plan_first', 'plan_again', 'plan_changed', 'plan_too_long'];
const ANSWERS = ['ok', 'busy', 'rate_limited', 'stale', 'unexpected'];

const duration = new Trend('action_duration', true);
const answers = new Counter('answers');

const scenarios = {};
const thresholds = {};
LEVELS.forEach((users, index) => {
  const name = `users_${users}`;
  scenarios[name] = {
    executor: 'constant-vus',
    vus: users,
    duration: `${SECONDS}s`,
    startTime: `${index * (SECONDS + 3)}s`,
    gracefulStop: '3s',
    tags: { load: name },
  };
  // k6 reports a tagged series only if a threshold mentions it.
  for (const action of ACTIONS) thresholds[`action_duration{load:${name},action:${action}}`] = ['max>=0'];
  for (const answer of ANSWERS) thresholds[`answers{load:${name},answer:${answer}}`] = ['count>=0'];
});

export const options = {
  scenarios,
  thresholds,
  summaryTrendStats: ['count', 'avg', 'med', 'p(95)', 'p(99)', 'max'],
  discardResponseBodies: false,
};

/** The same sequence of choices for the same user in every run. */
let state = __VU * 7919;
function random(limit) {
  state = (state * 1103515245 + 12345) % 2147483648;
  return Math.floor((state / 2147483648) * limit);
}

/** One person's browser: its CSRF token and its credential for one group. */
class Browser {
  constructor() {
    const response = http.get(`${API}/csrf`, { jar: new http.CookieJar() });
    this.token = response.cookies['XSRF-TOKEN'][0].value;
  }

  send(action, method, path, body, revision) {
    const headers = {
      'Content-Type': 'application/json',
      'X-XSRF-TOKEN': this.token,
      Cookie: `XSRF-TOKEN=${this.token}${this.access ? `; group_access=${this.access}` : ''}`,
    };
    if (revision !== undefined) headers['If-Match'] = `"${revision}"`;
    const response = http.request(method, `${API}${path}`, body ? JSON.stringify(body) : null, {
      headers,
      jar: new http.CookieJar(),
      // One name for all groups, or every address would become a series of its own.
      tags: { name: action },
    });
    const cookie = response.cookies.group_access;
    if (cookie) this.access = cookie[0].value;
    const answer = classify(response);
    answers.add(1, { answer });
    if (answer === 'ok') duration.add(response.timings.duration, { action });
    else if (answer === 'unexpected') console.error(`${action}: ${response.status} ${String(response.body).slice(0, 200)}`);
    return answer === 'ok' ? response.json() : null;
  }
}

/** Refusals that protect the application are not failures, and are counted on their own. */
function classify(response) {
  if (response.status >= 200 && response.status < 300) return 'ok';
  let code = '';
  try {
    code = response.json('code');
  } catch {
    return 'unexpected';
  }
  if (response.status === 503 && code === 'PLANNER_BUSY') return 'busy';
  if (response.status === 429) return 'rate_limited';
  if (response.status === 409 && code === 'STALE_REVISION') return 'stale';
  return 'unexpected';
}

const clock = (minutes) => `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`;

function person(index, stations) {
  const origin = stations[random(stations.length)].id;
  return {
    name: `Person ${index}`,
    originStationId: origin,
    homeStationId: random(2) ? origin : stations[random(stations.length)].id,
    availableFrom: clock(17 * 60 + 5 * random(13)),
    homeBy: clock(22 * 60 + 5 * random(19)),
    homeByNextDay: false,
    maxChanges: 2,
  };
}

/** The host creates the group and joins it, and everyone else joins with the invitation. */
function createGroup(size, minimumMinutes, stations) {
  const host = new Browser();
  const created = host.send('create', 'POST', '/groups', {
    travelDate: DATES[random(DATES.length)],
    minimumMinutes,
    bufferMinutes: random(5) ? 2 : 5,
  });
  if (!created) return null;
  const id = created.group.id;
  const invitation = created.invitationUrl.split('#')[1].split('.')[1];
  const members = [];
  for (let index = 0; index < size; index++) {
    const browser = index === 0 ? host : new Browser();
    const details = person(index, stations);
    const joined = browser.send('join', 'POST', `/groups/${id}/members`, index === 0 ? { member: details } : { invitation, member: details });
    if (!joined) return null;
    members.push({ browser, details, id: joined.you.memberId });
  }
  return { id, members };
}

function plan(group, action) {
  const answer = group.members[0].browser.send(action, 'POST', `/groups/${group.id}/recommendations`);
  if (!answer) sleep(0.2); // A person who is asked to wait does not try again at once.
}

function changeSomeone(group) {
  const member = group.members[random(group.members.length)];
  const current = member.browser.send('read', 'GET', `/groups/${group.id}`);
  if (!current) return;
  member.details = { ...member.details, availableFrom: clock(17 * 60 + 5 * random(19)) };
  member.browser.send('update', 'PUT', `/groups/${group.id}/members/${member.id}`, member.details, current.revision);
}

export function setup() {
  return { stations: http.get(`${API}/stations?limit=500`).json('stations') };
}

const groups = [];
let impossible = null;

export default function ({ stations }) {
  if (groups.length < 3) {
    const group = createGroup([2, 4, 8][groups.length], 60, stations);
    if (!group) return sleep(1);
    groups.push(group);
    return plan(group, 'plan_first');
  }
  if (!impossible) {
    // Nobody can meet for twelve hours of an evening, so the backend also looks for changes that would help.
    impossible = createGroup(4, 720, stations);
    return undefined;
  }
  const choice = random(100);
  const position = random(groups.length);
  if (choice < 45) return plan(groups[position], 'plan_again');
  if (choice < 80) {
    changeSomeone(groups[position]);
    return plan(groups[position], 'plan_changed');
  }
  if (choice < 90) {
    changeSomeone(impossible);
    return plan(impossible, 'plan_too_long');
  }
  const replacement = createGroup([2, 4, 8][position], 60, stations);
  if (!replacement) return sleep(1);
  groups[position] = replacement;
  return plan(replacement, 'plan_first');
}

/** Keeps only the figures for each level of load. */
export function handleSummary(data) {
  const levels = LEVELS.map((users) => {
    const of = (metric, tag, value) => data.metrics[`${metric}{load:users_${users},${tag}:${value}}`]?.values ?? {};
    const counts = Object.fromEntries(ANSWERS.map((answer) => [answer, of('answers', 'answer', answer).count ?? 0]));
    const actions = {};
    for (const action of ACTIONS) {
      const values = of('action_duration', 'action', action);
      if (values.count) {
        actions[action] = {
          count: values.count,
          p50: values.med,
          p95: values['p(95)'],
          // With fewer requests this would be close to the slowest one, and would say little.
          p99: values.count >= 300 ? values['p(99)'] : null,
          max: values.max,
        };
      }
    }
    const plans = ACTIONS.filter((action) => action.startsWith('plan')).reduce((sum, action) => sum + (actions[action]?.count ?? 0), 0);
    return { users, seconds: SECONDS, answers: counts, plansPerSecond: plans / SECONDS, requestsPerSecond: counts.ok / SECONDS, actions };
  });
  const lines = levels.map(({ users, plansPerSecond, requestsPerSecond, answers: counts, actions }) => {
    const times = ACTIONS.filter((action) => actions[action]).map(
      (action) => `    ${action.padEnd(14)} n=${String(actions[action].count).padStart(5)}  p50=${actions[action].p50.toFixed(1)}  p95=${actions[action].p95.toFixed(1)}  p99=${actions[action].p99?.toFixed(1) ?? '-'}  max=${actions[action].max.toFixed(1)} ms`,
    );
    return `${users} users: ${plansPerSecond.toFixed(1)} plans/s, ${requestsPerSecond.toFixed(1)} successful requests/s, ${JSON.stringify(counts)}\n${times.join('\n')}`;
  });
  return { stdout: `${lines.join('\n')}\n`, [__ENV.RESULT_FILE]: `${JSON.stringify({ limited: LIMITED, levels }, null, 2)}\n` };
}
