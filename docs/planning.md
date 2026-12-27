# Choosing where to meet

For every station and person, the router gives the earliest arrival and the latest departure that still gets them home. The group can meet from the last arrival until the first departure. A station that someone cannot reach, or cannot get home from, is left out.

## Ranking

1. The longest meeting.
2. The smallest **reserved time** for whoever reserves the most.
3. The fewest changes of train for the whole group.
4. The station ID, so that the same request always gives the same answer.

```text
reserved time = (arrival − available from) + (home station deadline − departure)
```

Reserved time is the part of a person's window that the meeting cannot use. It includes waiting and time to spare at the home station, so it is at least the time spent travelling. The two are equal when nobody waits for a first train or arrives before the deadline. Fairness only separates meetings of equal length, and never shortens one.

At most three stations are returned. Ranking uses times and changes from the searches, and journeys are built only for the stations that are shown.

## When no station works

| Outcome | Meaning |
|---|---|
| `DATE_NOT_COVERED` | The timetable says nothing about the date |
| `NO_SERVICE` | The date is covered, but no train starts on it, and nobody could ride one of the night before or the next morning in their window |
| `UNREACHABLE` | No station can be used by everyone |
| `NO_SHARED_TIME` | Everyone can use a station, but never at the same time |
| `TOO_SHORT` | Everyone can meet, but for less time than requested |

The result shows the closest station and who limits it. For `TOO_SHORT` it also gives the exact shortfall. For `UNREACHABLE` it names each person without whom the others would share a station.

When `complete` is false, someone's window reaches a date without a timetable. The reason then describes what the timetable shows, not what is possible.

## Suggested changes

A suggestion moves one person's start earlier or deadline later, in steps of 5 minutes up to 30. The plan is calculated again for each one. The two smallest that work are returned, at most one for each person and time. When several are the same size, the order of the request decides.

A window that grows never makes the best meeting shorter, because every journey that was possible still is. So the largest change is tried first, and if it fails the smaller ones are skipped.

A suggestion stays on the travel date, keeps the window within 24 hours and does not begin to rely on a date without a timetable.

**Example.** Trains leave M at 11:20 and 11:45. The second reaches home at 12:05, five minutes after the deadline. Moving the deadline by 5 minutes makes the meeting 25 minutes longer.

## Missed connections

For each journey home that is shown, every change is tested separately. The rides before it went as planned and the next train is missed. The router then looks for the earliest way home from there.

- The missed train cannot be boarded there, and nothing that leaves before it can be caught.
- The walk, the buffer and prohibited changes still apply.
- The changes already made count towards the person's limit.

If nothing reaches home by the deadline, the result says so. It gives no probability, because the timetable does not say how often trains are late.

## Cost

L is the number of train hops, D the most platforms at one station, P the number of people and S the number of stations.

| Step | Extra work |
|---|---|
| Ranking | O(PS + S log S) |
| Each missed connection | One search, O(DL log L) |
| Suggestions, only when nothing works | Two searches for each window tried, and at most 14 windows for each person |

All of it uses the same graph.
