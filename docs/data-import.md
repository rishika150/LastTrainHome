# Importing a timetable

The importer reads one GTFS ZIP and stops at the first problem. The message gives the file, row and column where possible. The header is row 1.

```text
stop_times.txt, row 3, stop_sequence: must be a whole number from 0 but was 'first'
```

| Reason | Meaning |
|---|---|
| `UNREADABLE` | The archive is missing, damaged or too large |
| `INVALID_DATA` | The data breaks the rules of GTFS |
| `UNSUPPORTED` | The data may be valid, but journeys built from it could mislead |

Incomplete coverage is not an import error. It depends on the date requested, so each result reports it.

## What is needed

`agency.txt`, `routes.txt`, `stops.txt`, `trips.txt`, `stop_times.txt`, and `calendar.txt` or `calendar_dates.txt`, at the top level of the ZIP. `transfers.txt` and `feed_info.txt` are used when present. Other files are ignored.

Not supported: frequencies, approximate or blank times, transport other than metro, time zones other than Asia/Kolkata, station entrances, stops that need an arrangement, and transfer rules for particular routes, trips or different stations.

By default an archive may be 10 MB and may unpack to 50 MB in total. Both limits can be changed. The unpacked size is counted while reading, because the size stated in an archive can be wrong.

The importer works from a private copy made at the start. Changing or replacing the original during an import has no effect, and the recorded SHA-256 describes exactly the bytes that were imported. A copy taken while another program was still writing the file fails the checks for damage.

## Dates

`feed_info.txt` may publish the dates for which the schedule is complete and reliable. When it does, they decide what is covered, following the [GTFS reference](https://gtfs.org/documentation/schedule/reference/#feed_infotxt).

| Situation | Result |
|---|---|
| Inside the published dates, with trains | Planned normally |
| Inside the published dates, after the calendar ends | Covered, with no service |
| Outside the published dates, even if the calendar has trains | Not covered, and those trains are not used |
| Only one date is published | The calendar supplies the other |
| No dates are published | A date is covered when at least one service covers it |

Services may run for different periods. The dataset notes this but accepts it.

## Simulation or scheduled

| Mode | Walking times | Also needed |
|---|---|---|
| `SIMULATION` | Published, reviewed, or one assumed time chosen for the dataset | A label and a source |
| `SCHEDULED` | Published or reviewed for every station | A note of the permission to use the data |

A real timetable that relies on assumed walking times is a simulation. Settings that combine `SCHEDULED` with an assumed time cannot be created, and the importer accepts nothing else.

`SCHEDULED` records a person's decision that the source, permission and walking times were checked. The code cannot confirm that.

Every result carries its dataset: the settings, feed version, SHA-256 of the archive, covered dates, import time and notes.

A short version name identifies the data and its settings together. Importing the same archive again gives the same version. Changing the walking time gives a different one, because the answers can differ.

## Replacing the timetable

`TimetableStore` holds the timetable in use. A refresh imports a new snapshot completely and then replaces the old one in a single step.

| Time | Request A | Refresh | Request B |
|---|---|---|---|
| 1 | Takes version 1 | | |
| 2 | Searches version 1 | Imports version 2 | |
| 3 | Searches version 1 | Makes version 2 current | |
| 4 | Returns a version 1 result | | Takes version 2 |

- Each request creates a planner from the store's current snapshot. The planner has no access to the store, so one result cannot mix two versions.
- If an import fails, the timetable in use does not change.
- Only one refresh runs at a time. Another is refused at once, so an older import cannot replace a newer one.
- Snapshots never change, so requests share them without locks. An old one can be garbage collected when the last request using it ends. Results do not hold on to it.

The application publishes the timetable together with its planner and the cache of graphs, as one object. A new timetable therefore always starts with an empty cache. [backend.md](backend.md) describes it.
