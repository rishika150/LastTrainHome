# Timetable data status

Checked on 27 December 2026.

**Decision: use the synthetic timetable, labelled "Simulation mode · Sample timetable".** None of the Delhi feeds found meets the requirements below for scheduled results. This does not affect the engine or the user flow.

## What was found

| | Official DMRC feed | Community copy | India Metro feed |
|---|---|---|---|
| Source | [Delhi Transport Stack](https://delhi.transportstack.in/data-services/datadetails/2) | [ethanc8/delhi-gtfs](https://github.com/ethanc8/delhi-gtfs) | [reclaimchennai/India_GTFS](https://github.com/reclaimchennai/India_GTFS/tree/main/delhi) |
| Availability | Listed as open and free. The terms require users to state their identity and intended use. Download not attempted | Public on GitHub | Public on GitHub |
| Freshness | Version 1, last updated 2 December 2024 | Calendar ended 31 December 2025 | States 7 December 2026 to 7 December 2027 |
| Licence | "LicenceAgreement1.0.pdf", **not read** | None stated | States ODbL, citing OpenStreetMap for stations and track |
| Main problem | Service dates and licence unconfirmed | Expired, and no permission stated | Unofficial, and some lines have only approximate frequencies |

The old page, `otd.delhi.gov.in/data/staticDMRC/`, now redirects to the Transport Stack home page.

## Licensing

- The portal's [terms of use](https://delhi.transportstack.in/termsofuse) allow accurate reproduction of portal material with acknowledgement, but refer to each dataset's own licence for data use.
- A [2026 hackathon project](https://github.com/Solafune-Inc/transport-stack-hackathon-2026-submission) says the Transport Stack agreement v1.0 forbids redistributing raw datasets on their own. That is second-hand and concerns bus data, but it is reason enough not to commit a Delhi archive.
- The India Metro feed's ODbL statement covers OpenStreetMap content. It does not clearly establish permission for the operators' timetables.

## Compatibility with our importer

From small metadata files and the first and last lines of the community copy's `stop_times.txt`. No archive was downloaded or fully validated.

| Observation | Effect |
|---|---|
| Exact arrival and departure times to the second, `Asia/Kolkata` | Suits the event-based engine |
| 262 stops, 12 routes; weekday, Saturday and Sunday calendars | Size is manageable; no holiday exceptions |
| No `transfers.txt`; major interchanges such as Rajiv Chowk are one stop with no platforms | Interchange walks would have to be assumed and labelled |
| `direction_id` was blank in the sampled trips | Direction must come from stop order |
| India Metro feed uses `frequencies.txt` with `exact_times=0` for some lines | These cannot give exact connections and will be rejected, so coverage would be incomplete |

The India repository says the expired DMRC times still match the current pattern. We have not verified that, and expired calendars will not be extended.

## Before Delhi results can be enabled

- [ ] Read the official licence and confirm permission for use and redistribution
- [ ] Obtain the official archive and record its source, access date and SHA-256
- [ ] Confirm that its service dates cover the dates offered to users
- [ ] Record station coverage and transfer assumptions
- [ ] Pass full import validation
- [ ] Check selected routes by hand against the source

The official download requires users to state their identity and intended use. Development continues on the synthetic timetable meanwhile.
