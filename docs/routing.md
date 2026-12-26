# Routing graph

The router turns the trains available on a travel date into a graph of events, then runs Dijkstra's algorithm forwards from a person's start or backwards from their deadline. Each search answers for every station.

## Events and edges

A hop is one train travelling between two consecutive stops. It has two vertices: **wait**, on the platform as the train departs, and **arrive**, on board as it reaches the next stop.

| Edge | From | To | Boardings |
|---|---|---|---|
| Board | Wait | Arrive of the same hop | +1 |
| Stay | Arrive | The same train's next arrive | 0 |
| Change | Arrive | The first wait at that station at or after the arrival | 0 |
| Wait | Wait | The next wait at that station | 0 |

An edge's weight is the time between its two events, so it is never negative. The number of changes is the number of boardings minus one.

An arrival links to one departure, found by binary search. Later departures are reached through wait edges, so edges grow in line with hops and not with pairs of trains.

## Why one number per event is enough

A search limited to a number of changes could keep a separate state for every event and every number of boardings. This router keeps only the fewest boardings for each event.

**Forwards.** Suppose two paths reach the same event, one with fewer boardings.

1. An event happens at one moment, so both paths arrive at the same time.
2. Both have the same legal ways to continue. An arrive vertex belongs to one train at one stop. At a wait vertex, any change of train is already complete, so everyone there can take the same departures.
3. Any continuation allowed for the path with more boardings is therefore allowed for the other, and ends at the same time with fewer boardings.

The path with more boardings can be dropped.

**Backwards.** The number kept is the fewest boardings needed from the event to home. Every path that reaches the event can use any continuation from it, so the one with the fewest boardings is always at least as good.

This does not mean one result per station is enough. Reaching a station later with fewer boardings can be the only way to stay within the limit. Those are different events, so both are kept.

## When the argument stops holding

It depends on legal continuations being decided by the event alone. These rules would break it, and need extra vertices or must be rejected:

- a transfer rule between two particular trips or routes, because a wait vertex does not record the previous train;
- a limit that builds up along the journey, such as total walking time;
- a rule against boarding a particular train again.

Interchange times that depend on the arrival and departure platforms keep it valid, provided each platform has its own waiting line and the walk is part of the change edge. The same is true of stops where boarding or getting off is not allowed.

The reader rejects transfer rules, platforms and boarding restrictions at present, so none of these cases can reach the graph.

## Avoiding false shortcuts

There is no vertex for simply being at a station. Station results are read from the finished search and are never used as a starting point within it, so a path cannot pass through one to avoid an interchange.

## Current limit

Changing trains takes no time in the graph. Until interchange times are added, the meeting planner continues to use direct trains only.
