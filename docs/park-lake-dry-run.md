# Park and Lake by hand

A and B want to meet, then each get home on time. For every station we need two times per person:

- the **earliest** they can arrive;
- the **latest** they can leave and still get home.

The group can start when the last person arrives, and must end when the first person has to leave:

```text
start = largest earliest-arrival
end   = smallest latest-departure
time together = end − start
```

A is free at West from 18:00 and must reach North by 20:45. B is free at East from 18:10 and must reach South by 21:00.

## Example 1: 75 minutes requested

**Park**

| Person | Train there | Arrives | Train home | Must leave | Gets home |
|---|---|---|---|---|---|
| A | West 18:05 | 18:20 | Park 20:00 | 20:00 | 20:35 |
| B | East 18:15 | **18:30** | Park 20:15 | 20:15 | 20:55 |

Start = max(18:20, 18:30) = 18:30, set by B. End = min(20:00, 20:15) = 20:00, set by A. Together: **90 minutes**.

**Lake**

| Person | Train there | Arrives | Train home | Must leave | Gets home |
|---|---|---|---|---|---|
| A | West 18:10 | 18:25 | Lake 19:55 | **19:55** | 20:35 |
| B | East 18:20 | **18:40** | Lake 20:10 | 20:10 | 20:45 |

Start = 18:40, end = 19:55. Together: **75 minutes**.

Both meet the minimum. Park wins because 90 is more than 75. No other station works: A and B cannot both reach any of them by direct train.

**Reserved travel time** is the part of a person's window that is not available at the station:

| Station | A | B | Largest |
|---|---|---|---|
| Park | (18:20 − 18:00) + (20:45 − 20:00) = 20 + 45 = 65 | (18:30 − 18:10) + (21:00 − 20:15) = 20 + 45 = 65 | 65 |
| Lake | 25 + 50 = 75 | 30 + 50 = 80 | 80 |

It only breaks ties between equal durations, so it does not decide this example. A's 65 minutes at Park includes 50 minutes on trains (15 + 35). The other 15 are waiting or spare time.

## Example 2: a longer minimum

- **90 requested:** Park has exactly 90, so it qualifies. Lake does not.
- **95 requested:** nothing qualifies. Park is closest, 5 minutes short. Changing one person's window by up to 30 minutes does not help, because no earlier or later train exists to use the extra time.

## Example 3: a ninth train

Add Park 20:10 → North 20:50 and request 95 minutes. A still cannot use it, because 20:50 is after 20:45. The answer is still 90 minutes, 5 short.

Move A's deadline to 20:50. A can now leave at 20:10 and B at 20:15, so the end becomes 20:10. From 18:30 that is **100 minutes**.

A's deadline moved by 5 minutes, but the meeting grew by 10. Trains leave at fixed times, so the gain depends on the next train.

## Example 4: B is late

With the original eight trips, B is free at 18:16 instead of 18:10. B's only train to Park left at 18:15, so Park is **unreachable**. B can still catch the 18:20 to Lake, and Lake still gives 18:40 to 19:55, **75 minutes**. B's reserved time there drops to 24 + 50 = 74.

An application that still recommends Park here is showing an old answer.
