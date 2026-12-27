"""Build a larger fictional timetable, city-lines.zip, for trying out the application.

Park and Lake has only direct trains. This network adds changes of train, separate
platforms, published and missing walking times, weekend service and trains after
midnight. Every place, line and time in it is invented.

Run: python3 fixtures/build_city.py
"""
import zipfile
from pathlib import Path

LINES = {
    "HARBOUR": ("Harbour Line", "C2413B", ["Lighthouse", "Fish Market", "Old Pier", "Clocktower", "Mint Street",
                                          "Central Library", "Brickworks", "Eastgate"]),
    "GARDEN": ("Garden Line", "2F7D4F", ["Botanic Garden", "Rose Street", "Clocktower", "Assembly Hall", "Lotus Court",
                                        "Stadium", "Hilltop", "North Ridge"]),
    "UNIVERSITY": ("University Line", "B8690B", ["University", "Hostel Road", "Lotus Court", "Museum",
                                                "Central Library", "Canal Road", "South Depot"]),
    "AIRPORT": ("Airport Link", "2C5F9E", ["Airport", "Cargo Road", "Stadium", "Museum", "Old Pier"]),
}
# Minutes between stops, minutes between trains, and the first and last departure of a weekday.
TIMING = {
    "HARBOUR": (3, 8, "05:30", "23:50"),
    "GARDEN": (3, 10, "05:40", "23:40"),
    "UNIVERSITY": (4, 10, "05:35", "23:35"),
    "AIRPORT": (6, 15, "05:00", "24:00"),
}
DWELL_SECONDS = 30
# Walking times in seconds. The other interchanges have none on purpose, so the application must assume one.
WALKS = {"Clocktower": 150, "Central Library": 240, "Museum": 120}
FIRST_DATE, LAST_DATE = "20261201", "20271231"
FILE = Path(__file__).resolve().parent / "city-lines.zip"


def code(name):
    return name.upper().replace(" ", "_")


def seconds(clock):
    hours, minutes = clock.split(":")
    return int(hours) * 3600 + int(minutes) * 60


def clock(value):
    return f"{value // 3600:02}:{value % 3600 // 60:02}:{value % 60:02}"


def tables():
    """Return the text of every file in the feed."""
    lines_at = {}
    for line, (_, _, stations) in LINES.items():
        for station in stations:
            lines_at.setdefault(station, []).append(line)

    stops = ["stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station,platform_code"]
    platforms = {}
    for station, lines in lines_at.items():
        # Placeholder positions in the Atlantic Ocean, because GTFS requires some. Nothing draws them.
        stops.append(f"{code(station)},{station},10.0,-30.0,1,,")
        for index, line in enumerate(lines):
            for direction in (0, 1):
                number = index * 2 + direction + 1
                platforms[station, line, direction] = f"{code(station)}_{number}"
                stops.append(f"{code(station)}_{number},{station},10.0,-30.0,0,{code(station)},{number}")

    trips = ["route_id,service_id,trip_id,direction_id"]
    times = ["trip_id,arrival_time,departure_time,stop_id,stop_sequence"]
    for line, (_, _, stations) in LINES.items():
        ride, gap, first, last = TIMING[line]
        for service, interval in (("WEEKDAY", gap), ("WEEKEND", gap + 5)):
            for direction in (0, 1):
                route = stations if direction == 0 else stations[::-1]
                # The two directions are offset, so that trains do not all meet at the same moment.
                start = seconds(first) + direction * 180
                while start <= seconds(last):
                    trip = f"{line}_{service}_{direction}_{clock(start)[:5].replace(':', '')}"
                    trips.append(f"{line},{service},{trip},{direction}")
                    now = start
                    for sequence, station in enumerate(route, 1):
                        times.append(f"{trip},{clock(now)},{clock(now + DWELL_SECONDS)},"
                                     f"{platforms[station, line, direction]},{sequence}")
                        now += DWELL_SECONDS + ride * 60
                    start += interval * 60

    return {
        "agency.txt": ["agency_id,agency_name,agency_url,agency_timezone",
                       "SIM,Last Train Home Simulation,https://example.com/last-train-home,Asia/Kolkata"],
        "feed_info.txt": ["feed_publisher_name,feed_publisher_url,feed_lang,feed_start_date,feed_end_date,feed_version",
                          f"Last Train Home synthetic fixture,https://example.com/last-train-home,en,{FIRST_DATE},{LAST_DATE},city-lines-1"],
        "calendar.txt": ["service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date",
                         f"WEEKDAY,1,1,1,1,1,0,0,{FIRST_DATE},{LAST_DATE}", f"WEEKEND,0,0,0,0,0,1,1,{FIRST_DATE},{LAST_DATE}"],
        "routes.txt": ["route_id,agency_id,route_long_name,route_type,route_color"]
                      + [f"{line},SIM,{name},1,{color}" for line, (name, color, _) in LINES.items()],
        "transfers.txt": ["from_stop_id,to_stop_id,transfer_type,min_transfer_time"]
                         + [f"{code(station)},{code(station)},2,{walk}" for station, walk in WALKS.items()],
        "stops.txt": stops, "trips.txt": trips, "stop_times.txt": times,
    }


def main():
    with zipfile.ZipFile(FILE, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, rows in sorted(tables().items()):
            # A fixed timestamp stops unchanged data from producing a different ZIP.
            entry = zipfile.ZipInfo(name, date_time=(2027, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(entry, "\n".join(rows) + "\n")
    print(f"wrote {FILE.name}")


if __name__ == "__main__":
    main()
