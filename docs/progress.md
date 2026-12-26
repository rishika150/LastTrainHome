# Progress

**Current state:** Stage 1 is complete. Stage 2 has not started.

| Stage | Status |
|---|---|
| 0 · Data and example | Complete, 27 December 2026 |
| 1 · First working route | Complete, 27 December 2026 |
| 2 to 7 | Not started |

## Stage 1 evidence

The engine reads a timetable ZIP, finds direct journeys to and from every station, and ranks the stations where everyone can meet. It is plain Java 21 with no framework.

```bash
cd backend && ./mvnw test
```

57 tests ran and passed. The acceptance test compares the engine with `fixtures/expected-results.json` and prints what it calculated:

| Request | Observed result |
|---|---|
| 75 minutes | Park 90, then Lake 75 |
| 90 minutes | Park only |
| 95 minutes | No station qualifies |
| Ninth trip, 95 minutes | No station qualifies until A's deadline moves by 5 minutes, then Park 100 |
| B free at 18:16, 75 minutes | Lake 75 |

One-off check: twelve deliberate faults were introduced one at a time in temporary copies, such as missing a train at its exact departure time or using the wrong person's deadline. The tests failed for all twelve.

The reader is only meant for the sample timetables. It rejects what it cannot represent: several services, services that do not run every day, date exceptions, frequencies, transfer rules, platforms, boarding restrictions, other timezones, and blank, repeated or unknown IDs.

Current limits:

- Journeys use one train. Changing trains comes in Stage 2.
- The calendar's start and end dates are not checked, so an expired daily feed is still accepted. Results must not be offered for a date until Stage 2 adds this.
- Trains from the previous service day that run after midnight are not included.
- Stops are matched by ID only. Platforms listed as unrelated stops would be treated as different stations.
- Stations are ranked by meeting length, then station ID. Reserved travel time, the reported shortfall and suggested changes come in Stage 3.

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

**Mandatory first task in Stage 2: calendar validation.** Every search must take a travel date, use only trips that run on it, and reject dates outside the timetable's coverage. Tests must cover expired and future calendars, weekday services, date exceptions and trains from the previous service day. Stage 2 cannot be completed without this.

The rest of Stage 2: changes between trains with walking time and a limit, overnight service, full import validation and safe timetable replacement.
