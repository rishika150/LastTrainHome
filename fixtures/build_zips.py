"""Pack each fixture folder into a GTFS ZIP. Run again after editing a timetable."""
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent

for name in ("park-lake", "park-lake-ninth-trip"):
    with zipfile.ZipFile(HERE / f"{name}.zip", "w", zipfile.ZIP_DEFLATED) as archive:
        for source in sorted((HERE / name).glob("*.txt")):
            # A fixed timestamp stops unchanged data from producing a different ZIP.
            entry = zipfile.ZipInfo(source.name, date_time=(2027, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(entry, source.read_bytes())
    print(f"wrote {name}.zip")
