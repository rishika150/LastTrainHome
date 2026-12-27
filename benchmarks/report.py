"""Turn JMH results into a small CSV file, and CSV files into the tables of docs/benchmarks.md.

python3 benchmarks/report.py collect result.json... > benchmarks/results/baseline.csv
python3 benchmarks/report.py tables
"""
import csv
import json
import sys
from pathlib import Path

RESULTS = Path(__file__).resolve().parent / "results"
PARAMETERS = ["stations", "shape", "people", "maxChanges", "scenario", "threads"]
COLUMNS = ["benchmark", *PARAMETERS, "callers", "mode", "score", "error", "unit", "allocated_bytes", "p50", "p95", "p99", "iterations"]


def collect(files):
    """A result in a later file replaces the same one in an earlier file, for measurements that were repeated."""
    rows = {}
    out = csv.DictWriter(sys.stdout, COLUMNS, lineterminator="\n")
    out.writeheader()
    for file in files:
        for result in json.loads(Path(file).read_text()):
            metric = result["primaryMetric"]
            allocated = [value["score"] for name, value in result.get("secondaryMetrics", {}).items() if name.endswith("gc.alloc.rate.norm")]
            sampled = result["mode"] == "sample"
            row = {name: result.get("params", {}).get(name, "") for name in PARAMETERS}
            row |= {
                "benchmark": ".".join(result["benchmark"].split(".")[-2:]), "callers": result["threads"], "mode": result["mode"],
                "score": f"{metric['score']:.4g}" if metric["score"] < 1000 else f"{metric['score']:.1f}",
                "error": f"{float(metric['scoreError']):.3g}", "unit": metric["scoreUnit"],
                "allocated_bytes": round(allocated[0]) if allocated else "",
                # Every measured iteration of every fork. Sampled times would be thousands, so only their percentiles stay.
                "iterations": "" if sampled else " | ".join(" ".join(f"{value:.4g}" for value in fork) for fork in metric["rawData"]),
            }
            if sampled:
                row |= {name: f"{metric['scorePercentiles'][key]:.4g}" for name, key in (("p50", "50.0"), ("p95", "95.0"), ("p99", "99.0"))}
            rows[tuple(row[name] for name in ["benchmark", *PARAMETERS, "callers"])] = row
    out.writerows(rows.values())


def read(name):
    with open(RESULTS / f"{name}.csv", newline="") as file:
        return list(csv.DictReader(file))


def find(rows, benchmark, **wanted):
    found = [row for row in rows if row["benchmark"].endswith("." + benchmark) and all(row[key] == str(value) for key, value in wanted.items())]
    assert len(found) == 1, f"{benchmark} {wanted}: {len(found)} results"
    return found[0]


def milliseconds(row):
    value = float(row["score"]) / (1000 if row["unit"].startswith("us") else 1)
    error = float(row["error"]) / (1000 if row["unit"].startswith("us") else 1)
    if value < 0.001:
        return "under 0.001"
    digits = 0 if value >= 100 else 1 if value >= 10 else 2 if value >= 1 else 3
    return f"{value:,.{digits}f} ± {error:,.{digits}f}"


def ratio(before, after):
    value = float(before["score"]) / float(after["score"])
    return f"{value:.1f}×" if value < 20 else f"{value:.0f}×"


def table(title, header, rows):
    print(f"\n{title}\n\n| {' | '.join(header)} |\n|{'---|' * len(header)}")
    for row in rows:
        print(f"| {' | '.join(str(cell) for cell in row)} |")


def tables():
    before, after = read("baseline"), read("final")
    parts = [("readAndValidate", "Import and validation"), ("buildGraph", "Graph, both days"), ("forwardSearch", "Forward search"),
             ("reverseSearch", "Reverse search"), ("missedConnection", "Missed connection"), ("buildJourney", "Building a journey")]
    for stations in (50, 150, 300, 500):
        table(f"Parts of a request, {stations} stations, ms", ["Operation", "Before", "After", "Faster", "Allocated before", "Allocated after"], [
            (label, milliseconds(find(before, name, stations=stations)), milliseconds(find(after, name, stations=stations)),
             ratio(find(before, name, stations=stations), find(after, name, stations=stations)),
             *(f"{int(find(rows, name, stations=stations)['allocated_bytes']) / 1e6:,.2f} MB" for rows in (before, after)))
            for name, label in parts])
    table("Complete plans without a cache, ms", ["Stations", "People", "Request", "Before", "After", "Faster"], [
        (stations, people, scenario, milliseconds(one), milliseconds(two), ratio(one, two))
        for stations in (50, 150, 300, 500) for people in (2, 4, 8) for scenario in ("EVENING", "TOO_LONG")
        for one, two in [[find(rows, "plan", stations=stations, people=people, scenario=scenario, maxChanges=2, shape="DENSE") for rows in (before, after)]]])
    table("Other workloads, 300 stations, 4 people, ms", ["Network", "Changes", "Request", "Before", "After", "Faster"], [
        (shape, changes, scenario, milliseconds(one), milliseconds(two), ratio(one, two))
        for shape, changes, scenario in (("SPARSE", 2, "EVENING"), ("SPARSE", 2, "TOO_LONG"), ("DENSE", 2, "OVERNIGHT"), ("DENSE", 1, "EVENING"), ("DENSE", 3, "EVENING"))
        for one, two in [[find(rows, "plan", stations=300, people=4, scenario=scenario, maxChanges=changes, shape=shape) for rows in (before, after)]]])
    table("What the cache has, 300 stations, ms", ["People", "Request", "Nothing", "Graph", "All but one person", "Everything"], [
        (people, scenario, *(milliseconds(find(after, name, people=people, scenario=scenario))
                             for name in ("emptyCache", "graphCached", "afterOneChange", "everythingCached")))
        for people in (2, 4, 8) for scenario in ("EVENING", "TOO_LONG")])
    table("Search strategies, ms", ["Stations", "People", "One for each station", "One for all", "Faster"], [
        (stations, people, milliseconds(one), milliseconds(two), ratio(one, two))
        for stations in (50, 150, 300, 500) for people in (2, 4, 8)
        for one, two in [[find(after, name, stations=stations, people=people) for name in ("oneSearchForEachStation", "oneSearchForAllStations")]]])
    table("Searches for eight people, 300 stations", ["Requests at once", "Threads in the pool", "Mean, ms", "p95, ms", "Groups per second"], [
        (row["callers"], row["threads"].replace("0", "none"), milliseconds(row), f"{float(row['p95']):.1f}", round(1000 * int(row["callers"]) / float(row["score"])))
        for row in after if row["benchmark"].endswith("searchForGroup") and row["people"] == "8"])
    loads = {name: json.loads((RESULTS / f"load-{name}.json").read_text())["levels"] for name in ("before", "after")}
    table("API under load", ["Users", "Plans/s before", "Plans/s after", "Refused before", "Refused after", "Unexpected failures"], [
        (one["users"], one["plansPerSecond"], two["plansPerSecond"], one["answers"]["busy"], two["answers"]["busy"],
         one["answers"]["unexpected"] + two["answers"]["unexpected"]) for one, two in zip(*loads.values())])
    table("Answers with four users, ms", ["Request", "Version", "Count", "p50", "p95", "p99"], [
        (action, version, values["count"], values["p50"], values["p95"], values["p99"] or "too few")
        for action in ("plan_first", "plan_again", "plan_changed", "plan_too_long", "create", "join", "update")
        for version, levels in loads.items() for level in levels if level["users"] == 4 for values in [level["actions"][action]]])
    with open(RESULTS / "counts.csv", newline="") as file:
        table("Work for a group of eight", ["Stations", "Searches, each", "Searches, all", "Events settled, each", "Events settled, all"], [
            (row["stations"], f"{int(row['searches_each']):,}", row["searches_all"], f"{int(row['settled_each']):,}", f"{int(row['settled_all']):,}")
            for row in csv.DictReader(file)])


if __name__ == "__main__":
    if sys.argv[1:2] == ["collect"]:
        collect(sys.argv[2:])
    elif sys.argv[1:] == ["tables"]:
        tables()
    else:
        sys.exit(__doc__)
