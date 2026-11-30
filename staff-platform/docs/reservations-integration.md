# Reservations integration

## Verified reference behavior

React `frontend/src/domains/reservation/pages/ReservationAdminPage.jsx` uses `reservationApi.js` and `restaurantApi.js`, with `StaffPresentation`, `staff-menu`, `staff-toolbar`, `order-queue` and `order-panel` styling. It first reads public `GET /api/restaurant/availability` and uses its configured IANA timezone to choose the current local date. It loads `GET /api/staff/reservations?date=YYYY-MM-DD`, in server order, and writes `PATCH /api/staff/reservations/{uuid}` using `GET /api/reservations/csrf`. Update body: `{version, status, staffNote}`; success is 204.

`ListReservationsController` returns reservation entities with ID, customerName, phone, email, phoneVerified, emailVerified, partySize, local requestedAt, notes, status, staffNote, updatedBy, createdAt, updatedAt and version. The server selects local dates without UTC conversion. Staff can add a note while changing status; the React screen has no separate booking creation, edit, or availability-check endpoint. Staff must check table availability manually: there is no table allocation or capacity calculation.

Allowed transitions are REQUESTED → CONFIRMED / DECLINED / CANCELLED and CONFIRMED → SEATED / NO_SHOW / CANCELLED. Backend permissions require ADMIN or FOH, with cancellation restricted to ADMIN. Final states have no actions. The backend uses a row lock plus version comparison; stale or invalid transitions return 409. Notes are required strings of at most 500 characters. No deposit flow was identified.

Confirmation, decline and cancellation enqueue backend notifications transactionally. SMS requires verified phone; a valid supplied email is independent of phone verification. Queuing is not delivery and either channel may fail or be delayed. SEATED and NO_SHOW do not enqueue these updates. `ReservationNotificationIntegrationTest`, `CreateReservationIntegrationTest` and frontend `reservationAvailability.browser.mjs` cover relevant behavior.

## Destination

The existing `reservations` sidebar item now opens `ReservationsFragment`. `ReservationsViewModel` retains the restaurant-local selected date and drafts across configuration changes and rejects responses after a date or ADMIN session change. `ReservationRepository` uses the shared `SessionManager` and protected HTTP transport. The transport narrowly allows the public availability read and reservation PATCH with the reservation CSRF token; it checks the session before dispatch and after CSRF acquisition. Screenshots are allowed on this screen for an authenticated ADMIN, as requested; booking data can therefore appear in captures.

The native screen provides the same booking fields, staff note and status actions. The backend remains authoritative; an ambiguous write or conflict requires refresh before another write. Notifications are exclusively backend-managed. No booking creation, automated table allocation, direct guest messaging, or deposit workflow was introduced.

## Native dashboard presentation

The page presents a compact refresh action, restaurant-local date control, and metrics computed from the complete date response. Total, Requested and Confirmed counts describe that date only; counts are hidden when the authoritative read fails. Cards distinguish booking time, guest, party size, text and color status, contact details, guest notes and the presence of staff notes. Reference IDs and staff-note editing are in a scrollable details dialog. Only transitions in the existing state machine appear, and each requires confirmation. Staff notes are submitted with the selected transition, matching the existing API.

An information dialog explains notification eligibility and that queueing is not delivery. The overview switches between three columns and one based on measured content width and font scale; booking cards remain in a single column. Dates use the backend timezone and the existing date-selection state. Existing session and conflict checks remain authoritative.

## Verification and limitations

`:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebugAndroidTest` passed. Nine new reservation-specific unit tests passed: transition/date validation (3), mocked HTTP and CSRF/conflict/revocation checks (3), and fake repository empty/failure/malformed-date/signed-out checks (3). Existing unit tests ran as part of the full task.

Two fixture-based Reservations UI tests passed on Samsung SM-X210: empty state, refresh and date picker; and a populated booking with status, count, details, staff note and confirmed fake update. The tests use a fake backend. No live reservations or notifications were affected. Portrait, landscape, enlarged-font and screenshot parity were not verified. The details dialog has vertically stacked transition buttons and has not been compared visually with React. Additional tests are needed for long content, every transition and conflict path, stale callbacks, and rotation/session changes at UI level. The detail dialog closes on recreation; the ViewModel retains its note draft for reopening.

## Manual verification

Use an isolated non-production backend and an authenticated ADMIN test account. Open Reservations, select a restaurant-local date, refresh and inspect empty and populated states. Check that a stale version blocks another update until refresh. Exercise each permitted transition only on synthetic bookings and verify queued notifications using a fake provider. Confirm date and layout behavior in both tablet orientations. Do not infer delivery from a queued status.

