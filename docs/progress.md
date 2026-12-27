# Progress

**Current state:** Stage 6 is complete. Stage 7 has not started.

| Stage | Status |
|---|---|
| 0 · Data and example | Complete, 27 December 2026 |
| 1 · First working route | Complete, 27 December 2026 |
| 2A · Calendars and service days | Complete, 27 December 2026 |
| 2B · Time-expanded graph and Dijkstra | Complete, 27 December 2026 |
| 2C-1 · Transfer rules and graph | Complete, 27 December 2026 |
| 2C-2 · Journey reconstruction and planner | Complete, 27 December 2026 |
| 2D-1 · Import validation and dataset identity | Complete, 27 December 2026 |
| 2D-2 · Snapshot publication and concurrency | Complete, 27 December 2026 |
| 3 · Group optimiser | Complete, 27 December 2026 |
| 4 · Backend | Complete, 27 December 2026 |
| 5 · Frontend | Complete, 27 December 2026 |
| 6 · Performance | Complete, 27 December 2026 |
| 7 · Release | Not started |

## Stage 6 evidence

Planning was measured, made faster and measured again. [benchmarks.md](benchmarks.md) has the method, all results and what did not help.

| 300 stations | Before | After |
|---|---|---|
| Plan for eight, without a cache | 447 ms | 88 ms |
| Plan for eight with suggestions, without a cache | 1,345 ms | 166 ms |
| Plans per second through the API, four users | 8.7 | 211 |
| p95 of a repeated plan, four users | 735 ms | 13 ms |

- Searches end once every station is found, and use a queue of packed numbers.
- Graphs leave out trains that nobody can use.
- A limited cache keeps graphs and searches, and belongs to one timetable.
- Searches stay sequential, because a pool of threads gained nothing once several plans ran together.

364 backend tests, 48 frontend tests and 28 browser tests passed. New tests compare the router with a separate search for every station on networks of 50 stations, and plans with and without the cache. The comparison with trying every journey, on 600 random networks, is unchanged.

One-off checks, not kept in the project:

- The tests failed for each of ten deliberate faults, such as a cache key without the buffer or a search that ends one station early.
- Four tests that pause a plan at the moment it takes its timetable had to pause it at a new place. What they check did not change.

Current limits:

- Everything was measured on one laptop with synthetic timetables.
- The first plan for a date and buffer waits for its graph.

## Stage 5 evidence

A React frontend for the whole flow: starting or joining a plan, the group, the best stations and each person's journey. [frontend.md](frontend.md) describes it and how to run it.

The API gained the name, colour and direction of each train and the names of platforms, because passengers need them. `city-lines.zip` is a larger fictional network for trying out the application. The acceptance tests still use the Park and Lake example.

| Check | Result |
|---|---|
| Backend tests | 353 passed |
| Frontend unit and component tests | 47 passed |
| Browser tests with the real backend and database | 28 passed |
| Type check, lint and production build | Pass |

The browser tests cover two people in separate browsers, permissions, late changes, changes at the same time, missed connections, meetings that cannot happen, ended and closed plans, and lost connections. They check all four screens at 360, 390, 768, 1280 and 1440 pixels for sideways scrolling, small touch targets and the accessibility problems that axe can find.

One-off checks, not kept in the project:

- Every screen was looked at as a screenshot on a desktop and a phone. That led to corrections such as names on the map that covered a station, and a marker that hid the last train.
- A clean copy of the project was installed, tested and started with the documented commands.
- The tests failed for eight deliberate faults, such as not marking an old result. Two were missed at first, because one test compared only the number of trains and the other opened an unchanged copy. Both tests were corrected.

Current limits:

- Only Chromium was used. Safari, Firefox, real phones and screen readers have not been tried.
- Others' changes appear after a refresh or on returning to the tab.

## Stage 4 evidence

A Spring Boot API with PostgreSQL around the unchanged planner. [backend.md](backend.md) describes it and how to run it.

352 tests ran and passed. 89 of them use the running application over HTTP with a real PostgreSQL 17 in Testcontainers. In the concurrency tests, the test holds the group's lock until the database reports that the other requests are waiting for it, so they overlap every time.

One-off checks, not kept in the project:

- The packaged application was started with the local settings and its own database. A group was created, two people joined, and the plan was Park for 90 minutes and Lake for 75.
- That run found a defect that no test could see: a relative path to the timetable was not read as a file. It is corrected, and a test now starts the local settings.
- The tests failed for each of eleven deliberate faults, such as not locking the group, returning an outdated plan or leaving out CSRF protection.

Current limits:

- A lost cookie cannot be replaced, because there are no accounts.
- Rate limits are counted separately by each copy of the application.

## Stage 3 evidence

The planner returns the best three stations, or explains why there are none and suggests small changes. It also checks what happens when a connection home is missed. [planning.md](planning.md) gives the rules.

257 tests ran and passed at the end of the stage. The acceptance test now checks every value in `fixtures/expected-results.json`, including reserved time, who sets the limits, the shortfall and the suggested change.

600 seeded random groups are compared with a planner that tries every journey, station and change of window. There were no differences, so there are no failing seeds to keep.

One-off checks, not kept in the project:

- 1,200 groups on 300 random feeds matched a separate calculation from the feed files, covering ranking, reasons, shortfalls and suggestions.
- The tests failed for fourteen deliberate faults. Two were missed at first, a suggestion that reached an uncovered date and a fallback that left before the missed train, so their tests were corrected.
- On a synthetic network with 103,680 hops, a plan for two people took about 150 ms, and one for eight people with suggestions took about 1.1 s. This was an informal check, not a benchmark.

Current limits:

- A suggestion changes one time for one person. Two people changing together is not tried.
- A missed connection assumes that everything else runs to the timetable.

## Stage 2D-2 evidence

`TimetableStore` replaces the timetable in one step, and each request keeps the version it started with. [data-import.md](data-import.md) explains how.

235 tests ran and passed at the end of the stage. The concurrency tests use latches and barriers, so the operations overlap every time. In one of them, six requests are stopped halfway through planning while the timetable is replaced, ten times over.

One-off checks, not kept in the project:

- Seven threads made 28,000 plans while another thread made 954 replacements by real imports. Every result matched the one expected for its version, and 5,081 plans overlapped a replacement.
- The seven concurrency tests passed 100 times each.
- A snapshot with 125,000 stop times took 10.9 MB of memory. An old one was garbage collected while a result made from it was still held.
- The tests failed for eight deliberate faults, such as a request that reads the store again partway through. The eighth, a version that depends on map order, was missed at first, so a fixed expected value was added.

Current limits:

- A refused refresh is not queued. The caller must try again.
- The timetable in use is not saved, so it must be imported again when the application starts.

## Stage 2D-1 evidence

Imports stop at the first problem and say where it is. Only a dataset marked as a simulation can use assumed walking times, and every result carries its dataset. [data-import.md](data-import.md) gives the rules.

224 tests ran and passed at the end of the stage, including the unchanged Park and Lake results.

One-off checks, not kept in the project:

- 24 awkward feeds were tried before and after. Twelve had been accepted. Ten of those are now rejected with a precise message, and the other two are valid and accepted.
- 2,000 random plans with published dates gave the same results as timetables whose services were cancelled outside those dates.
- 2,000 random plans still matched a separate calculation from the feed files.
- The tests failed for twelve deliberate faults. A thirteenth, ignoring a file that changes during import, was missed at first. Testing it showed that the importer could record the checksum of a newer file than the one it read, so it now works from a private copy.

Current limits:

- `SCHEDULED` records a person's decision. The code cannot confirm permission or accuracy.
- Trips linked by `block_id` are noted, and staying on such a train counts as a change.
- Without published dates, one service that has expired can be hidden by another that is current.

## Stage 2C-2 evidence

The router builds whole journeys and the planner uses it, with a change limit for each person and one buffer for the group. `DirectRouter` is now a test reference for journeys without changes.

179 tests ran and passed at the end of the stage, including the unchanged Park and Lake results with no changes and with up to three. Every journey built in the router tests is also checked against the timetable and transfer rules by code that does not use the graph.

One-off checks, not kept in the project:

- 4,000 group plans on 1,000 random feeds matched a separate calculation from the feed files: the same stations, order and times, the same number of trains and the same arrival home. All 12,054 journeys in them were legal.
- On 500 of those feeds, 30,742 journeys were chronological, matched the times found by the search, and had durations equal to riding, walking and waiting. Results without changes agreed with `DirectRouter`, and the order of rows in the timetable never changed a plan.
- The tests fail for each of ten deliberate faults. Two were missed at first, an assumed walk that was not marked and a change limit ignored on the way home, so a test was added for each.

Current limits:

- Walks between a station's entrance and its platforms are taken as zero.

## Stage 2C-1 evidence

The reader accepts platforms, boarding restrictions and platform transfer rules, and the router obeys them. [routing.md](routing.md) explains how.

161 tests ran and passed at the end of the stage. They include 400 random networks with platforms, uneven and prohibited walks, buffers and restrictions, compared with a search that tries every journey for limits of 0 to 3 changes.

One-off checks, not kept in the project:

- 8,000 searches on 1,000 random feeds matched a separate round-based algorithm that reads the feed files, including overnight trains. The forward and reverse searches agreed on every station pair.
- Keeping every number of boardings as its own state gave the same fewest boardings for every event reached.
- All 853,158 edges in graphs built for 500 of those feeds and five buffers were legal, no possible change was missing, and graphs that shared events across buffers matched newly built ones.
- The tests failed for each of eleven deliberate faults, such as applying the buffer twice or joining two platforms' waiting lines.

Current limits:

- Assumed walking times are not measurements. They must be shown as assumed.

## Stage 2B evidence

`GraphRouter` finds the earliest arrival at, and latest departure from, every station within a limit on changes. [routing.md](routing.md) describes the graph and why it keeps one number per event.

118 tests ran and passed at the end of the stage. They include 300 random networks compared with a search that tries every journey, for limits of 0 to 3 changes in both directions.

One-off checks, not kept in the project:

- On 2,000 further random networks, all 27,725 results named a train that really achieves the reported time and number of boardings.
- On 400 larger networks with calendars and overnight trains, all 3,200 searches matched a separate round-based algorithm that reads the feed files directly. Keeping every number of boardings as its own state gave the same fewest boardings for every event.
- The tests failed for each of eleven deliberate faults, such as counting a boarding when staying on a train.
- A synthetic network with 207,360 vertices and 409,930 edges took about 35 ms to build and 23 ms to search on the machine below. This was an informal check of scale, not a benchmark.

## Stage 2A evidence

Every search now takes a travel date. The timetable reads `calendar.txt`, `calendar_dates.txt` or both, and places each train on a timeline that starts at midnight on the travel date. Trains from earlier service dates that run past midnight and trains from the next service date are included.

```bash
cd backend && ./mvnw test
```

103 tests ran and passed at the end of the stage, including the unchanged Park and Lake results for 15 January 2027.

A search with no meeting reports one of three reasons: the date is not covered, no service runs that day, or trains run but no meeting is possible. It also says whether the timetable covers everyone's whole time window. Without that, an evening on the last covered date could wrongly appear to have no way home the next morning.

One-off checks, not kept in the project:

- 2,400 searches on 600 random timetables gave the same outcomes, stations and times as a separate calculation using calendar dates and clock times. Whenever a result was marked complete, adding every possible train on uncovered dates did not change it.
- The tests failed for each of thirteen deliberate faults, such as ignoring removed dates or yesterday's trains.
- All tests passed with the system timezone set to New York.

Current limits:

- Near the edge of the timetable's dates, trains from an uncovered day are unknown. Those results are marked incomplete and may miss an option.
- A date counts as covered when any one service covers it, even if another service in the feed has expired.
- Feeds with frequencies are rejected.
- Stops are matched by ID only. Platforms listed as unrelated stops would be treated as different stations.
- Stations are ranked by meeting length, then station ID. Reserved travel time, the reported shortfall and suggested changes come in Stage 3.

## Stage 1 evidence

The engine reads a timetable ZIP, finds direct journeys to and from every station, and ranks the stations where everyone can meet. It is plain Java 21 with no framework.

```bash
cd backend && ./mvnw test
```

57 tests ran and passed at the end of the stage. The acceptance test compares the engine with `fixtures/expected-results.json` and prints what it calculated:

| Request | Observed result |
|---|---|
| 75 minutes | Park 90, then Lake 75 |
| 90 minutes | Park only |
| 95 minutes | No station qualifies |
| Ninth trip, 95 minutes | No station qualifies until A's deadline moves by 5 minutes, then Park 100 |
| B free at 18:16, 75 minutes | Lake 75 |

One-off check: twelve deliberate faults were introduced one at a time in temporary copies, such as missing a train at its exact departure time or using the wrong person's deadline. The tests failed for all twelve.

## Stage 0 evidence

Command, run from the project folder:

```bash
python3 fixtures/verify_fixtures.py
```

| Example | Observed result | Status |
|---|---|---|
| Structure of both timetables | 8 and 9 trips, valid references, dates and event order | Pass |
| 1 · 75 minutes | Park 90, then Lake 75 | Pass |
| 2 · 90 minutes | Park only | Pass |
| 2 · 95 minutes | 5 short at Park, no helpful change | Pass |
| 3 · Ninth trip, 95 minutes | A's deadline +5 gives 100 at Park | Pass |
| 4 · B free at 18:16 | Lake 75, Park unreachable | Pass |

One-off checks, run on temporary copies and not kept in the project:

- The verifier failed, as it should, for a changed departure, a stale ZIP, a wrong expected value, B at 18:15, an unknown stop, a missing trip, an expired calendar and reversed times.
- A separate SQL calculation gave the same start, end and duration for every case.
- Allowing three changes instead of direct trains only gave the same answers.

Not run: the official MobilityData GTFS validator, which would need a download.

## Environment

Observed on 27 December 2026. Nothing was installed or changed.

| Tool | Version |
|---|---|
| Machine | Apple M5, 10 cores, 24 GB, macOS 26.5.1, arm64 |
| Java | OpenJDK 21.0.11 (Homebrew), also used by Maven |
| Maven | 3.9.16 |
| Git | 2.50.1 |
| Node.js / npm | 26.4.0 / 11.17.0 |
| Docker / Compose | 29.6.1 / 5.3.0, engine running with about 8 GB |

Other projects' containers already use ports 5432 and 8080. Choose different host ports in Stage 4.

## Open points

- When no station qualifies, the verifier suggests up to two changes: the smallest that works for each person and each end of their window. It does not list +5 and +10 for the same deadline. Confirm this rule before Stage 3.
- Delhi data stays disabled. See [data-status.md](data-status.md).

## Next action

Stage 7: release.
