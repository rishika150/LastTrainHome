# How the results were checked

A wrong answer here can look convincing, so most of the effort went into comparing the engine with something that works differently.

## Tests in the project

| What | Compared with |
|---|---|
| Ranking, reasons, shortfalls, suggestions and missed connections | Trying every journey, station and change of window, on 600 random networks |
| Ranking and outcomes of groups of two to eight around midnight, over three service days | Trying every journey and station, on 700 random networks |
| Journeys with up to three changes, platforms, walks and restrictions | A search that tries every journey, on 700 random networks |
| Graphs that leave out later trains, up to the very second of the deadline | The whole graph and a search that tries every journey, on 400 random networks where half of the hops take no time |
| Times to and from every station | A separate search for every station, on synthetic networks of 50 stations |
| Every journey that these tests build | The timetable and transfer rules, by code that does not use the graph |
| Plans with the cache | The same 250 plans without it, with times, dates and limits that often differ in one value |
| The Park and Lake example | Answers worked out [by hand](park-lake-dry-run.md) and by a Python script that shares no code |
| Making a request stricter | It must never give a longer meeting |

Boundaries have tests of their own: boarding at the exact second and one second late, midnight, the change of service day, the first and last covered date, limits on changes that are just used up, and the longest window that the packed queue can hold.

The API tests run the whole application against PostgreSQL in Testcontainers. In the tests for simultaneous changes, one request holds the group's lock until the database reports that the others are waiting, so they overlap every time. Timetable replacement is tested in the same way with latches.

The browser tests use the production build with the real backend. They cover the [walk-through](demo.md), permissions, edits of the same plan in two tabs, results that become outdated during a review, meetings after midnight, lost connections, ended plans, and all four screens at ten widths from 320 to 1920 pixels. axe looks for accessibility problems on each. All of them were run in Chromium, Firefox and Playwright's WebKit. In a pipeline, Chromium and Firefox run each time.

## Checks that were done once

These took too long or needed too much extra code to keep.

- Random plans were compared with a separate calculation directly from the feed files: 4,000 plans on 1,000 feeds for journeys and times, and 1,200 plans on 300 feeds for ranking and suggestions. There were no differences.
- 8,000 searches on 1,000 feeds matched a round-based algorithm instead of a graph.
- Seven threads made 28,000 plans while the timetable was replaced 954 times. Every plan matched the version it had started with.
- At each step, faults were put into copies of the code on purpose, such as catching a train that has just left or leaving the buffer out of a cache key. The tests that missed one were improved until they noticed it.
- The history was searched for secrets with Gitleaks, and the libraries of the backend and the web page were compared with the OSV database of known vulnerabilities on 27 December 2026. Neither found anything.

## Not checked

- Real timetables. [data-status.md](data-status.md) explains what is missing.
- Safari itself, real phones and screen readers. The tests use Playwright's WebKit, imitate phones by their size, and check names and roles instead of listening.
- The pipeline on a hosted runner. Its commands were run locally, and actionlint checked the file.
- Several copies of the backend, or a server under real traffic.
