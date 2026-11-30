# Timekeeping integration

## Backend investigation

The authoritative implementation is `backend/src/main/java/au/com/nakornthai/staff/timekeeping/{TimekeepingController,TimekeepingHandler,TimekeepingDtos}.java`, `shared/security/SecurityConfig.java`, identity `StaffUsersController` and database migrations V12 and V38. The existing native reference lives under `android-staff/app/src/main/java/au/com/nakornthai/staffapp/timekeeping`; backend tests include `TimekeepingApiTest` and `TimekeepingIntegrationTest`.

V12 requires an operational role ADMIN, FOH or BOH, and user DTO validation accepts only those roles. The security filter permits `GET /api/staff/timekeeping/me` and `/csrf` to those roles and reserves all other timekeeping endpoints to ADMIN. Handler clock-in/out additionally call `administrator(username)` and require a caller-supplied staffUserId. Therefore **role-free employee login and self clock-in/out are not supported**. StaffPlatform also verifies ADMIN in its existing session manager. No role bypass is introduced here.

Existing endpoints:
- ADMIN `GET /api/staff/timekeeping/entries?from={instant}&to={instant}&page={n}&size={1..100}`, optional staffUserId; response has entries, page, size, totalElements, completedSeconds, openShiftCount.
- Operational-role `GET /api/staff/timekeeping/me` provides only the caller's timesheet, with the same pagination and optional instant range.
- ADMIN `POST /clock-in` and `/clock-out` with `{staffUserId}`, server timestamps, and CSRF from `GET /api/staff/timekeeping/csrf`.
- ADMIN `POST /entries` and `PATCH /entries/{id}` permit audited manual entry/correction with reason; `GET /entries/{id}/audit` reads audit pages. The Android ADMIN screen now exposes these existing administrative operations.

Entries carry id, staffUserId, clockIn, clockOut, open, workedSeconds, createdBy, timestamps and version. The range selects shifts intersecting [from,to), with totals based on full completed durations, independent of pagination. Open shifts do not contribute completed seconds. V38 uses staff-row locks, exclusion constraints and one-open-shift uniqueness to prevent overlaps, and immutable audit rows. Clock operations have no idempotency key; uncertain outcomes require a safe read and must not be replayed automatically.

## Android implementation

The existing dynamic sidebar now exposes **Admin → Timekeeping**. `TimekeepingFragment`, `TimekeepingViewModel` and `TimekeepingRepository` provide an ADMIN-only date-filtered and paginated attendance view with employee identity, open/completed status, full completed durations and record details. The previous `settings.timekeeping` placeholder ID remains recognized for restored navigation state. Screenshots are allowed on this screen while the ADMIN session is active.

The repository resolves the authoritative restaurant timezone from `GET /api/restaurant/availability`, reads the existing staff identity list and calls the timesheet endpoint using the shared bearer/session transport. Date boundaries use `LocalDate.atStartOfDay` in that timezone; spring-forward and fall-back days are not assumed to last 24 hours. Session incarnation checks surround requests; the ViewModel discards state on logout/session change and ignores stale responses. Open shifts do not count toward completed hours. The selected period's totals include the entire duration of intersecting completed shifts, matching the backend contract.

No employee screen, self-service clock mutation or employee login was added: the current backend cannot authorize them. The existing app remains ADMIN-only, so FOH and BOH are also not newly enabled. The ADMIN screen exposes employee selection, clock-in/out, manual entries, versioned corrections and read-only paginated audit history. Only enabled employees can currently be selected. There is no payroll calculation or local attendance write.

## Administrative operations

Select an enabled staff account; the app reads an unfiltered per-employee timesheet's authoritative open-shift count before enabling Clock In or Clock Out. Both operations require confirmation and post `{staffUserId}`. Manual entries post `{staffUserId,clockIn,clockOut,reason}`; corrections patch `{version,clockIn,clockOut,reason}`. Empty correction clock-out is explicitly sent as JSON null and reopens a shift if the server permits it. Reasons are required, 1–1000 characters. Server timestamps are authoritative for live clock actions. Manual/correction inputs use ISO offset timestamps, validated against the configured restaurant zone; gaps and mismatched offsets are rejected and overlap offsets are explicit.

Each write is sent once with bearer and CSRF via the existing ADMIN session. Duplicate submissions are blocked; uncertain results and conflicts require an authoritative status read and refreshed attendance before proceeding. Version checks and overlap enforcement remain on the backend. Audit reads are read-only and paginated, showing action, actor, time, previous and new values, and reason.

## Dashboard UI and accessibility

The Timekeeping content area groups a period-scoped Attendance Overview, Manage Attendance, and Attendance Records. Reusable metric, shift and empty-state layouts provide labeled status icons, searchable employee selection, accessible actions, a date control, pagination and an inline retry. The Clocked In and Open Shifts cards both represent the backend's open-shift count for the selected period; neither claims to be a separate global current count. Recorded hours represent complete shifts only. A failed refresh retains previously loaded records with a stale-data warning and disables status-dependent actions until the employee status is verified again.

The layout responds to the measured content width rather than device width: metrics use two or four columns, and the management and records panels can appear side by side on wide content. Larger font scales and narrow widths favor stacked layouts and actions. Manual entries and corrections retain ISO-offset values and provide native date/time pickers; nonexistent local times are rejected and ambiguous daylight-saving times require an explicit offset. Audit events present readable previous and updated times instead of raw JSON. The authoritative employee status API returns an open-shift count, not a shift start, so the management panel does not invent a last clock-in time.

## Verification and gaps

`:app:assembleDebug`, `:app:testDebugUnitTest` and `:app:lintDebug` passed. Unit tests cover DST boundaries and overlaps, explicit-null corrections, validation, open versus completed shifts, server totals, malformed responses, bearer/CSRF handling, denied-session requests and conflicts. On Samsung SM-X210, eight focused instrumentation tests passed with fake sessions and synthetic attendance, covering navigation, recreation, employee search, clock confirmation, manual entry, correction, audit, empty and populated records, sidebar collapse, retry and date-picker access. The ninth test, requesting both orientations, was skipped because the device did not honor the requested Activity orientation. No production attendance records were modified.

Both orientations and enlarged-font layouts remain to be verified on a device that permits those settings; no screenshot comparison was performed. Further coverage is needed for pagination, asynchronous stale responses and concurrent refresh. The historical role-free self-service proposal in [timekeeping-backend-requirements.md](timekeeping-backend-requirements.md) is out of scope and not required for this ADMIN phase.
