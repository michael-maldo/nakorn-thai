# Restaurant Settings UI

The existing Restaurant Scheduling Fragment presents a header and refresh action, a timezone card, a weekly opening-hours card, and the existing closed-dates section. Closed-date management remains available, including its editor and versioned operations.

Weekly hours are grouped Monday through Sunday. A day with no configured windows is marked Closed; each actual window has a compact reusable row with its own Edit and Remove actions. Times remain restaurant-local values and seconds are displayed when present. Closing earlier than opening is marked as next day. The new layout uses Material surfaces, restrained outlines and the existing theme. Cards are arranged vertically to remain usable within the sidebar-reduced content width.

The editable IANA timezone remains the backend-provided value. Save is enabled only for a changed, valid zone, and still requires the existing confirmation and versioned server update. The existing add/edit form, native time and date pickers, closed-date editing, draft retention, session checks and discard confirmation remain in place. Mutations retain their existing duplicate suppression, conflict handling and authoritative reload requirement after uncertain outcomes. Remove confirmation identifies the affected window or closed date.

Reusable row: `item_restaurant_window.xml`. The screen layout is `fragment_restaurant_scheduling.xml`. The ViewModel and repository remain responsible for validation and authenticated requests.

## Verification and limitations

The debug build, unit test task and lint passed. On Samsung SM-X210, the first connected run passed 10 of 14 tests; failures included the overnight text assertion, time-picker recreation, unsaved navigation after recreation, and requested orientation. The overnight assertion was updated for locale-specific AM/PM and its focused rerun passed. The other failures have not been resolved: the device did not reach the requested orientation, and the two recreation cases need further investigation. Tests use fake schedule responses; no live restaurant settings are changed. The form remains an inline editor rather than the requested add/edit dialog. The current design uses a single-column card layout rather than a landscape side-by-side arrangement. Full portrait, landscape, font-scaling and screenshot comparison remain subject to physical-device verification.
