# StaffPlatform authentication integration

## Scope and backend findings

StaffPlatform uses the existing Nakorn Thai backend and staff-user/session database. No backend,
production configuration, account, password, or database record was changed. There is no second identity
system and no local account provisioning. Any valid backend-authenticated ADMIN can use all currently
implemented StaffPlatform features; no particular username or user ID is privileged in production code.

Inspected source root:
`/home/gnostex/Sync/Documents/nakorn/application/nakorn-thai`

| Source | Finding |
| --- | --- |
| `backend/src/main/java/au/com/nakornthai/identity/login/LoginController.java`, `LoginRequest.java`, `LoginResponse.java` | Username/password JSON login and CSRF endpoint; token/session/user response |
| `identity/currentuser/CurrentUserController.java` | Authoritative user DTO from current database identity |
| `identity/refresh/RefreshTokenController.java`, `identity/logout/LogoutController.java` | Cookie-based rotation and logout |
| `identity/infrastructure/JpaUserRepository.java` | Password verification; hashed refresh credentials; 12-hour absolute sessions; rotation/reuse revocation |
| `identity/infrastructure/IdentityCookies.java` | `nakorn_staff_refresh`, HttpOnly, SameSite=Strict, Path=/api/identity; Secure controlled by backend configuration |
| `shared/security/JwtService.java`, `JwtAuthenticationFilter.java` | 15-minute HS256 access tokens; bearer header; SID/database revocation, enabled-account and current-role checks |
| `shared/security/SecurityConfig.java` | Stateless bearer authentication; CSRF retained for identity writes; /me requires authentication; server feature authorization retained |
| `identity/infrastructure/IdentityExceptionHandler.java`, `login/LoginHandler.java` | Validation errors, invalid credentials, and rate limiting |
| `android-staff/.../IdentityRepository.java`, `Session.java`, `AuthViewModel.java` | Existing login/refresh/me/logout patterns, serialized transport, observable session state |
| `android-staff/.../SessionCookieJar.java`, `KeystoreCredentialStore.java`, `HttpResult.java`, `ApiFailure.java`, `AppGraph.java` | Origin-bound cookies, Keystore AES-GCM storage, Retrofit/OkHttp, failure mapping and bounded requests |

Backend contracts reused:

| Method/path | Contract |
| --- | --- |
| GET `/api/identity/csrf` | JSON `{headerName, token}`, with matching CSRF session cookie |
| POST `/api/identity/login` | JSON `{username,password}`; username max 50, password max 72 UTF-8 bytes; CSRF header/cookie required |
| GET `/api/identity/me` | `Authorization: Bearer <accessToken>`; user `{id,username,role,enabled,version}` |
| POST `/api/identity/refresh` | Empty JSON object, CSRF header/cookie and HttpOnly refresh cookie; rotated cookie and new session response |
| POST `/api/identity/logout` | Empty JSON object, CSRF header/cookie and refresh cookie; 204 clears the refresh cookie |

Login/refresh response: `{accessToken,expiresAt,user}`. Refresh does not extend the original
12-hour session expiry. Invalid/reused/revoked refresh credentials return 401. The access-token filter
also checks the database session and user status on authenticated requests; roles are not accepted
from client claims or input. Login invalid credentials are 401, validation is 400, rate limiting is
429, and CSRF/access denial is 403. Response messages are not logged by the app.

The inspected SecurityConfig leaves Spring's default HttpSession CSRF repository in place.
The client fetches a fresh token before each identity write, retains the matching session cookie
in memory, and validates the response header name against the existing `X-CSRF-TOKEN` contract.
Unexpected headers fail closed; CSRF is never bypassed. See the
[Spring Security CSRF documentation](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html).

## Android implementation and reuse

- `StaffPlatformApplication`: application-scoped SessionManager; production always creates the real HTTPS backend.
- `identity/data/IdentityApi`, `AuthBackend`, `HttpAuthBackend`: existing API contracts and injectable synchronous transport.
- `identity/data/Session`: backend DTO; it never grants authorization by itself.
- `identity/data/SessionManager`: serialized network I/O, ADMIN validation, session incarnation,
  expiry/heartbeat, logout, restoration and stale-response rejection.
- `identity/data/SessionFlags`, `PrivateSessionFlags`: durable non-secret logout/refresh recovery markers.
- `identity/ui/AuthViewModel`: lifecycle-aware LiveData bridge; observable state contains no tokens or passwords.
- `features/auth/LoginFragment`, `fragment_login.xml`, `auth_strings.xml`: native login, progress/errors,
  username/password, visibility toggle, IME action and retry/sign-out recovery.
- `shared/network/SessionCookieJar`, `HttpResult`, `ApiFailure`: reused source implementations with package adaptation.
- `shared/security/CredentialStore`, `KeystoreCredentialStore`: reused AES-GCM envelope/private preferences;
  key stays in Android Keystore, alias adapted to StaffPlatform.
- `MainActivity`, `MainViewModel`, `activity_auth_host.xml`, `activity_staff_shell.xml`: session gate,
  logout action, hidden-by-default protected shell, per-session navigation reset.
- `printing/auth/SessionPrinterAuthorization`, `printing/ui/PrinterManagementViewModel`: real session
  binding shared with the configuration repository, diagnostics, connections and discovery.
- Manifest/build/backup rules: Application binding, HTTPS-only transport, Retrofit/OkHttp/source
  desugaring support for API 26, and credential/recovery preferences excluded from backup/transfer.

The source IdentityRepository clears sessions on every refresh exception. That behavior was deliberately
not copied: this task requires distinguishing transient uncertainty from definitive invalidation.
The HTTP endpoints and refresh protocol are unchanged.

## Session lifecycle

1. A fresh install with no refresh cookie shows login and makes no authentication network request.
2. Explicit login sends the existing backend request, then calls /me. Only an enabled ADMIN with a
   matching authoritative identity and unexpired access token receives a local feature grant.
3. The access token is memory-only. The only persisted secret is the origin-bound refresh cookie,
   encrypted with AES-GCM and an Android Keystore key. CSRF/session cookies stay in memory.
4. On process restart, the existing refresh endpoint is used and /me is validated before protected
   content is shown. No role or authorization is restored from preferences.
5. While foregrounded, /me is checked roughly every 30 seconds, with refresh when access expiry is near.
   Local grants expire at the earlier of token expiry and 60 seconds since validation. Monotonic time
   also bounds that interval so moving the wall clock backward cannot extend it.
6. Network uncertainty immediately blocks protected access but retains recoverable encrypted credentials.
   Retry can revalidate the session. A definitive invalid/revoked refresh response clears credentials.
7. A rotating refresh request that may have reached the server but lost its response is marked uncertain
   durably. The old cookie is not automatically replayed. The user must sign out before signing in again.
8. Logout immediately revokes local grants and increments the request epoch. Server logout is serialized
   behind any in-flight authentication; its late response cannot reauthorize the app. An unconfirmed
   logout remains persistently pending, with access blocked and an explicit retry action.
9. Successful logout clears credentials and protected navigation state. It does not claim server logout
   success when a network/storage failure prevents confirmation.

Server-side role changes/revocation are detected on the next authoritative check or protected API
response; there is no invented server push protocol. There is a bounded cached-validation window,
not instantaneous knowledge of remote changes. Once detected, or once the local grant expires,
printer listeners invalidate old leases and the UI returns to login/session recovery.

## Navigation and printer safeguards

Unauthenticated/unverified/non-ADMIN users see login instead of protected shell content. Protected
content is hidden in XML before session validation, removed on logout/invalidation, and excluded from
recents snapshots with FLAG_SECURE. Password text is cleared after submission and excluded from
view-state restoration.

Existing navigation definitions, recursive rendering, submenu state, chevrons, scrolling, flyouts and
Fragment mappings remain. Within the same verified session, Activity recreation retains the ViewModel
navigation state. A new session incarnation clears menu/selection/sidebar state. Routine successful
heartbeat checks do not rerender and dismiss an open flyout.

SessionPrinterAuthorization uses the same thread-safe session incarnation for every printer operation.
Only backend-verified ADMIN sessions grant CONFIGURE, DISCOVER, CONNECT, DIAGNOSE and PRINT.
Logout/expiry/invalidation/version changes invalidate old leases; existing connection/discovery
revocation behavior remains in place. A Fragment being visible and Android runtime permissions are
never grants. Bytes already sent cannot be recalled; interrupted writes remain uncertain and are not
automatically retried. No actual printer operation was performed during verification.

## Configuration and manual verification

The default HTTPS URL is `https://nakorn-thai.tech-labs.dev/`, reused from the existing staff app's
VERIFICATION.md deployment build. Override the same build property when using another authorized server:

```bash
./gradlew :app:assembleDebug -PapiBaseUrl=https://your-authorized-backend.example/
```

Both build and runtime require HTTPS, no URL credentials/query/fragment, and a trailing slash.
No TLS validation override or cleartext/debug authentication shortcut is provided. Android trusts
its normal certificate authorities. No endpoint was probed using real credentials in this task.

Manual steps:

1. Build for the correct reachable HTTPS backend with a valid certificate, then run the app from Android Studio.
2. Confirm a fresh install shows login. Use an existing backend ADMIN username/password; none was created or reset.
3. Confirm invalid credentials and an authenticated non-ADMIN do not expose the sidebar or content.
4. Sign in as ADMIN; check Dashboard, Orders, Settings and Printer plus nested/rail navigation.
5. Rotate and recreate the Activity; navigation/session should persist and submitted password text should not.
6. Background/relaunch the app to test encrypted-cookie restoration through refresh and /me.
7. Disconnect the network during validation; expect blocked unverified access, not a successful grant.
   Reconnect and retry. Lost refresh responses can require explicit sign-out/sign-in rather than replay.
8. Sign out; verify protected content, printer grants, and menu state disappear. Recreate/relaunch.
9. Test expiry/role/revocation with authorized non-production backend administration only. Do not alter
   production accounts or passwords for testing without explicit authorization.
10. Keep physical printer testing separate and obtain explicit approval before any printer connection/job.
11. Wake/unlock a test device manually before connected tests; desktop/freeform windows may prevent
    display-rotation helpers from producing the expected Activity window orientation.

Live server login requires valid existing credentials, a reachable deployment and TLS configuration;
those external prerequisites were not exercised or changed. Ordering/reservation Fragments remain
their existing placeholders. No new feature backend API or full multi-role RBAC was implemented.

## Verification results

| Check | Result |
| --- | --- |
| `:app:assembleDebug` | PASS |
| `:app:testDebugUnitTest` | PASS: 57 tests (17 session, 8 HTTP/auth contract, 32 existing regressions) |
| `:app:lintDebug` | PASS: no errors; 71 warnings remain |
| `:app:assembleDebugAndroidTest` | PASS: instrumentation APK compiled |
| `:app:connectedDebugAndroidTest`, API 37 emulator | PASS: all 22 executed tests (9 authentication, 6 sidebar, 6 printer, 1 context) |
| Same connected suite, Samsung Galaxy Tab A9+ SM-X210 / Android 16 | FAILED environmental setup: 1 context test passed; 21 UI tests failed before interaction because the display was off |

The Samsung XML records six sidebar readiness failures (`Turn on the tablet screen`), six printer
setup timeouts waiting for an interactive/unlocked device, and nine authentication readiness failures
(`Wake the device`). These do not demonstrate an application authentication/navigation defect; they
also do not verify tablet UI behavior. Rerun on a manually awakened/unlocked tablet. The tests do not
wake the device or dismiss its keyguard. Portrait/landscape and recreation assertions passed on the
emulator; tablet-specific verification remains outstanding.

Coverage includes authoritative ADMIN/non-ADMIN decisions, invalid credentials, unavailable backend,
refresh/restoration/expiry/revocation, logout with delayed login, durable pending logout, uncertain
refresh without replay, CSRF/cookies/bearer contracts, permission invalidation before fake printer
writes, secure credential storage, password recreation, navigation gating and existing sidebar/printer
regressions. All HTTP tests use MockWebServer or fake backend responses; all printer operation tests
use fake transports. Test Application, runner, backend/provider fixtures live exclusively in src/test
or src/androidTest and are not in the release APK.

No live backend login or physical printer connection/job was attempted. The source/backend repository
is unchanged. All destination changes are left uncommitted for review.

Recommended Conventional Commit:

`feat(auth): integrate Nakorn Thai ADMIN sessions`
