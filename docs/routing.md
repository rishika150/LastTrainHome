# Routing graph

The router turns the trains available on a travel date into a graph of events, then runs Dijkstra's algorithm forwards from a person's start or backwards from their deadline. Each search answers for every station.

## Events and edges

A hop is one train travelling between two consecutive stops. It has two vertices: **wait**, on the platform as the train departs, and **arrive**, on board as it reaches the next stop.

| Edge | From | To | Boardings |
|---|---|---|---|
| Board | Wait | Arrive of the same hop | +1 |
| Stay | Arrive | The same train's next arrive | 0 |
| Change | Arrive | The first wait that can be caught on a platform of that station | 0 |
| Wait | Wait | The next wait on the same platform | 0 |

An edge's weight is the time between its two events, so it is never negative. The number of changes is the number of boardings minus one.

Links are found by binary search, one for each platform that can be reached. Later departures are reached through wait edges, so edges grow in line with hops and platforms, not with pairs of trains.

## Changing trains

A change is possible when

```text
departure ≥ arrival + walking time + group buffer
```

The buffer is the same for the whole group and is added once for each change. Boarding the first train and staying on a train need neither.

Walking times are decided for each ordered pair of platforms when the timetable is read, in this order:

1. a published rule for the two platforms, which may also prohibit the change;
2. a published rule for the whole station;
3. a reviewed time for the station;
4. an assumed time, three minutes by default, available only in simulations and marked as assumed.

Without any of these the timetable is rejected. So are rules for particular routes or trips, timed transfers and transfers between stations.

**Example.** Walking from platform 1 to platform 2 takes 3 minutes and the buffer is 2 minutes. A train arrives at platform 1 at 10:20. The 10:24 from platform 2 is missed and the 10:25 is caught.

Where passengers may not board, the wait vertex stays but has no board edge. Where they may not get off, the arrive vertex stays for passengers remaining on the train, but has no change edges and does not count as reaching the station.

## Why one number per event is enough

A search limited to a number of changes could keep a separate state for every event and every number of boardings. This router keeps only the fewest boardings for each event.

**Forwards.** Suppose two paths reach the same event, one with fewer boardings.

1. An event happens at one moment, so both paths arrive at the same time.
2. Both have the same legal ways to continue. An arrive vertex belongs to one train at one stop. At a wait vertex, any walk is already complete, so everyone there can take the same departures.
3. Any continuation allowed for the path with more boardings is therefore allowed for the other, and ends at the same time with fewer boardings.

The path with more boardings can be dropped.

**Backwards.** The number kept is the fewest boardings needed from the event to home. Every path that reaches the event can use any continuation from it, so the one with the fewest boardings is always at least as good.

This does not mean one result per station is enough. Reaching a station later with fewer boardings can be the only way to stay within the limit. Those are different events, so both are kept.

## When the argument stops holding

It depends on legal continuations being decided by the event alone. These rules would break it, and need extra vertices or must be rejected:

- a transfer rule between two particular trips or routes, because a wait vertex does not record the previous train;
- a limit that builds up along the journey, such as total walking time;
- a rule against boarding a particular train again.

The reader rejects such transfer rules, and the other two are not part of the design.

Rules that depend on the arrival and departure platforms keep it valid. They are applied on the change edge, which leaves an arrive vertex that knows its train and platform. Merging by station instead would be wrong. Suppose one passenger reaches platform 1 at 10:00 and needs eight minutes to platform 2, while another reaches platform 2 at 10:02 and needs one. Only the second can board there at 10:05, although the first arrived at the station earlier.

## Avoiding false shortcuts

There is no vertex for simply being at a station. Station results are read from the finished search and are never used as a starting point within it, so a path cannot pass through one to avoid an interchange. Each platform has its own line of wait vertices and no edge joins two lines, so a prohibited change cannot be made by waiting or by way of a third platform.

## Choosing between equal journeys

Going out, the router prefers the earliest arrival and then the fewest changes. Going home, it prefers

1. the latest departure from the meeting;
2. the fewest changes;
3. the earliest arrival home;
4. a fixed order of events, so the same request always gives the same answer.

The third rule matters. Searching backwards reaches the trains nearest the deadline first, so without it a journey could wait two hours for the last train when an earlier one was available. The arrival home depends only on the rest of the journey after an event, so keeping the earliest one for each event is as safe as keeping the fewest boardings.

## Ending a search early

Events leave the queue in the order of their time, so the first event that a passenger can use at a station is also the best one for that station. A search ends when every station has one, instead of when the time window ends. A search after a missed connection wants only the way home, and ends there. If a station cannot be reached, for example because of the limit on changes, the search still has to look at the whole window.

The queue is a binary heap of numbers. An entry's elapsed time, boardings, time to spare and event are packed into one `long`, most important first, so one comparison of numbers decides the order:

```text
elapsed time (18 bits) | boardings (3) | reversed time to spare (18) | event (24)
```

No step along an edge makes the elapsed time, the boardings or the third part smaller. So when an event leaves the queue with its best values, nothing that is still waiting can improve it. That also holds for edges that take no time, such as a train that leaves at the very second when the walk to it ends: the order then depends on the boardings, which such an edge can only raise.

A search over V events and E edges takes O((V + E) log E) time. V is twice the number of train hops, and an arrival has at most one change edge for each platform of its station. The rest is memory in proportion to V.

Eighteen bits hold the 172,800 seconds of the longest window, two days. The router refuses longer windows and graphs with more than 16 million events, because either would spoil the order without any other sign.

## Trains that nobody can use

Much of a graph would be the trains of the next day, and an evening never needs them. The planner says how late anyone may travel, including the half hour that a suggestion can add, and trains that start later are left out. This cannot change a result, because no search goes beyond its deadline. A train that starts in exactly that second is kept, because GTFS allows it to reach the next stop in the same second.

## Building journeys

During a search, every event has a link to the neighbouring event on its best path. Afterwards only the paths of the stations are kept, which is a few kilobytes instead of an array as large as the graph. A station's path is its whole journey. A board edge starts a ride, stay edges extend it, and the gap between two rides is a change.

In a change, walking is the minimum time between the platforms and waiting is the rest, including the group's buffer. A journey's duration is its time on trains plus walking plus waiting.

The planner ranks stations using times alone, and builds journeys only for those that qualify.

## Assumptions

Walks between a station's entrance and its platforms are taken as zero, because no timing for them is available. A meeting is assumed to start when the last person's train arrives and to end when the first person's train leaves.
