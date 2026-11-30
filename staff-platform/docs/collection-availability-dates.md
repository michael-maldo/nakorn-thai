# Collection availability dates

## Scope

Settings → Restaurant Menu → Collections → Collection Details → Availability remains the same screen. The section order is unchanged: effective availability, collection availability dates, daily cutoff, collection schedule timezone, Save availability / Cancel changes.

The raw UTC text fields are replaced with optional start/end checkboxes and native date/time picker buttons. Unchecking a boundary removes that restriction. Checking a previously unset boundary initially selects the current restaurant-local date/time, rounded to the minute; the selected value is visible and editable before Save. Toggling an existing boundary off and back on restores its exact value.

The screen shows the backend-reported restaurant timezone, inclusive-start/exclusive-end explanation, and a readable period summary.

## Date and timezone behavior

- Existing collection DTO fields and endpoints are unchanged: `startsAt` and `endsAt` are UTC instants or null.
- The backend catalog row's `restaurantTimezone` determines display and interpretation. Neither the device timezone nor the separately editable collection schedule `timezone` is substituted.
- Saved instants are converted to restaurant-local values only for display. UTC conversion occurs using the explicitly resolved zone offset.
- An unchanged instant retains its original draft representation and full nanosecond precision. The existing API serializer continues to produce ISO UTC instants with that precision.
- Native time pickers edit hours and minutes. Existing seconds and fractional seconds remain intact and are visible in the time control and summary.
- Start is inclusive and end is exclusive; when both are set, end must be strictly later in **instant** order. Comparing wall-clock times would be incorrect during a repeated hour.
- A daylight-saving gap is rejected inline without shifting the user's time.
- A daylight-saving overlap requires choosing the first or second occurrence, labelled with its UTC offset on the same screen. A loaded saved instant already identifies its occurrence.
- Missing/invalid restaurant timezone never falls back to the device zone. Date restrictions cannot be saved until the timezone is available or the restrictions are unset.
- A malformed saved timestamp is shown as an error instead of crashing the screen.
- Reloading after a restaurant timezone change re-renders the same authoritative UTC instants in the new zone; it does not reinterpret their instants.

This change does not calculate effective availability, change restaurant hours, edit collection schedule rules, or change daily-cutoff semantics.

## Implementation

- `CollectionAvailabilityDates`: retained local draft, optional boundaries, offset resolution, UTC conversion, range validation, precision preservation.
- `RestaurantMenuViewModel`: owns the date draft, publishes LiveData updates, includes unresolved edits in dirty detection, validates before existing versioned saves, resets on Cancel/reload/session termination, and rejects stale picker callbacks using the form revision and session guard.
- `CollectionAvailabilityControls`: same-screen checkboxes/buttons/summary and inline overlap choices. Its child DialogFragment creates only native DatePickerDialog / TimePickerDialog instances, restored by FragmentManager.
- `MenuEditorForm`: inserts and re-renders the controls in the existing availability section.
- XML strings: section title, labels, explanations, summaries and offset choices.

No API, repository, authentication, navigation, or backend changes are required.

## Automated verification

Executed on 17 November 2026:
- `:app:assembleDebug`: passed.
- `:app:testDebugUnitTest`: 358 tests passed; no failures or skips. This includes 19 new date-conversion/DST tests and 8 new ViewModel tests.
- `:app:lintDebug`: passed (warnings remain in the project).
- `:app:connectedDebugAndroidTest` with 24 selected RestaurantMenuUiTest methods: 24 passed on API 37 emulator configured at 1200×1920 / 240 dpi. The three new availability UI tests cover optional dates, both orientations, native picker restoration, retained precision, fake save, Cancel and DST offset choice/error handling. Existing menu, collection schedule, sidebar/flyout, session and image-control regressions also passed.
- Portrait and landscape fixture screenshots inspected visually; controls fit without horizontal clipping.
- `git diff --check`: passed.

The pre-existing `invalidPricePreservesInputAndProducesNoWrite` UI method was excluded because it previously stalled this emulator. Its JVM validation regression passes; this run does not claim the excluded UI method passed. No physical Samsung tablet installation or manual backend save was performed.

Files added: CollectionAvailabilityDates.java, CollectionAvailabilityControls.java, CollectionAvailabilityDatesTest.java and this document.
Files updated for this task: MenuEditorForm.java, RestaurantMenuViewModel.java, menu_parity.xml, RestaurantMenuViewModelTest.java and RestaurantMenuUiTest.java. Existing unrelated uncommitted changes were preserved.

All Android UI tests use TestStaffApplication and FakeMenuRepository. No live backend settings mutations, printer operations, emails or payments are performed.

## Manual checks

Use a non-production environment for any actual save.

1. Open a collection's Availability section. Confirm the five sections remain in order.
2. With both boundaries unset, confirm the unrestricted summary and hidden picker buttons.
3. Enable only start, only end, then both. Pick dates and times; confirm restaurant timezone and the period summary.
4. Choose end equal to or before start. Confirm an inline error and no successful save.
5. Load a saved timestamp with seconds/fractional seconds. Open and confirm a picker without changes; verify the value remains exact. Cancel edits and verify the saved baseline returns.
6. Rotate in both directions, including with a native picker open; confirm draft and picker state survive.
7. For Australia/Melbourne, 4 October 2026 at 02:30 is a gap; 5 April 2026 at 02:30 occurs twice. Confirm gap rejection and explicit UTC+11:00 / UTC+10:00 choices.
8. Change the collection schedule timezone: availability dates must still use restaurant time. After a separate restaurant timezone change and reload, the same saved UTC instants must display in the new restaurant zone.
9. Confirm daily cutoff, collection schedules, sidebar/flyout navigation, Save and Cancel still work.
