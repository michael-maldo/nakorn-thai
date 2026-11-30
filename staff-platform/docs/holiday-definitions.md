# Holiday Definitions

Restaurant Settings includes a calendar-definition card independent of opening hours and closed dates.
Definitions do not alter opening hours, ordering, pickup, or reservations. Only an ADMIN session may
read or change them. The backend is authoritative; each successful mutation is followed by a list
reload. If a write or its reload has an uncertain outcome, reload before retrying.

Calendar dates are stored as dates, not UTC instants. Annual definitions repeat their month/day
endpoints. A period may cross New Year once, but must be shorter than a calendar cycle. If either
endpoint is 29 February, the occurrence is skipped in a year where that endpoint does not exist.
Movable holidays must be entered as one-time definitions.

Duplicate identity is a case-insensitive trimmed name, recurrence, and the same date endpoints.
For annually recurring definitions, anchor years are ignored; for one-time definitions, full dates
are compared. Notes and active state do not distinguish duplicates. Different named definitions
and overlapping periods are allowed.

The staff API is `/api/staff/restaurant/holidays`: GET lists, POST creates, PUT /{id} updates,
and DELETE /{id}?version={version} removes. Updates and removals require the latest version.
The POST/PUT body contains `name`, `startDate`, `endDate`, `recurrence` (`ONE_TIME` or
`ANNUAL`), `notes`, `active`, and for updates `version`.
