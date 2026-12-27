# Backend

One Spring Boot application keeps groups in PostgreSQL and the timetable in memory.

## Run it for development

The [README](../README.md) starts the complete application in containers. To work on the backend, run only the database there. You need Java 21, Docker and a `.env` with a password, as in `.env.example`.

```bash
docker compose up -d --wait database
```

```bash
cd backend && set -a && . ../.env && set +a && ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The local settings use `fixtures/city-lines.zip`, a fictional network with four lines. `TIMETABLE_FILE` chooses another file.

The API is at `http://localhost:8090/api`, and it can be tried out at `http://localhost:8090/swagger-ui.html`. The tests start their own database, so they need only Docker:

```bash
cd backend && ./mvnw test
```

## Packages

| Package | Contents |
|---|---|
| `transit`, `routing`, `planning` | The engine. It uses no framework, and a test checks that |
| `groups` | The rules for groups, their storage, and planning for a group |
| `timetable` | Imports the configured timetable at the start and on request |
| `security` | Credentials, CSRF, CORS, and limits on rate and size |
| `api` | Addresses, request and response bodies, errors and request logging |

## Data

```text
meeting_group 1 ── 0..8 group_member
      │                      │ 0..1
      └── 1..9 access_grant ─┘
```

- `meeting_group` has the settings, the state, the revision and the time it expires.
- `group_member` has one person's stations and times. Eight numbered slots make a ninth member impossible.
- `access_grant` says which credential gives which access. Deleting a member deletes their grant.

Times are minutes from midnight in Asia/Kolkata on the travel date, and moments are `timestamptz`. Plans are not stored.

## Addresses

| Request | Who | Purpose |
|---|---|---|
| `GET /api/csrf` | Anyone | Returns the CSRF token, and sets its cookie |
| `GET /api/dataset`, `GET /api/stations` | Anyone | The timetable and its stations |
| `POST /api/groups` | Anyone | Create a group and become its host |
| `POST /api/groups/{id}/invitation/preview` | With the invitation | See the group's settings before joining |
| `POST /api/groups/{id}/members` | With the invitation, or the host | Join |
| `GET /api/groups/{id}` | Host and members | Read the group |
| `PUT /api/groups/{id}/members/{memberId}` | That member | Change their details |
| `DELETE /api/groups/{id}/members/{memberId}` | That member or the host | Leave or remove |
| `PUT /api/groups/{id}/settings` | Host | Change the settings |
| `POST /api/groups/{id}/invitation` | Host | Replace the invitation |
| `POST /api/groups/{id}/close` | Host | Close the group |
| `POST /api/groups/{id}/recommendations` | Host and members | Plan the meeting |

`/v3/api-docs` describes the bodies. Every error is a problem document with a `code`, a sentence and the request ID. Each ride names its line with its colour, the station it runs towards, and the platforms, where the timetable has them. A meeting that cannot happen is a normal answer with status 200, not an error.

## Access

1. Creating a group sets the host's credential in a cookie, and returns a link such as `https://…/join#<group>.<secret>`.
2. The part after `#` never leaves the browser by itself. The page sends the secret in the body when joining, and it allows nothing else.
3. Joining sets the member's own credential in a cookie.

A credential has 256 random bits, and only its hash is stored. The cookie is `HttpOnly`, `Secure`, `SameSite=Strict` and limited to the group's own address. Every request that changes something also needs the CSRF token: copy the `XSRF-TOKEN` cookie into the `X-XSRF-TOKEN` header. Only `GET /api/csrf` makes a token, so requests that a page sends at the same time cannot leave it with two different ones.

There are no accounts. Someone who loses their cookie cannot get it back. A member can join again under another name, and the host can remove the old entry. A host who loses it cannot manage the group any more.

## Changes at the same time

Every change locks the group's row and then checks access, expiry, closing and the revision in the same transaction. So changes to one group happen one after another, and a check cannot become untrue before the change is saved.

- Clients send the revision they saw in `If-Match`. If it is no longer current, the answer is 409 with `STALE_REVISION`, and they load the group again.
- Joining needs no revision, because two people joining do not conflict. The lock still protects the last place.
- Every change to the settings or the members raises the revision.

Planning does not hold a lock, a transaction or a database connection:

1. Read the group and its revision in a short transaction.
2. Take the current timetable and calculate, using graphs and searches from the cache.
3. Check access and the revision again. If the group changed, the answer is 409 and not an outdated plan.

The result names the revision and the timetable version it was calculated from.

## Cache

Building a graph takes far longer than using it, and people who change one thing ask again soon. So the application keeps graphs, and the searches made on each of them.

| Kept | Found by |
|---|---|
| Graph | Travel date, buffer, and whether it includes the whole next day |
| Search on that graph | Direction, station, start and end of the time window, and limit on changes |

- **A new timetable** gets a new cache, and both become current in the same step. So nothing from an old timetable can be used with a new one. The old cache is garbage collected with its timetable, after the last request that uses it.
- **Privacy:** the cache holds stations, times and trains, but no names, members or groups. Plans are not kept.
- **Memory:** `router-cache.max-size` limits all graphs and searches together. A graph takes the space for its searches from the start, so that searches added later cannot go beyond the limit. Sizes are estimates. For large graphs they were close to measured ones, and for small graphs up to a third too high.
- **The same request at the same time:** one request does the work, and the others wait for its result.
- Whatever has not been used for ten minutes is removed.

[benchmarks.md](benchmarks.md) has the measurements behind this.

## Expiry

A group ends 48 hours after it was created, and every request checks that. A job deletes expired groups every 15 minutes with everything about their members. Repeating it is harmless.

## Deploying it

`compose.yaml` is meant for one machine and listens only on localhost. To offer it to others, put a proxy with HTTPS in front of port 8095, and set these in `.env`:

```text
FRONTEND_URL=https://your-address
SECURE_COOKIES=true
```

- The proxy in front has to replace `X-Forwarded-For`, and nginx has to trust it (`set_real_ip_from`). Otherwise all visitors share one rate limit.
- Containers run as ordinary users with a read-only file system. Only the database keeps data, in a volume.
- The backend may use 1 GB, of which the cache takes up to 256 MB.
- Diagnostics cannot be reached from outside the container: `docker compose exec backend wget -qO- http://127.0.0.1:8091/actuator/metrics`.
- Flyway updates the database when the backend starts.

This setup has not been run on a public server.

## Operating it

| Setting | Purpose |
|---|---|
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | The database |
| `FRONTEND_URL` | Used in invitation links |
| `WEB_SECURECOOKIES` | `true` unless set. The application refuses to start with `false` when `FRONTEND_URL` is not on localhost |
| `TIMETABLE_FILE`, `TIMETABLE_MODE`, `TIMETABLE_LABEL`, `TIMETABLE_SOURCE` | The timetable and its identity |
| `TIMETABLE_PERMISSION` | Required for `SCHEDULED` data |
| `TIMETABLE_ASSUMED_WALKING_SECONDS` | Allowed only for `SIMULATION` |
| `ROUTERCACHE_MAXSIZE` | Memory for the cache, 256 MB by default. It should be at most a quarter of the heap |
| `WEB_ALLOWED_ORIGINS` | Only if the frontend has another origin |
| `SERVER_FORWARD_HEADERS_STRATEGY` | Set to `native` behind a trusted proxy, or every visitor shares one rate limit |

- A request waits up to 5 seconds for a database connection, 10 for a lock and 15 for a statement. After that the transaction is undone and the answer is 503 with `DATABASE_UNAVAILABLE`.
- When it is stopped, the application finishes the requests that are running, for at most 20 seconds.
- `/livez` and `/readyz` are public and say only `UP` or `DOWN`. The application starts without a timetable, but is not ready until one is imported.
- Health details, metrics and the timetable refresh are on port 8091, which listens only on the machine itself. `router.cache.requests`, `router.cache.evictions` and `router.cache.size` show whether the cache is large enough. `curl -X POST localhost:8091/actuator/timetable` imports the configured file again.
- Logs are JSON with a request ID. They contain address patterns, times, outcomes and dataset versions, but no names, credentials or group IDs.
- Creating is limited to 10 requests a minute for one address, using invitations to 30, and planning to 20 for one person and 200 for one address. Four plans can run at once. The counts are kept in memory, so each copy of the application has its own.
