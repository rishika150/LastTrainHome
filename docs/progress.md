# Progress

**Current state:** Stage 0 is complete. Stage 1 has not started.

| Stage | Status |
|---|---|
| 0 · Data and example | Complete, 27 December 2026 |
| 1 · First working route | Not started |
| 2 to 7 | Not started |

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

Stage 1: a Maven Java 21 engine that reads the fixture, finds direct journeys forward and backward, and ranks the stations. Its results must match `fixtures/expected-results.json`.
