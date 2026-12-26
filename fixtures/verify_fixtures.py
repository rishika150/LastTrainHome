"""Check the Park and Lake fixtures without using any routing engine.

The timetable is small enough to list every possible journey, so this script
does that and picks the best by comparison. It is deliberately naive: it exists
to catch mistakes in expected-results.json and, later, in the Java engine.

Run: python3 fixtures/verify_fixtures.py
"""
import csv
import io
import json
import sys
import zipfile
from datetime import date
from pathlib import Path

HERE = Path(__file__).resolve().parent
RELAXATION_STEPS = range(5, 31, 5)


def seconds(text):
    hours, minutes, secs = map(int, text.split(":"))
    return hours * 3600 + minutes * 60 + secs


def clock(value):
    return f"{value // 3600:02}:{value % 3600 // 60:02}:{value % 60:02}"


def require(condition, message):
    if not condition:
        raise ValueError(message)


# ---- Reading and checking the timetable ----

def read_zip(name):
    """Return {file name: rows}, after checking the ZIP matches its folder."""
    tables = {}
    with zipfile.ZipFile(HERE / f"{name}.zip") as archive:
        sources = {path.name: path.read_bytes() for path in (HERE / name).glob("*.txt")}
        require(set(archive.namelist()) == set(sources), f"{name}.zip has different files; run build_zips.py")
        for file_name, content in sources.items():
            require(archive.read(file_name) == content, f"{name}.zip has an old {file_name}; run build_zips.py")
            tables[file_name] = list(csv.DictReader(io.StringIO(content.decode("utf-8")), strict=True))
    return tables


def unique_ids(rows, column):
    ids = [row[column] for row in rows]
    require(all(ids) and len(ids) == len(set(ids)), f"blank or repeated {column}")
    return set(ids)


def load_timetable(name, travel_date, expected_trip_count):
    """Validate IDs, references, dates and event order. Return {trip: [(stop, arrive, depart)]}."""
    tables = read_zip(name)
    agencies = unique_ids(tables["agency.txt"], "agency_id")
    stops = unique_ids(tables["stops.txt"], "stop_id")
    routes = unique_ids(tables["routes.txt"], "route_id")
    services = unique_ids(tables["calendar.txt"], "service_id")
    trips = unique_ids(tables["trips.txt"], "trip_id")
    require(len(trips) == expected_trip_count, f"{name} has {len(trips)} trips")
    require(all(row["agency_timezone"] == "Asia/Kolkata" for row in tables["agency.txt"]), "wrong timezone")
    require(all(row["agency_id"] in agencies for row in tables["routes.txt"]), "route has unknown agency")

    for trip in tables["trips.txt"]:
        require(trip["route_id"] in routes and trip["service_id"] in services, f"bad reference in {trip}")
    weekday = travel_date.strftime("%A").lower()
    day = travel_date.strftime("%Y%m%d")
    for service in tables["calendar.txt"]:
        require(service[weekday] == "1" and service["start_date"] <= day <= service["end_date"],
                f"{service['service_id']} does not run on {travel_date}")

    calls = {trip: [] for trip in trips}
    for row in sorted(tables["stop_times.txt"], key=lambda row: int(row["stop_sequence"])):
        require(row["trip_id"] in trips and row["stop_id"] in stops, f"bad reference in {row}")
        calls[row["trip_id"]].append(
            (row["stop_id"], seconds(row["arrival_time"]), seconds(row["departure_time"])))
    for trip, visits in calls.items():
        require(len(visits) >= 2, f"{trip} needs at least two stops")
        require(all(arrive <= depart for _, arrive, depart in visits), f"{trip} leaves before arriving")
        require(all(a[2] < b[1] for a, b in zip(visits, visits[1:])), f"{trip} runs backwards in time")
    return stops, calls


# ---- Listing journeys ----

def journeys(calls, station, ready_at, max_changes, used=()):
    """Yield every (destination, first departure, final arrival, trips) from a station.

    A trip is never boarded twice, so the search always finishes. Interchange walks
    are not modelled because the fixture has none.
    """
    if len(used) > max_changes:
        return
    for trip, visits in calls.items():
        if trip in used:
            continue
        for index, (stop, _, departs) in enumerate(visits):
            if stop != station or departs < ready_at:
                continue
            for destination, arrives, _ in visits[index + 1:]:
                yield destination, departs, arrives, [trip]
                for end, _, final, rest in journeys(calls, destination, arrives, max_changes, (*used, trip)):
                    yield end, departs, final, [trip, *rest]


def earliest_arrival(calls, person, station, max_changes):
    if person["origin"] == station:
        return person["availableFrom"], []
    found = [(arrives, len(trips), trips)
             for end, _, arrives, trips in journeys(calls, person["origin"], person["availableFrom"], max_changes)
             if end == station]
    return (min(found)[0], min(found)[2]) if found else None


def latest_departure(calls, person, station, max_changes):
    if person["home"] == station:
        return person["homeBy"], []
    found = [(-departs, len(trips), trips)
             for end, departs, arrives, trips in journeys(calls, station, 0, max_changes)
             if end == person["home"] and arrives <= person["homeBy"]]
    return (-min(found)[0], min(found)[2]) if found else None


# ---- Choosing a station ----

def evaluate(stops, calls, people, max_changes):
    """Return every mutually reachable station, best first, including short or negative overlaps."""
    options = []
    for station in sorted(stops):
        there = {name: earliest_arrival(calls, p, station, max_changes) for name, p in people.items()}
        back = {name: latest_departure(calls, p, station, max_changes) for name, p in people.items()}
        if None in there.values() or None in back.values():
            continue
        start = max(arrival for arrival, _ in there.values())
        end = min(departure for departure, _ in back.values())
        reserved = {name: there[name][0] - p["availableFrom"] + p["homeBy"] - back[name][0]
                    for name, p in people.items()}
        changes = sum(max(0, len(trips) - 1) for _, trips in [*there.values(), *back.values()])
        options.append({
            "order": (start - end, max(reserved.values()), changes, station),
            "seconds": end - start,
            "result": {
                "station": station, "start": clock(start), "end": clock(end), "minutes": (end - start) / 60,
                "startSetBy": [name for name in people if there[name][0] == start],
                "endSetBy": [name for name in people if back[name][0] == end],
                "reservedMinutes": {name: value / 60 for name, value in reserved.items()},
                "trips": {name: there[name][1] + back[name][1] for name in people},
            },
        })
    return sorted(options, key=lambda option: option["order"])


def relaxations(stops, calls, people, max_changes, minimum):
    """Find the smallest helpful change for each person and each end of their window."""
    found = []
    for name in people:
        for field, direction in (("availableFrom", -1), ("homeBy", 1)):
            for step in RELAXATION_STEPS:
                changed = {**people, name: {**people[name], field: people[name][field] + direction * step * 60}}
                options = evaluate(stops, calls, changed, max_changes)
                if options and options[0]["seconds"] >= minimum:
                    found.append({"person": name, "change": field, "byMinutes": step,
                                  "station": options[0]["result"]["station"],
                                  "minutes": options[0]["result"]["minutes"]})
                    break
    return sorted(found, key=lambda change: change["byMinutes"])[:2]


def solve(stops, calls, people, max_changes, minimum_minutes):
    minimum = minimum_minutes * 60
    options = evaluate(stops, calls, people, max_changes)
    qualifying = [option["result"] for option in options if option["seconds"] >= minimum]
    if qualifying:
        return {"outcome": "FEASIBLE", "ranking": qualifying[:3]}
    require(options and options[0]["seconds"] >= 0, "these fixtures always have some shared time")
    best = options[0]
    return {"outcome": "TOO_SHORT", "bestStation": best["result"]["station"],
            "bestMinutes": best["seconds"] / 60, "shortfallMinutes": (minimum - best["seconds"]) / 60,
            "relaxations": relaxations(stops, calls, people, max_changes, minimum)}


def main():
    plan = json.loads((HERE / "expected-results.json").read_text())
    travel_date = date.fromisoformat(plan["date"])
    timetables = {name: load_timetable(name, travel_date, count)
                  for name, count in (("park-lake", 8), ("park-lake-ninth-trip", 9))}
    eight, nine = timetables["park-lake"][1], timetables["park-lake-ninth-trip"][1]
    require({trip: nine[trip] for trip in eight} == eight, "the variant must only add a trip")
    print("PASS  timetable structure (8 trips and 9 trips)")

    failures = 0
    for scenario in plan["scenarios"]:
        people = {}
        for name, details in plan["people"].items():
            person = {**details, **scenario.get("overrides", {}).get(name, {})}
            people[name] = {**person, "availableFrom": seconds(person["availableFrom"]),
                            "homeBy": seconds(person["homeBy"])}
        stops, calls = timetables[scenario["timetable"]]
        actual = solve(stops, calls, people, plan["maxChanges"], scenario["minimumMinutes"])
        matches = actual == scenario["expected"]
        failures += not matches
        print(f"{'PASS' if matches else 'FAIL'}  {scenario['id']}")
        if actual["outcome"] == "FEASIBLE":
            for option in actual["ranking"]:
                print(f"      {option['station']} {option['start'][:5]}-{option['end'][:5]} "
                      f"= {option['minutes']:g} min, reserved {option['reservedMinutes']}")
        else:
            print(f"      best {actual['bestStation']} {actual['bestMinutes']:g} min, "
                  f"short by {actual['shortfallMinutes']:g}, changes that help: {actual['relaxations']}")
        if not matches:
            print(f"      expected {json.dumps(scenario['expected'])}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
