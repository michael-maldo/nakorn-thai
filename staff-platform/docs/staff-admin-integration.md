# Staff Admin integration

## Reference contracts investigated

- React: `frontend/src/domains/identity/pages/UsersPage.jsx`, `frontend/src/domains/identity/api/identityApi.js`, and the corresponding `staff-pwa-proto` page. React loads an alphabetically sorted table; Add starts username/FOH/password; Edit disables username and exposes role, enabled, and optional new password. It clears the editor and reloads after save.
- Backend: `identity/currentuser/StaffUsersController.java`, `identity/login/LoginResponse.java`, `identity/infrastructure/IdentityExceptionHandler.java`, `identity/infrastructure/UserJpaEntity.java`, and `shared/security/JwtAuthenticationFilter.java`.
- ADMIN-only `GET /api/identity/users` returns a JSON array of `{id: UUID, username, role, enabled, version}`, sorted by username.
- ADMIN-only `POST /api/identity/users` accepts `{username,role,password}` and returns the created User with HTTP 201. Username matches `[a-z0-9][a-z0-9._-]{2,49}`; allowed roles are ADMIN, FOH, BOH. New accounts use the entity's default enabled value. Duplicate username is HTTP 409.
- ADMIN-only `PUT /api/identity/users/{uuid}` accepts `{version,role,enabled,password}`, returning HTTP 204. Username is immutable; blank/omitted password leaves the current password unchanged. Version mismatch is 409.
- A password being set requires at least 12 Java UTF-16 characters and at most 72 UTF-8 bytes; request validation also enforces a maximum of 72 Java characters. Empty or whitespace-only creation passwords are invalid. Blank update passwords retain the existing credential.
- Backend serializes updates and refuses demoting/disabling the last enabled ADMIN (409). It does not categorically prohibit self-demotion, self-disable, or editing another ADMIN when another enabled ADMIN remains.
- Every successful update revokes all active sessions for that account. The JWT filter checks the session record and user enabled state, and reads the current role from the database on each request. Self-updates therefore invalidate the current session.
- Writes fetch `GET /api/identity/csrf` immediately beforehand and send its CSRF header/cookie with the existing bearer-authenticated client. Identity endpoints require ADMIN server-side.

## Android implementation

- Existing `settings.staff` sidebar item is mapped to `StaffAdminFragment` in `MainActivity`; sidebar, flyout and `UnsavedNavigationGuard` remain in use. The screen stays protected by the shell's default secure-window policy.
- `StaffAdminApi` maps only public account fields, validates inputs and builds the exact create/update payload. It rejects malformed responses instead of fabricating an empty list.
- `StaffAdminRepository` uses the existing `SessionManager.authorized` worker and the same bearer/cookie/CSRF transport. `HttpAuthBackend` adds a narrow allowlist for the exact identity user collection and UUID update paths, with identity CSRF; the existing session check is repeated after CSRF acquisition.
- `StaffAdminViewModel` owns the list, non-sensitive draft, dirty flag, validation feedback, loading/saving and error state. It protects the last enabled ADMIN using the loaded list; the backend remains authoritative for races. Requests and responses are bound to the current ADMIN incarnation.
- The password is only held in the masked input and the in-flight request. It is never put in ViewModel/LiveData, saved state, Bundle, preferences, or logs. View hierarchy saving and autofill are disabled for the password; it is cleared on backgrounding, rotation, submission, cancellation and session loss. Users must re-enter a password after a submitted request fails. A pending disable confirmation does not submit after rotation if its password was cleared.
- Every successful self-update invalidates the local grant immediately by signing out; uncertain or malformed self-update outcomes also fail closed. The server revokes all sessions for the modified account. Other updated users must sign in again.
- `StaffAdminFragment`, `StaffAccountAdapter`, `fragment_staff_admin.xml`, `item_staff_account.xml` and `staff_admin_strings.xml` provide a compact native list and in-screen editor. Disable requires confirmation. Edit username is disabled; new accounts are enabled by the backend.
- A 400 preserves non-secret edits with actionable feedback. A 409 distinguishes creation conflict from edit/version/last-admin conflict. A 404, conflict, network failure, or server failure requires an authoritative reload before another mutation. Uncertain writes are never automatically repeated.
- Refresh and shell/back navigation protect dirty drafts. Session expiry/sign-out clears protected data immediately, following the existing shell.

## Verification

- `:app:assembleDebug`, `:app:testDebugUnitTest`, and `:app:lintDebug` passed. **421 unit tests passed**, including 22 new ViewModel/API cases, 7 authorization/session cases and 5 HTTP/CSRF cases. Lint completes with project warnings.
- Six fake-only StaffAdminUiTest scenarios compile, covering listing, create, role, edit/disable confirmation, password clearing on rotation, secure window, errors, navigation and logout. **They have not executed.**
- The available API 37 emulator crashed with SIGSEGV during startup; `adb -s emulator-5554 get-state` reported no such device. The connected Samsung SM-X210 tablet was dozing; it was not woken or modified. Consequently no physical-device or emulator visual parity claim is made.
- All account mutations in automated tests use in-memory fakes or local MockWebServer. No live account was created, changed, disabled or reset.

## Known limitations and manual verification

Visual parity is based on reading the React source; the Android layouts still need visual inspection on the tablet in portrait and landscape. UI tests must be executed when a functioning emulator is available. On a non-production backend, sign in as an ADMIN and verify list/reload, create, edit, disable confirmation, role selection, validation, version conflicts, last-admin protection, password clearing on rotation/background, dirty navigation, and self-update sign-out. Use test accounts only. Do not use production accounts for these mutation checks.

## Files

Created `features/staffadmin/{StaffAdminApi,StaffAdminRepository,StaffAdminState,StaffAdminViewModel,StaffAdminFragment,StaffAccountAdapter}.java`, the two staff layouts and string resources, unit and HTTP/authorization tests, and instrumentation-only fake/UI tests. Modified `MainActivity.java`, `StaffPlatformApplication.java`, `identity/data/HttpAuthBackend.java` and instrumentation-only `TestStaffApplication.java`. The reference repository was read only.
