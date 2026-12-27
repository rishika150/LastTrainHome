# Last Train Home

Three friends want to spend an evening together. One comes from college and sleeps somewhere else, one has to be back early, and nobody wants to miss the last train. **Which metro station gives them the most time together, with a train back to every home station?**

Last Train Home answers that from a timetable. Each person enters where they start and when they must be at their home station. The application compares every station, shows the best three, and gives everyone their trains there and back.

![The best three stations for three people, with a chart of the evening](docs/screenshots/03-recommendations.png)

> The trains are a simulation. The network in this repository is invented, and no real timetable is included. [Why](docs/data-status.md)

## What makes it interesting

- **The last train is a search backwards in time.** One search from a person's deadline finds the latest departure from every station at once.
- **A station is not a point.** Changing trains depends on the platforms, the walk between them and a buffer. Reaching a station earlier can be worse if it takes one change too many.
- **The best place is not always fair.** When two stations allow equally long meetings, the one that costs the worst-off person least wins.
- **"No" is explained.** If nothing works, the application says by how much it fails and which small change by one person would help.
- **A wrong answer looks convincing.** So the engine is compared with programs that try every journey, on more than a thousand random networks.

## An example

On any working day in the fictional network:

| | Starts at | Home | At home station by |
|---|---|---|---|
| Asha | Canal Road, 18:15 | Cargo Road | 23:15 |
| Bilal | Eastgate, 18:00 | Eastgate | 23:15 |
| Chitra | University, 18:30 | University | 00:30 the next day |

- **Meet at Lotus Court from 18:44 to 22:44:30.** Museum allows exactly as long, 4 h 30 s. But there one person would need 1 h 6 min 30 s of their evening for travel and waiting, instead of 1 h 4 min 30 s, so Lotus Court is fairer.
- **Asha's connection home has to work.** If it is missed, no later train is in time. Bilal's next train would still reach Eastgate at 23:14:30.
- **Bilal is 30 minutes late.** Now Museum is best, with 3 h 47 min 30 s.
- **They would like four hours.** That is 12 min 30 s too much. If Asha can reach Cargo Road ten minutes later, they get 4 h 4 min 30 s at Central Library.

![The routes of all three to the meeting](docs/screenshots/11-transit-schematic.png)

[docs/demo.md](docs/demo.md) has the steps to see this yourself. A browser test follows the same steps against the real backend.

| Planning together | One person's journey | On a phone |
|---|---|---|
| ![The group and when each person is out](docs/screenshots/02-group-planning.png) | ![A journey home with a change and what happens if it is missed](docs/screenshots/04-itinerary.png) | ![The result on a phone](docs/screenshots/07-mobile-results.png) |

<details>
<summary>More screens</summary>

| Starting a plan | When there is no time for four hours |
|---|---|
| ![The start page with an example evening](docs/screenshots/01-home.png) | ![The missing time and two checked suggestions](docs/screenshots/05-infeasible-plan.png) |

| Start | Group | Journey | Suggestions |
|---|---|---|---|
| ![The start page on a phone](docs/screenshots/06-mobile-home.png) | ![The group on a phone](docs/screenshots/09-mobile-group-planning.png) | ![A journey on a phone](docs/screenshots/08-mobile-itinerary.png) | ![Suggested changes on a phone](docs/screenshots/10-mobile-infeasible-plan.png) |

</details>

## Start it

You need Docker. From the project folder, once:

```bash
echo "DATABASE_PASSWORD=$(openssl rand -hex 16)" > .env
```

```bash
docker compose up --build --detach --wait
```

On Windows, run these in Git Bash or WSL, or write any long password into `.env` yourself.

Open **http://localhost:8095**. `docker compose down` stops everything and keeps the data.

## How it works

```mermaid
flowchart TB
  browser[Browser<br>React] -->|/api| web[nginx]
  web --> api
  subgraph backend [Spring Boot]
    zip[GTFS archive] -->|import and checks| timetable[Timetable<br>in memory]
    timetable --> router[Router<br>Dijkstra]
    api[API and access rules] --> planner[Planner]
    planner --> cache[Graphs and searches<br>Caffeine]
    cache --> router
  end
  api --> db[(PostgreSQL<br>groups and access)]
```

A request to plan reads the group from the database in a short transaction, then calculates without holding a connection or a lock. Before answering, it checks that the group is still the same. If not, the page is told to load the new version.

1. **Timetable as a graph.** Every departure and arrival is a vertex with a fixed time. Edges stand for riding, staying on board, waiting and changing trains, including the walk between platforms.
2. **Two searches for each person.** Dijkstra's algorithm runs forwards from when they can leave and backwards from when they must be at their home station. Together the searches give the earliest arrival at, and the latest departure from, every station.
3. **Compare the stations.** The group can meet from the last arrival until the first departure. The longest meeting wins. If two are equally long, the one where the worst-off person reserves less of their evening for travel and waiting wins, then the one with the fewest changes.
4. **If nothing works,** the planner tries moving one person's times by up to 30 minutes, and suggests only what it has calculated again.

The routing and planning code is plain Java that knows nothing about the web or the database. [Routing](docs/routing.md) and [planning](docs/planning.md) explain the algorithms, and [Park and Lake](docs/park-lake-dry-run.md) works through an example by hand.

## Decisions

| Decision | Reason |
|---|---|
| Search backwards from the home station | One search gives the latest departure from every station. Otherwise each station would need its own |
| Keep the fewest boardings for each event, not for each station | Reaching a station later but with fewer changes can be the only way to stay within someone's limit |
| Give each imported timetable its own cache | Replacing the timetable replaces both in one step, so nothing old can be reused |
| Lock the group for every change, and number its versions | Two people can edit at once, and a plan never describes a group that has changed meanwhile |
| Credentials in cookies, and only their hashes in the database | No accounts are needed, and an invitation link gives nothing except the right to join |
| Search one after the other, not in parallel | Threads helped a single request but nothing under load, so they were left out |

## Performance

Measured on one laptop with synthetic timetables of up to 500 stations and 342,000 stop times. These are comparisons between versions, not promises about a server. The last three rows depend on the cache, because people who change one thing soon ask again.

| 300 stations | Before | After |
|---|---|---|
| All searches for eight people, compared with one search for each station | 1,154 ms | 29 ms |
| Plan for eight people, without a cache | 447 ms | 88 ms |
| The same plan again | 447 ms | 1.5 ms |
| Plans per second through the API, four users | 8.7 | 211 |
| 95th percentile of a repeated plan, four users | 735 ms | 13 ms |

[docs/benchmarks.md](docs/benchmarks.md) has the method, all results, and what did not help.

## Tests

| | |
|---|---|
| Backend, needs Java 21 and Docker | `cd backend && ./mvnw verify` |
| Frontend, needs Node.js 22 or later | `cd frontend && npm ci && npm run typecheck && npm run lint && npm test` |
| In a browser, needs all of the above | `cd frontend && npx playwright install chromium`, then `scripts/e2e.sh`. Set `BROWSERS=chromium,firefox,webkit` for more browsers |

The planner is compared with trying every possible journey on 1,300 random networks, some of them around midnight, and the router with separate searches for every station on larger ones. Everything about access and simultaneous changes is tested against a real PostgreSQL. [docs/verification.md](docs/verification.md) describes how the results were checked.

## Timetables

It reads a GTFS archive with trains at exact times, service calendars and their exceptions, trips after midnight, platforms, and walking times or prohibited changes between them. These would change journeys in ways it cannot show, so an archive that has them is refused with the reason:

- `frequencies.txt`, and stop times that are blank or marked as approximate;
- routes that are not metro, and time zones other than Asia/Kolkata;
- stops that need an arrangement with the operator;
- transfer rules between different stations or for single routes or trips, timed transfers, and in-seat transfers;
- entrances and walkways inside `stops.txt`.

Trips linked by `block_id` are accepted, but staying on such a train is counted as a change, and the page says so. Other files, such as fares, shapes and `pathways.txt`, and columns that it does not know are ignored. [data-import.md](docs/data-import.md) has the details. Walking times that are only assumed are marked in every journey, and a timetable that relies on them can only be a simulation.

## More

| | |
|---|---|
| [backend.md](docs/backend.md) | Running it for development, data model, access, configuration and deployment |
| [frontend.md](docs/frontend.md) | Screens, state and the map |
| [data-import.md](docs/data-import.md) | What a timetable must contain, and how it is replaced safely |
| `/v3/api-docs` | The API description, from the backend on port 8090 during development. The local profile also has a page for trying it at `/swagger-ui.html` |

Built with Java 21, Spring Boot 4, PostgreSQL 17, Flyway, Caffeine, React 19, TypeScript and Vite. The licences of the libraries in the web page are served with it at `/licenses.md`.

## Limits

- Only invented timetables are included. A real one needs permission, current dates and checked walking times first.
- Times are scheduled times. Delays are not known, and a missed connection is judged by the timetable alone.
- Walks between a station's entrance and its platforms are not included.
- A suggestion changes one person's time. Two people changing together is not tried.
- There are no accounts. A host who loses their cookie cannot get control of the plan back.
- Plans are deleted after 48 hours, also when the meeting is later. The application says so before a plan is made.
- Rate limits and caches belong to one copy of the backend. Several copies would each count for themselves.

No licence has been chosen for this project yet.
