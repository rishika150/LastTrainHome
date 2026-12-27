# Frontend

A React application in strict TypeScript, built with Vite. It shows what the backend decides, and does not rank or plan anything itself.

## Run it locally

Start the database and the backend for development, as [backend.md](backend.md) describes. Then, with Node.js 22 or later:

```bash
cd frontend && npm ci && npm run dev
```

Open `http://localhost:5173`. The development server passes `/api` on to the backend, so the browser sees one origin, and cookies and CSRF protection work as they do in production. `API_URL` changes the backend's address.

## Checks

| Command | Purpose |
|---|---|
| `npm run typecheck` and `npm run lint` | Types, hooks and accessibility rules |
| `npm test` | Unit and component tests |
| `npm run build` | The production build, in `dist/` |
| `../scripts/e2e.sh --config benchmarks` | How fast the page answers, reported without limits. See [benchmarks.md](benchmarks.md) |
| `../scripts/e2e.sh` | Browser tests of the production build with the real backend and database |

The browser tests need Docker, and once `npx playwright install chromium`. `BROWSERS=chromium,firefox,webkit` chooses other browsers, which have to be installed in the same way. The script uses ports 5174, 8190, 8191 and 5434 with a database of its own, and removes it afterwards.

## Structure

```text
src/
  api/         Requests, error messages, and the types of the backend's answers
  lib/         Functions without React: times, map layout, explanations, invitation links
  components/  Forms, dialogs, charts, the map and the station picker
  pages/       One file for each screen, and PlanLayout with the state they share
  styles/      Plain CSS. The colours and other shared values are at the top of base.css
e2e/           Browser tests
```

| Address | Screen |
|---|---|
| `/` | Start a plan, or enter an invitation |
| `/join#<group>.<secret>` | Join with an invitation |
| `/plans/<group>` | The people, their times and the settings |
| `/plans/<group>/results` | The best stations, or why there is none |
| `/plans/<group>/results/<station>/<member>` | One person's journey there and back |

## State

`PlanLayout` holds the group and the last calculated plan for the screens below it. React's own state is enough for that, so there is no state library.

- A plan is kept together with the group it was calculated for. When the group's revision moves on, the result stays visible and is marked as out of date.
- Answers can arrive late. An older revision of the group never replaces a newer one, and only the answer to the latest calculation is used.
- The group is read again when someone returns to the tab, after every change, and with the Refresh button. There is no live connection.
- An open dialog stays tied to the revision it began with, even when the group behind it is read again. The backend refuses a change that is based on an old revision, so old entries cannot replace newer ones unnoticed.
- If something else in the group changed, for example another person's times, the same change is sent again with the latest revision. That is safe, because it replaces only what is still as it was.
- If the details being edited changed, the dialog shows what is saved and what was entered. It saves nothing until the person has chosen one.
- A suggestion belongs to the revision it was calculated for. As soon as the group is newer, or while a calculation runs, it cannot be used.
- Creating a plan takes two requests. If the second one fails, trying again continues with the group that was already made.

## Privacy

- The credentials are in `HttpOnly` cookies, so scripts cannot read them.
- The secret in an invitation link is after the `#`, which browsers do not send. The page removes it from the address after joining.
- The host's link is kept in `sessionStorage` until the tab is closed, because the backend stores only its hash.
- `localStorage` holds the IDs, dates and expiry of up to five recent plans. An ID gives no access without the cookie.

## The map

`lib/schematic.ts` draws only the journeys in the result. Seen from the meeting, they form a tree:

1. Follow each journey away from the meeting. Journeys that use the same line between the same stations share a branch.
2. Give each branch that ends its own row.
3. Give a station where branches join a marker on each of their rows, with a dotted line between them. The dotted line means "the same station" and is neither a train nor a walk. The meeting has a target on one of its rows.

On a phone, stations are closer together and long names take two lines.

So lines never cross. The same station can appear twice when two journeys reach the meeting through it on different lines. The positions mean nothing geographically, and the page says so. Screen readers get the same journeys as sentences.

## Dependencies

| Package | Purpose |
|---|---|
| `react`, `react-dom` | The interface |
| `react-router` | Addresses and navigation |
| `lucide-react` | Icons, ISC licence |
| `@fontsource-variable/overpass` | The typeface, served with the application, SIL Open Font License 1.1 |

Vite, TypeScript, ESLint, Vitest, Testing Library, Playwright and axe are used only for development. TypeScript stays at 6.0 because `typescript-eslint` does not support 7, and ESLint at 9 because its accessibility rules do not support 10.

## Known limits

- Others' changes appear after a refresh or on returning to the tab, not immediately.
- Seconds are shown only where they are not zero, so that times and durations always agree.
- If the backend imports a new timetable, a page that is already open names the old one until it is loaded again.
- Playwright's WebKit is close to Safari, but is not Safari. Phones are imitated by their size and touch, not tested as devices.
