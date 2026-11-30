# Restaurant Scheduling integration

## Reference implementation and investigation

The reference repository was inspected read-only. No backend, frontend, database, environment or production schedule was changed.

Active React route: `/#/staff/restaurant`.

- `frontend/src/domains/restaurant/pages/RestaurantSchedulePage.jsx`: initial GET in an effect; initializes timezone from `settings.timezone`; independent timezone form, opening-window editor and closed-date editor. Each mutation is followed by a complete schedule read. Reload clears editors. Cancel closes the current editor without a request. Errors leave unsaved values available. The obsolete/prototype screen is not the implementation reference.
- `frontend/src/domains/restaurant/api/restaurantApi.js`: bearer from identity state, identity-aware fetch, same-origin cookies, no-store reads, CSRF fetch before every mutation. Decodes 204 as no body and other successful responses as JSON.
- `backend/src/main/java/au/com/nakornthai/restaurant/openinghours/OpeningHoursController.java`: existing endpoints below.
- `OpeningHoursRequest.java`: validated request records.
- `OpeningHoursHandler.java`: independent transactional saves, version comparison, named-zone validation, whole-second/time inequality validation, duplicate-date rejection, nullable trimmed reason, audit records.
- `restaurant/infrastructure/JpaRestaurantRepository.java`: settings row is the shared schedule lock. Reads hours ordered by weekday, display order, opening time and UUID; closed dates ordered by date.
- `RestaurantSettingsJpaEntity`, `OpeningHoursJpaEntity`, `ClosedDateJpaEntity`: existing persistence; inherited audit/version fields. No new tables.
- `restaurant/domain/RestaurantSchedule.java`: authoritative availability and daylight-saving rules.
- `shared/security/SecurityConfig.java`: `/api/staff/restaurant/**` requires ADMIN, including CSRF. Existing CSRF protection remains enabled.

No screenshot attachment was available in this conversation. The native form follows the actual React behavior and the written tablet layout requirements.

## Existing API contracts

All paths below are relative to the configured HTTPS backend origin.

| Method | Endpoint | Request / response |
| --- | --- | --- |
| GET | `/api/staff/restaurant/csrf` | CSRF token with `headerName` and `token` |
| GET | `/api/staff/restaurant/schedule` | `{settings, hours:[], closedDates:[]}` |
| PUT | `/api/staff/restaurant/settings` | `{timezone, version}`; saved settings entity |
| POST | `/api/staff/restaurant/hours` | window fields; 201 and created window |
| PUT | `/api/staff/restaurant/hours/{uuid}` | window fields + version; saved window |
| DELETE | `/api/staff/restaurant/hours/{uuid}?version={version}` | 204, no body |
| POST | `/api/staff/restaurant/closed-dates` | closure fields; 201 and created closure |
| PUT | `/api/staff/restaurant/closed-dates/{uuid}` | closure fields + version; saved closure |
| DELETE | `/api/staff/restaurant/closed-dates/{uuid}?version={version}` | 204, no body |

`settings` includes timezone and version; Android intentionally maps only these fields. Other settings (such as ordering pause) are not overwritten.

Window fields: `dayOfWeek` (1 Monday … 7 Sunday), `opensAt`, `closesAt` (ISO local time, whole seconds), `active` (boolean), `displayOrder` (non-negative Java int), `version` (existing records). UUID identifies existing rows. Create omits version; update and delete preserve the loaded version.

Closure fields: `closedDate` (ISO local date), optional `reason` (maximum 500 characters), version for edits/deletes. Backend trims the reason and converts blank to null. Duplicate dates return 409. Android handles null reasons as empty display text.

Timezone: exact named IANA ID, at most 64 characters, validated against the backend JVM's available zone IDs. Android validates against its available IDs for immediate feedback; the backend remains authoritative and timezone database versions can differ.

There is no batch save. A successful mutation is followed by GET schedule, as in React. Each mutation uses the version of the affected row, including deletes. Concurrent changes, including other settings updates sharing the settings entity, may cause 409.

## Scheduling semantics

Android does not calculate customer availability, create booking instants, convert wall-clock times to UTC, or substitute the device timezone. It sends local times and dates unchanged to the same Spring Boot API used by React.

- Opening is inclusive and closing exclusive.
- Closing earlier than opening means the next calendar day. Midnight closing is supported.
- Equal endpoints are invalid; fractional seconds are rejected.
- Multiple windows per weekday are supported. **Overlapping windows are allowed** by the existing handler and availability is the union of active windows. Android adds no overlap rejection.
- A weekday with no active windows is closed.
- An overnight window belongs to its starting weekday; Sunday can spill into Monday.
- Closed dates are checked against the restaurant-local date before any opening window. A closed Tuesday blocks Tuesday's portion of Monday night. A closed Monday does not itself block Tuesday's portion; Tuesday's closure controls that date.
- The backend evaluates an instant using the configured restaurant ZoneId. During Melbourne's repeated DST hour both offsets are evaluated using their local wall-clock time.
- For customer local booking requests, backend `requestedInstant` rejects DST gaps and overlaps rather than silently resolving them. This management screen does not submit booking requests or reproduce that algorithm.
- Weekly times around DST remain local recurring times. No fixed UTC offset or 24-hour-duration approximation is introduced.

Existing backend `RestaurantScheduleTest` covers inclusive/exclusive boundaries, overnight/week wrap, closures/spillover, local rather than UTC dates, device/JVM timezone independence and Melbourne DST. These tests were inspected as rule evidence, not claimed as executed Android tests. Backend integration tests require a separately configured test database; this task does not run or modify that repository.

## Files created or modified

Created:
- `app/src/main/java/dev/techlabs/staffplatform/features/restaurantscheduling/RestaurantSchedulingApi.java`
- `RestaurantSchedulingRepository.java`, `RestaurantSchedulingViewModel.java`, `RestaurantSchedulingState.java`, `RestaurantSchedulingFragment.java` in the same package.
- `app/src/main/res/layout/fragment_restaurant_scheduling.xml`
- `app/src/main/res/values/strings_scheduling.xml`
- `app/src/test/java/dev/techlabs/staffplatform/features/restaurantscheduling/RestaurantSchedulingApiTest.java`, `RestaurantSchedulingViewModelTest.java`, `SchedulingFixtures.java`
- `app/src/test/java/dev/techlabs/staffplatform/identity/data/RestaurantSchedulingAuthorizationTest.java`, `RestaurantSchedulingHttpTest.java`
- `app/src/androidTest/java/dev/techlabs/staffplatform/RestaurantSchedulingUiTest.java`
- `app/src/androidTest/java/dev/techlabs/staffplatform/auth/FakeRestaurantSchedulingRepository.java`
- This document.

Modified:
- `MainActivity.java`: route the existing destination.
- `StaffPlatformApplication.java`: repository factory.
- `identity/data/AuthBackend.java`, `identity/data/HttpAuthBackend.java`, `shared/network/ProtectedApi.java`: existing authenticated client's guarded DELETE support.
- `androidTest/.../auth/TestStaffApplication.java`: inject only the in-memory test repository.

No authentication policy, printer authorization, business/PayPal/SMTP implementation, build configuration, sidebar renderer or backend file was modified.

## Android architecture

Package: `features/restaurantscheduling`.

- `RestaurantSchedulingApi`: immutable snapshot/window/closure mapping and exact request construction; strict local date/time and UUID parsing.
- `RestaurantSchedulingRepository`: asynchronous boundary and production Backend adapter. Uses existing `SessionManager.authorized`, protected GET/PUT/POST and narrowly added protected DELETE on the shared client. Rechecks session before the authoritative reload.
- `RestaurantSchedulingViewModel`: snapshot, timezone draft, single entry editor draft, section expansion, pending request, validation/error status and request-generation guards.
- `RestaurantSchedulingState`: immutable observable view state.
- `RestaurantSchedulingFragment`: XML form rendering, native date/time pickers, row actions, discard/delete/timezone confirmation DialogFragments and existing navigation guard.

`StaffPlatformApplication.restaurantScheduling()` supplies the real repository. Fake repositories exist only in test source sets.

## UI and navigation

The existing dynamic `settings.restaurants` (“Restaurant Settings”) destination now opens Restaurant Scheduling directly. No placeholder items were removed, no separate sidebar was introduced, and no renderer, flyout, selection or expansion logic was changed.

The screen has a bounded 880dp scrollable form, three expandable sections and vertically arranged controls. It remains inside the existing shell. Controls and actions wrap naturally in narrow content; there is no wide table to clip in portrait.

- Timezone uses a validated native text input, configured-zone display, dedicated save and reinterpretation confirmation.
- Opening windows display weekday, exact seconds, next-day indication, active status and display order; generic edit/remove actions.
- Add/edit uses an inline tablet form. A weekday selector, time pickers, optional direct whole-second entry, active checkbox and display order preserve all backend fields.
- Time pickers change hours/minutes while preserving existing seconds; no silent rounding.
- Closed-date form uses local date input, native date picker, and reason. The picker's initial date is computed in the configured restaurant timezone; it is not saved until explicitly selected.
- Delete always requires confirmation. Lists change only after successful mutation and authoritative reload.
- Loading/pending operations disable mutations and duplicate requests. Backend errors retain drafts.
- Cancel entry closes the editor without a write. Reload or navigation with unsaved drafts requires confirmation. Timezone has its own save action. As in React, a successful mutation or explicit reload adopts the full authoritative snapshot and resets unsaved timezone/editor values.
- Section state, non-sensitive drafts and pending work live in the Fragment ViewModel and survive rotation. Confirmation intent is in DialogFragment arguments. Process-death draft persistence is deliberately not implemented; authoritative data is reloaded.
- Existing authentication removes protected content immediately on logout; navigation confirmation does not block session invalidation.

## Authentication, CSRF and failures

Every read and mutation uses the existing verified ADMIN session key and bearer transport. There is no local role override, credential, new login or second HTTP client. Cookies and CSRF use the existing origin-bound client. DELETE fetches the same CSRF token, pins the existing header policy and rechecks authorization immediately before sending.

Session changes clear snapshot/drafts and invalidate pending generation tickets. SessionManager rejects old-session operations/results; the ViewModel independently rejects stale completions. 401/403 clear protected screen state and follow existing session invalidation/refresh behavior.

There is no automatic mutation retry. A network failure, incomplete post-write reload, 5xx or conflict requires a fresh authoritative reload before further mutations. Messages explain that the write may already have completed. Validation failures preserve input for correction. No optimistic local-only schedule changes are used.

## Verification

Executed on 17 November 2026:

| Check | Result |
| --- | --- |
| `./gradlew :app:assembleDebug` | Passed |
| `./gradlew :app:testDebugUnitTest` | 239 tests passed; 50 new scheduling tests |
| `./gradlew :app:lintDebug` | Passed, 0 errors / 76 warnings; includes existing library lint-check compatibility warnings |
| `ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest` | 67 passed / 0 failed / 0 skipped on Medium Phone API 37 (Android 17) |
| Scheduling instrumentation | All 14 tests passed |
| Existing UI regression | All 53 tests passed: Business 9, PayPal 9, SMTP 13, sidebar 6, printer 6, authentication 9, application context 1 |
| `git diff --check` | Passed; no staged changes |
| Physical Samsung Tab A9+ | Not executed: connected SM-X210 was Dozing/non-interactive |
| Live backend writes / backend database tests | Not executed; reference repository remains read-only |

The final combined Gradle invocation completed successfully. The first UI run found missing whitespace before the next-day indicator because Android trims unquoted resource whitespace. The resource was corrected with explicit quoting; the original assertion was retained. An authorization test also verified that a session revoked during mutation cannot trigger the follow-up schedule read; the repository now explicitly checks that boundary.

The 50 new JVM tests comprise API mapping/validation (12), ViewModel behavior (24), session authorization (5), and shared HTTP transport (9). Instrumentation covers display, timezone confirmation, window/closure CRUD, equality validation, cancel, failed-save draft preservation, rotation, Activity recreation, retained discard dialogs, restored native time picker/seconds, collapsed flyout routing, unauthenticated startup and logout.

New tests cover API mapping, timezone validation, all weekdays, midnight/overnight seconds, allowed overlap/multiple windows, versions/UUIDs, local dates and DST wall-clock preservation; ViewModel loading/errors, CRUD, drafts, cancel/reload, duplicate prevention, conflicts/uncertain outcomes, revocation/stale results; real shared HTTP against MockWebServer (bearer/CSRF/cookie/version, DELETE 204, revocation and no replay); and session-bound authorization with fake identity.

UI tests use an instrumentation-only in-memory scheduling repository. No real backend writes, orders, reservations, notifications, payments, printer commands or external provider diagnostics are performed.

## Manual verification (non-production backend only)

1. Configure the existing HTTPS backend for a test environment; sign in using an existing ADMIN test account. Do not create/reset real credentials.
2. Open Settings → Restaurant Settings. Confirm Restaurant Scheduling title and timezone match React.
3. Confirm all existing rows, reasons, active flags, display orders and second precision match the backend.
4. Expand/collapse sections; collapse the sidebar and open Restaurant Settings through the existing Settings flyout.
5. Rotate landscape/portrait with a new window draft, changed timezone and open confirmation dialog. Check retained values, scrolling and accessible actions.
6. In the controlled test environment only: add/edit normal, midnight and overnight windows; multiple/overlapping windows; inactive windows; and change display order. Equal endpoints must fail.
7. Cancel without saving and confirm no backend change. Save and Reload; compare with React.
8. Add/edit/remove a test closed date with confirmation. Verify restaurant-local values; use backend tests/availability service to check previous-day spillover precedence rather than device-local calculations.
9. Change timezone only after reviewing the confirmation. Restore the original test configuration explicitly.
10. Simulate a concurrent edit/409, unavailable backend and expired session. Ensure drafts remain on validation/network errors, uncertain mutations are not replayed, and logout removes protected content.
11. Verify Dashboard, Orders, Business Settings, PayPal, Email / SMTP and Printer navigation without running external diagnostics or physical printer jobs.

## Limitations

No live scheduling mutation or real backend persistence test was authorized/executed. DST availability and booking rules remain on the backend; Android coverage verifies representation preservation, not a second availability engine. Physical Samsung UI verification depends on an awake, unlocked tablet. Device/backend timezone database differences may require a backend-validated zone choice. No scheduling APIs or backend changes were required.
