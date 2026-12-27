# Benchmarks

How long planning takes, what made it faster, and what did not help. Every figure was measured on one laptop with synthetic timetables. They show how the versions compare. They do not predict the speed of a deployment, and no real timetable was used.

## In short

At 300 stations, with every percentage and factor calculated from the tables below:

| Compared | Before | After | Change |
|---|---|---|---|
| Searches needed for eight people | 4,784 | 16 | 299 times fewer |
| Time for those searches | 1,154 ms | 29.1 ms | 39.7 times faster |
| A whole plan for eight people, nothing cached | 447 ms | 88.4 ms | 5.1 times faster |
| Plans per second through the API, four users | 8.7 | 210.9 | 24 times as many |
| p95 of asking for the same plan again, four users | 734.5 ms | 13.1 ms | 98.2% lower |

The first two compare one search for each station with one search for all of them. The last two depend on the cache, which answered most searches in this test.

## Method

| | |
|---|---|
| Machine | Apple M5, 4 performance and 6 efficiency cores, 24 GB, macOS 26.5.1, on mains power |
| Java | OpenJDK 21.0.11, default garbage collector (G1) |
| Engine | JMH 1.37, two separate JVMs for each result, 3 to 4 warm-up and 4 to 5 measured iterations of 1 to 2 s |
| API | k6 2.4.0 on the same machine, PostgreSQL 17 in Docker, 1 GB heap |
| Before | The engine of commit `fb7615c`, measured before anything was changed |

- Both versions ran the same benchmarks with the same settings and seeds. A ± is JMH's 99.9% confidence interval.
- After the timings, only the estimate of a graph's memory was corrected, from 60 to 48 bytes for each event. It decides how many graphs the cache keeps, and does not affect a calculation.
- Later, the queue's entries got one more bit for the time, so that windows of up to two days are safe. One quick run of a single search at 300 stations gave 1.14 ms forwards and 2.62 ms backwards, which is no slower than the results below. The other timings were not repeated.
- Importing happens once for each timetable, so it is measured apart from requests.
- Results are returned to JMH, or given to its `Blackhole`, so that the compiler cannot leave the work out.
- Other programs were open, but idle. Load generator, application and database shared one machine, which lowers the throughput.

### Networks

`SyntheticNetwork` writes GTFS archives, which the normal reader imports. The same size, shape and seed always give the same file. Lines have different running times and intervals of 4 to 10 minutes, each direction has its own platform, and the last trains arrive after midnight. All results use seed 1.

| Stations | Shape | Lines | Interchanges | Trips | Stop times | Archive |
|---|---|---|---|---|---|---|
| 50 | Dense | 8 | 21 | 5,010 | 48,386 | 315 kB |
| 150 | Dense | 19 | 48 | 10,630 | 125,172 | 808 kB |
| 300 | Dense | 15 | 52 | 7,892 | 188,693 | 1,224 kB |
| 500 | Dense | 23 | 77 | 13,301 | 342,046 | 2,236 kB |
| 300 | Sparse | 13 | 12 | 7,672 | 186,899 | 1,200 kB |

In a dense network each new line crosses the others four times. In a sparse one it touches them once.

### Groups

`Workload` draws origins, homes and times from seeds, counting from zero, and keeps the first four groups that can meet. Speed plays no part in the choice. Unless stated otherwise, everyone allows two changes.

| Name | Meaning |
|---|---|
| Evening | From 17:00–18:00 until 22:00–23:30, half of the people returning to where they started |
| Too long | The same groups, asking for ten minutes more than is possible. The planner then looks for changes that would help |
| Overnight | From 21:00–22:00 until 00:00–01:30 |

## Results in short

For eight people and 300 stations, with one request at a time:

| | Evening | Too long |
|---|---|---|
| Before | 447 ms | 1,345 ms |
| After, without a cache | 88 ms | 166 ms |
| After, when the graph is in the cache | 29 ms | 93 ms |
| After, when one person changed their time | 3.6 ms | 12 ms |
| After, when nothing changed | 1.5 ms | 5.7 ms |

Through the API with four simultaneous users, 8.7 plans per second became 211, and the 95th percentile for a repeated plan went from 735 ms to 13 ms.

## One search for all stations

The straightforward way to compare meeting stations is a search for every person, station and direction. `PointToPointRouter`, which exists only in the tests, does that. It uses the same graph and queue, stops as soon as its station is settled, and never has to clear its arrays. `PointToPointTest` checks that both ways find the same times and changes.

| Stations | Searches, each | Searches, all | Events settled, each | Events settled, all |
|---|---|---|---|---|
| 50 | 784 | 16 | 143,241 | 12,315 |
| 150 | 2,384 | 16 | 2,301,806 | 133,816 |
| 300 | 4,784 | 16 | 14,406,898 | 299,720 |
| 500 | 7,984 | 16 | 58,473,991 | 979,752 |

"Each" is one search for each station, and "all" is one for all of them. The counts are 2PS and 2P for P people and S stations, without the searches from a station to itself.

| Stations | People | One for each station | One for all | Faster |
|---|---|---|---|---|
| 50 | 2 | 3.90 ± 0.03 | 0.244 ± 0.006 | 16.0× |
| 50 | 4 | 13.4 ± 0.1 | 0.610 ± 0.050 | 22× |
| 50 | 8 | 27.4 ± 0.2 | 1.58 ± 0.07 | 17.3× |
| 150 | 2 | 60.1 ± 0.8 | 1.31 ± 0.15 | 46× |
| 150 | 4 | 165 ± 75 | 8.48 ± 0.06 | 19.4× |
| 150 | 8 | 309 ± 156 | 14.6 ± 0.5 | 21× |
| 300 | 2 | 356 ± 4 | 7.12 ± 0.07 | 50× |
| 300 | 4 | 509 ± 7 | 12.1 ± 0.2 | 42× |
| 300 | 8 | 1,154 ± 9 | 29.1 ± 1.6 | 40× |
| 500 | 2 | 1,677 ± 29 | 26.3 ± 0.3 | 64× |
| 500 | 4 | 3,650 ± 52 | 51.4 ± 2.1 | 71× |
| 500 | 8 | 7,259 ± 101 | 103 ± 5 | 70× |

- At 300 stations there are 299 times fewer searches, but the work is 48 times less and the time 40 times less. Many of the separate searches end early, so counting searches overstates the gain.
- The gain grows with the network, from about 16 times at 50 stations to about 70 at 500.
- With 150 stations and four or eight people, the separate searches took a different time in each JVM, also when repeated. Those two rows are rough.

## Faster searches

A profile showed about 60% of the time in comparing entries of the queue. Two changes followed, both described in [routing.md](routing.md):

1. **End early**, once every station has its best event. With 300 stations, a forward search went from 14.9 to 5.0 ms and a reverse search from 26.6 to 11.9 ms.
2. **Pack each entry into one number**, instead of an object with four fields. That gave 1.1 and 2.6 ms.

The steps in between were measured with one JVM. The table has the final version with 300 stations.

| Operation | Before | After | Faster | Allocated before | Allocated after |
|---|---|---|---|---|---|
| Import and validation | 122 ± 1 | 121 ± 1 | 1.0× | 412.78 MB | 412.78 MB |
| Graph, both days | 105 ± 2 | 114 ± 4 | 0.9× | 141.90 MB | 156.95 MB |
| Forward search | 14.9 ± 0.5 | 1.16 ± 0.03 | 12.9× | 8.25 MB | 3.07 MB |
| Reverse search | 26.6 ± 1.1 | 2.65 ± 0.11 | 10.0× | 9.48 MB | 3.10 MB |
| Missed connection | 0.144 ± 0.002 | 0.046 ± 0.001 | 3.1× | 5.84 MB | 2.94 MB |
| Building a journey | under 0.001 | under 0.001 | 1.3× | 0.00 MB | 0.00 MB |

- Import did not change.
- Building the graph for both days became up to 10% slower, because it now also finds the station of every event. Requests rarely need that graph any more, as the next section shows.
- Forward searches gained 133 times with 50 stations, but 7 times with 500. In a small network all stations are found soon, and the rest of the evening can be skipped.

## Smaller graphs

Much of each graph was the timetable of the next day, which evening groups cannot use. Leaving out trains that start too late removes about 40% of the events and, for 300 stations, a third of the memory. This was found with the load test: too few graphs fitted into the cache.

| Stations | Timetable | Graph, both days | Events | Edges | Graph for an evening | One search, kept |
|---|---|---|---|---|---|---|
| 50 | 4.8 MB | 6.2 MB | 86,758 | 273,439 | 3.3 MB | 2.6 kB |
| 150 | 12.5 MB | 18.6 MB | 229,256 | 738,329 | 8.6 MB | 9.0 kB |
| 300 | 17.3 MB | 24.1 MB | 363,566 | 1,004,588 | 16.0 MB | 27.6 kB |
| 500 | 31.6 MB | 51.3 MB | 662,270 | 1,842,217 | 31.0 MB | 49.2 kB |

These are live objects after garbage collection. A search keeps only the paths to its stations. Its arrays, which are as large as the graph, are released when it ends.

### Complete plans, without any cache

| Stations | People | Request | Before | After | Faster |
|---|---|---|---|---|---|
| 50 | 2 | Evening | 42.2 ± 0.5 | 14.3 ± 0.2 | 2.9× |
| 50 | 2 | Too long | 118 ± 3 | 16.0 ± 0.1 | 7.4× |
| 50 | 4 | Evening | 65.0 ± 0.8 | 14.8 ± 0.1 | 4.4× |
| 50 | 4 | Too long | 208 ± 4 | 18.0 ± 0.3 | 11.6× |
| 50 | 8 | Evening | 106 ± 2 | 16.1 ± 0.2 | 6.6× |
| 50 | 8 | Too long | 314 ± 4 | 21.1 ± 1.4 | 14.9× |
| 150 | 2 | Evening | 129 ± 4 | 42.5 ± 1.4 | 3.0× |
| 150 | 2 | Too long | 372 ± 6 | 51.8 ± 0.7 | 7.2× |
| 150 | 4 | Evening | 188 ± 9 | 45.1 ± 0.6 | 4.2× |
| 150 | 4 | Too long | 580 ± 18 | 62.9 ± 1.2 | 9.2× |
| 150 | 8 | Evening | 301 ± 4 | 52.3 ± 1.6 | 5.8× |
| 150 | 8 | Too long | 906 ± 14 | 80.4 ± 4.1 | 11.3× |
| 300 | 2 | Evening | 189 ± 3 | 73.3 ± 1.1 | 2.6× |
| 300 | 2 | Too long | 539 ± 16 | 101 ± 1 | 5.3× |
| 300 | 4 | Evening | 286 ± 2 | 78.1 ± 2.4 | 3.7× |
| 300 | 4 | Too long | 882 ± 16 | 122 ± 7 | 7.2× |
| 300 | 8 | Evening | 447 ± 23 | 88.4 ± 1.6 | 5.1× |
| 300 | 8 | Too long | 1,345 ± 21 | 166 ± 13 | 8.1× |
| 500 | 2 | Evening | 385 ± 6 | 158 ± 11 | 2.4× |
| 500 | 2 | Too long | 1,041 ± 12 | 242 ± 2 | 4.3× |
| 500 | 4 | Evening | 538 ± 24 | 182 ± 3 | 3.0× |
| 500 | 4 | Too long | 1,401 ± 6 | 302 ± 4 | 4.6× |
| 500 | 8 | Evening | 886 ± 15 | 223 ± 10 | 4.0× |
| 500 | 8 | Too long | 2,523 ± 99 | 463 ± 18 | 5.4× |

| Network | Changes | Request | Before | After | Faster |
|---|---|---|---|---|---|
| Sparse | 2 | Evening | 177 ± 13 | 78.3 ± 2.0 | 2.3× |
| Sparse | 2 | Too long | 392 ± 4 | 126 ± 4 | 3.1× |
| Dense | 2 | Overnight | 178 ± 3 | 74.2 ± 1.9 | 2.4× |
| Dense | 1 | Evening | 178 ± 4 | 77.6 ± 1.1 | 2.3× |
| Dense | 3 | Evening | 301 ± 2 | 74.3 ± 1.9 | 4.0× |

The gain is smallest for small groups, for whom building the graph is most of the work.

## Cache

Graphs and searches are kept, as [backend.md](backend.md) describes. Times with 300 stations, in ms, depending on what the cache already has:

| People | Request | Nothing | Graph | All but one person | Everything |
|---|---|---|---|---|---|
| 2 | Evening | 75.1 ± 1.4 | 7.65 ± 0.06 | 2.46 ± 0.04 | 0.400 ± 0.007 |
| 2 | Too long | 120 ± 2 | 52.0 ± 0.6 | 14.2 ± 0.2 | 1.50 ± 0.02 |
| 4 | Evening | 79.3 ± 2.9 | 12.9 ± 0.4 | 2.77 ± 0.22 | 0.716 ± 0.015 |
| 4 | Too long | 141 ± 3 | 69.2 ± 0.8 | 18.2 ± 0.3 | 3.25 ± 0.08 |
| 8 | Evening | 96.3 ± 2.2 | 29.4 ± 0.4 | 3.57 ± 0.08 | 1.48 ± 0.02 |
| 8 | Too long | 163 ± 2 | 93.2 ± 1.2 | 12.0 ± 0.5 | 5.68 ± 0.08 |

During the load test below, which needs ten graphs:

| Limit | Plans/s, four users | p95, same again | Graphs found | Searches found | Graphs evicted |
|---|---|---|---|---|---|
| 256 MB | 211 | 13 ms | 99.96% | 82% | 0 |
| 64 MB | 45 | 143 ms | 51% | 31% | 438 |

- The figures for 256 MB cover the whole test, and those for 64 MB a shorter one with four users.
- A cache that is too small still helps, but far less. With 256 MB there is room for about ten graphs of this size. `router.cache.evictions` shows when that is not enough.
- The first request for a date and buffer always waits for its graph.
- Whole plans are not cached. They are quick to put together, and they contain people's names and journeys.

`RouterCacheTest` compares 250 plans with and without a cache, checks the limit, and checks that a new timetable releases the old graphs.

## Searching in parallel

`ParallelSearchBenchmark` runs the 16 searches of a group of eight one after the other, or on a pool that all requests share.

| Requests at once | Threads in the pool | Mean, ms | p95, ms | Groups per second |
|---|---|---|---|---|
| 1 | none | 29.5 ± 0.1 | 30.6 | 34 |
| 1 | 2 | 16.6 ± 0.1 | 17.1 | 60 |
| 1 | 4 | 11.2 ± 0.0 | 12.3 | 90 |
| 1 | 8 | 9.29 ± 0.04 | 10.0 | 108 |
| 4 | none | 37.3 ± 0.1 | 39.5 | 107 |
| 4 | 2 | 61.5 ± 0.1 | 63.3 | 65 |
| 4 | 4 | 36.7 ± 0.1 | 38.1 | 109 |
| 4 | 8 | 22.7 ± 0.1 | 25.7 | 176 |
| 8 | none | 46.5 ± 0.2 | 51.1 | 172 |
| 8 | 2 | 125 ± 0 | 129.7 | 64 |
| 8 | 4 | 73.6 ± 0.1 | 76.7 | 109 |
| 8 | 8 | 46.5 ± 0.2 | 50.3 | 172 |

A pool helps a request that is alone, by about 20 ms at most. When four plans are calculated at once, which is the application's limit, a pool of four threads gains nothing. A pool of eight still helps there, but needs nearly all cores, and with eight requests the gain is gone. Most searches come from the cache anyway. **So searches stay sequential**, which also keeps the code simple.

## API

`benchmarks/load/planning.js` creates groups of two, four and eight, joins them with their invitations, plans, changes someone's time, plans again, and asks for impossible meetings. Every request has valid credentials and a CSRF token. Travel dates are drawn from five days and buffers from two values. Each number of users ran for 30 seconds without pauses.

| Users | Plans/s before | Plans/s after | Refused before | Refused after | Unexpected failures |
|---|---|---|---|---|---|
| 1 | 2.7 | 53.9 | 0 | 0 | 0 |
| 2 | 4.9 | 124.2 | 0 | 0 | 0 |
| 4 | 8.7 | 210.9 | 0 | 0 | 0 |
| 8 | 7.9 | 232.5 | 558 | 341 | 0 |
| 16 | 8.0 | 271.7 | 1693 | 1185 | 0 |

Refusals are the `PLANNER_BUSY` answers of an application that calculates at most four plans at once. They are not failures. There were no unexpected answers and no errors in the log.

| Request | Version | Count | p50 | p95 | p99 |
|---|---|---|---|---|---|
| First plan | before | 41 | 445.7 | 741.7 | too few |
| First plan | after | 682 | 16.6 | 48.9 | 55.8 |
| Same again | before | 106 | 343.9 | 734.5 | too few |
| Same again | after | 2771 | 8.6 | 13.1 | 15.5 |
| After a change | before | 92 | 406.9 | 745.2 | too few |
| After a change | after | 2214 | 10.6 | 18.1 | 23.5 |
| Too long | before | 22 | 1040.7 | 1119.7 | too few |
| Too long | after | 659 | 18.6 | 44.7 | 60.8 |
| Create | before | 45 | 3.2 | 7.9 | too few |
| Create | after | 686 | 2.0 | 3.6 | 5.4 |
| Join | before | 218 | 4.6 | 8.3 | too few |
| Join | after | 3284 | 3.9 | 6.4 | 7.9 |
| Change times | before | 114 | 4.3 | 6.2 | too few |
| Change times | after | 2873 | 3.4 | 5.5 | 7.2 |

- p99 is given only for at least 300 requests.
- The levels ran one after another, so both versions had warmed up for a minute before the four users came. Starting cold with four users, the new version made 158 plans per second in the first 20 seconds, with a p95 of 32 ms for a repeated plan.
- The backend used 2.4 processor cores on average, against 3.3 before, while it made 28 times as many plans. That counts all plans at all five levels, 26,796 against 967. The factor of 24 above is for four users only.
- Garbage collection paused it for 8.0 s in total during the test, and for at most 40 ms at once. Before, it was 7.2 s for a small part of the plans.
- After a collection, the heap held between 540 and 850 MB at six moments of a 70-second run, without a trend. That includes what was allocated since the collection, and up to 256 MB of cache.
- The limits for one address were raised for these tests, because all users share one. With the normal limits, the backend answered 80 of 128 requests with 429, and none unexpectedly.

## Browser

Measured with the production build in Chromium:

| | |
|---|---|
| JavaScript, CSS, font | 125 kB and 7 kB compressed, and 40 kB |
| Lighthouse 13.9.1, start page on a local server, three runs each | 100 for performance, accessibility, best practices and SEO, on phone and desktop |
| Group of eight, phone size, processor slowed four times | Median answer to a click or key within 16 ms, slowest 48 ms |

- The first audit found that the page moved while loading, with a layout shift of 0.141 on a phone. The space is now reserved, and the shift is 0.
- Each plan read the group once more than necessary. It is now read again only if it has changed.
- About 71 kB of the JavaScript is not used on the first page. Most of it is React and the router, so splitting the application's own code would gain little.

## Not worth it

- **Reusing the search arrays.** They are nearly all of the memory that requests allocate, but collecting them took about 5% of the time under full load.
- **A faster graph build.** The time is spread over many small steps, and the cache avoids nearly all builds.
- **Parallel searches**, for the reasons above.

## Limits of these figures

- One laptop, one seed for each network, and timetables that are regular in ways that real ones are not.
- Clients on the same machine have no network delay, and compete with the backend for the processor.
- The workload repeats dates, buffers and groups. With less in common, the cache helps less.
- Six results had an interval wider than 15% because of other programs or differences between JVMs. Each was measured once more, and the second result is used, whatever it was.

## Repeat the measurements

```bash
scripts/benchmark.sh PlanBenchmark -p stations=300 -p people=8 -prof gc
```

All engine benchmarks together take about an hour:

```bash
scripts/benchmark.sh -prof gc -rf json -rff result.json
```

Exact counts and memory, without timing:

```bash
BENCHMARK_MAIN=com.lasttrainhome.routing.GraphReport scripts/benchmark.sh
```

The load test needs Docker and [k6](https://k6.io), and uses its own ports and database:

```bash
K6=k6 STAGE_SECONDS=30 scripts/load-test.sh result.json
```

Interactions in the browser:

```bash
scripts/e2e.sh --config benchmarks
```

[`benchmarks/results`](../benchmarks/results) has every measured iteration of the engine and the load test's figures. `python3 benchmarks/report.py tables` prints the tables from them.
