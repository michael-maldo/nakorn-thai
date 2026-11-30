# Home Page integration

## Reference investigation

- React: `frontend/src/domains/menu/pages/HomepageSettingsPage.jsx` and `frontend/src/staff-pwa-proto/features/menu/pages/HomepageSettingsPage.jsx`; API client: `frontend/src/domains/menu/api/menuApi.js`; styles: `frontend/src/styles/globals.css` (`.homepage-collection-choices`, `.homepage-collection-order`).
- React initially reads settings, maintains an ordered selected-ID draft and compares it with the saved IDs. Selecting appends, deselecting removes; up/down swaps adjacent entries. At 20 entries unchecked choices are disabled. Non-published choices are marked hidden publicly. Save and Cancel require a dirty draft; Refresh and navigation guard unsaved changes. A 409 requires refresh.
- React's main app links to `#home`; its PWA prototype links to the website root in a new tab. Android must open a verified configured website in a browser rather than assume an API host is a public website.
- Backend: `HomepageMenuController`, `HomepageMenuHandler`, `HomepageMenuRequest`, `MenuHomepageSettingsJpaEntity`, and migration `V28__configure_homepage_menu_collections.sql`.
- ADMIN-only `GET /api/staff/menu/homepage` returns `{version: number, collectionIds: UUID[], collections: [{id: UUID, name: string, status: string}]}`. Choice order is backend collection displayOrder then ID; selected IDs retain their persisted order.
- ADMIN-only `PUT /api/staff/menu/homepage` takes `{version, collectionIds}` and returns the authoritative Settings response. Version is required and non-negative; IDs are unique, existing, non-null and at most 20. Stale version returns 409. Writes require a fresh token from `GET /api/staff/menu/csrf`; use the existing authenticated transport.
- `GET /api/menu/homepage` is the public rendering API, not needed by the Android editor. Backend returns only published configured collections; the public frontend controls the first four displayed dishes. No menu publication or availability updates are made by these settings.
- Persistence uses one versioned settings row and an ordered collection-ID element table. Empty IDs intentionally hide the showcase.

## Android implementation

- `features/homepage/HomePageApi.java` strictly maps version, ordered UUIDs and choices. It rejects malformed or duplicate data rather than inventing an empty selection.
- `HomePageRepository.java` uses `SessionManager.authorized`, the existing bearer/cookie transport, menu CSRF and a session-incarnation guard immediately before requests. No network client or endpoint was added.
- `HomePageViewModel.java` owns the saved baseline, ordered draft, 20-item limit, moves, dirty state, pending operations and errors. It blocks duplicate requests and ignores stale responses after session changes. Save adopts the authoritative response. A conflict or uncertain write requires Refresh before another save; Cancel still restores the last known baseline.
- `HomePageFragment.java`, `fragment_home_page.xml` and `homepage_strings.xml` provide one native tablet-friendly screen. The existing Settings → Home Page item (`settings.homePage`) is mapped in `MainActivity`; the existing sidebar and unsaved-navigation guard are reused.
- Refresh and shell/back navigation ask before discarding a draft. Sign-out and session revocation immediately clear protected state, following the existing shell's security behavior. Cancel never writes. The public browser action obtains `businessWebsiteUrl` from the existing ADMIN `GET /api/staff/restaurant/configuration` SETTINGS response and opens its configured HTTPS URL externally. If missing or invalid, it explains that Business Settings must be configured; it does not assume the backend origin is the public site.
- Loading failures do not create a fake empty configuration. A 401/403 clears protected state; the session manager handles revalidation. Error messages avoid response bodies and credentials.

React uses an anchor to `#home` in the main app and `/` in the prototype; Android opens the configured business website in a separate browser, leaving the draft intact. Android uses native checkboxes and buttons and switches the action row to a vertical layout at narrower content widths. Android does not reproduce public dish rendering.

## Verification

- `:app:assembleDebug`, `:app:testDebugUnitTest`, and `:app:lintDebug`: passed; 387 unit tests passed with no skips, including 21 Home Page ViewModel/API tests, 4 HTTP/CSRF tests, and 4 session authorization tests. Lint completes with project warnings.
- Six `HomePageUiTest` instrumentation scenarios and their in-memory repository compile, covering navigation, selection/order, Save/Cancel, empty selections, failures, dirty guards, rotation, flyout and logout. **They have not executed.**
- `:app:connectedDebugAndroidTest` for HomePageUiTest failed with `No connected devices!`. The available API 37 emulator terminated with SIGSEGV while booting under four configurations, including software graphics and acceleration disabled. No physical tablet was connected.
- Authenticated React and Android screenshots could not be captured; visual parity is based on source inspection and is not verified.
- Automated tests use fake or local MockWebServer responses; no live configuration writes were made.

## Manual verification

On a connected tablet or emulator, sign in with an ADMIN account against a non-production backend. Open Settings → Home Page; select and reorder collections, check first/last button boundaries and the 20-choice limit, cancel, then refresh with and without edits. Rotate with a dirty draft, try sidebar and Back navigation and verify the discard prompt. On a non-production backend, save and verify persistence after refresh, then clear all selections and save. Configure the Business Settings website URL and verify View home page opens the public site in a browser. Check portrait and landscape, collapsed sidebar flyout, conflict and offline recovery. Do not use production data for these mutation checks.

## Changed Android files

Created `features/homepage/{HomePageApi,HomePageRepository,HomePageState,HomePageViewModel,HomePageFragment}.java`, `fragment_home_page.xml`, `homepage_strings.xml`, Home Page unit/HTTP/authorization tests and instrumentation fake/UI tests. Modified `MainActivity.java`, `StaffPlatformApplication.java` and the instrumentation-only `TestStaffApplication.java`. The reference repository was read only.
