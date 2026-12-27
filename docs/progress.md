# Progress

**Current state:** Stage 2C-1 is complete. Stage 2C-2 has not started.

| Stage | Status |
|---|---|
| 0 · Data and example | Complete, 27 December 2026 |
| 1 · First working route | Complete, 27 December 2026 |
| 2A · Calendars and service days | Complete, 27 December 2026 |
| 2B · Time-expanded graph and Dijkstra | Complete, 27 December 2026 |
| 2C-1 · Transfer rules and graph | Complete, 27 December 2026 |
| 2C-2 · Journey reconstruction and planner | Not started |
| 2D · Import validation and immutable snapshots | Not started |
| 3 to 7 | Not started |

## Stage 2C-1 evidence

The reader accepts platforms, boarding restrictions and platform transfer rules, and the router obeys them. [routing.md](routing.md) explains how. The planner still uses direct trains.

161 tests ran and passed. They include 400 random networks with platforms, uneven and prohibited walks, buffers and restrictions, compared with a search that tries every journey for limits of 0 to 3 changes.

One-off checks, not kept in the project:

- 8,000 searches on 1,000 random feeds matched a separate round-based algorithm that reads the feed files, including overnight trains. The forward and reverse searches agreed on every station pair.
- Keeping every number of boardings as its own state gave the same fewest boardings for every event reached.
- All 853,158 edges in graphs built for 500 of those feeds and five buffers were legal, no possible change was missing, and graphs that shared events across buffers matched newly built ones.
- The tests failed for each of eleven deliberate faults, such as applying the buffer twice or joining two platforms' waiting lines.

Current limits:

- The router returns times and trains but not whole routes.
- Walks between a station's entrance and its platforms are not modelled.
- Assumed walking times are not measurements. They must be shown as assumed.

## Stage 2B evidence

`GraphRouter` finds the earliest arrival at, and latest departure from, every station within a limit on changes. [routing.md](routing.md) describes the graph and why it keeps one number per event. The meeting planner still uses direct trains, because changes take no time in the graph yet.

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

- Planned meetings use one train each way. Changing trains reaches the planner in Stage 2C.
- Near the edge of the timetable's dates, trains from an uncovered day are unknown. Those results are marked incomplete and may miss an option.
- A date counts as covered when any one service covers it, even if another service in the feed has expired.
- Feeds with frequencies are rejected. `feed_info.txt` dates are not compared with the calendar.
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

Stage 2C-2: rebuild whole journeys, choosing the earliest arrival home when homeward options are otherwise equal, then connect the planner to the graph.
