# Sample timetables

Simulation data with fictional stations. Nothing here describes real trains.

| File | Purpose |
|---|---|
| `park-lake/` and `park-lake.zip` | The eight-trip example |
| `park-lake-ninth-trip/` and `.zip` | The same trips plus Park 20:10 → North 20:50 |
| `expected-results.json` | Expected answers, derived from the timetable without running any code |
| `verify_fixtures.py` | Lists every journey and compares the best with those answers |
| `build_zips.py` | Rebuilds the ZIPs after a timetable edit |
| `build_city.py` and `city-lines.zip` | A larger network with changes, platforms, weekends and trains after midnight, for trying out the application |

The folders are the editable source. The ZIPs are what the application will import. The verifier rejects a ZIP that no longer matches its folder.

Assumptions:

- Trains run daily from 1 January to 31 December 2027. The examples use Friday 15 January 2027.
- GTFS requires coordinates, so stations have placeholder positions in the Atlantic Ocean. Do not show them as geography.
- Each trip has its own route, because no train continues through Park or Lake.
- Station access walks are zero and the examples allow direct trains only.
- `reservedMinutes` is the time a person's window loses to travel: waiting before and after the trains, plus the ride.
