# Native Email / SMTP Settings integration

## Scope and safety

StaffPlatform implements the existing Nakorn Thai Email / SMTP form with Java/XML, ViewModel and
LiveData. It uses the same Spring Boot configuration and SMTP services as React. The reference
repository `/home/gnostex/Sync/Documents/nakorn/application/nakorn-thai` was read-only throughout.

Git status was clean before edits. No existing uncommitted work was overwritten. No backend,
database, deployment configuration, production SMTP settings, passwords or environment variables
were modified. All diagnostics in automated tests use fakes/MockWebServer: no real SMTP connection,
test email, notification, PayPal operation or printer command was performed.

## React investigation and execution trace

Active component: `frontend/src/domains/restaurant/pages/IntegrationSettingsPage.jsx`.
Supporting restaurant-domain files: `api/restaurantApi.js`, `model/integrationSettings.js`,
`model/settingsDraft.js`. The existing Android staff app was searched for SMTP screens; no native
SMTP configuration component was available to reuse. StaffPlatform's PayPal credential handling,
Business Settings layout patterns and existing protected transport were reused.

| Stage | Existing React behavior |
| --- | --- |
| Initialization/load | useEffect calls refresh; GET /configuration returns all categories. Selecting SMTP loads its fields and empty secret drafts. A request ticket prevents overlapping actions and ignores results after unmount. |
| Status | Category configured/enabled/state and validationStatus are separate. Sources distinguish DASHBOARD from ENVIRONMENT_DEFAULT. Top-level encryptionAvailable controls the credential-key notice. |
| Form | host, port, username, from, starttls are ordinary editable fields. Password is write-only. Port uses numeric input; sender and recipient use email inputs. |
| Password | Existing password is represented only by secretsConfigured.password. Replace opens an empty field. Blank replacement preserves. Explicit clear adds password to clearSecrets and suppresses fallback. |
| Save | Sends a versioned category PUT via replacementBody. Explicit clearing requires confirmation. Returned configuration becomes the baseline; success is not conflated with enabled/tested. |
| Failure | Keeps ordinary field edits, clears replacement input, displays error and suggests correction/retry or refresh. |
| Cancel | Restores savedDraft without I/O. Dirty reload/navigation requests discard confirmation. |
| Connection test | Only configured, clean saved configuration is eligible; POST /SMTP/test with version only. Unsaved fields are not sent. |
| Test email | Separate recipient input, max 254, browser email validation. Confirmation names the recipient. POST /SMTP/test-email with version and recipient. |
| Results | Adopts returned configuration/status, clears secret replacements and independently loads audit history. Audit errors do not invalidate configuration results. |
| Identity/CSRF | restaurantRequest uses fetchWithIdentity/bearer, same-origin cookies and restaurant CSRF before writes. Existing identity utilities handle expiry/refresh. |

The native connection test adds explicit confirmation as requested for Android. The SMTP form does
not control customer/staff email notification enablement; those switches remain in Business Settings.
No unrelated provider or audit-history UI was added.

## Backend investigation

Inspected sources under `backend/src/main/java/au/com/nakornthai/`:

- `restaurant/configuration/ConfigurationController.java`: configuration GET/PUT and both POST DTOs.
- `ConfigurationHandler.java`: field validation, secret replacement/clearing, dependency checks,
  version locks, transactional persistence, audit, diagnostic result recording.
- `ConfigurationFields.java`: exact SMTP field allowlist, environment mappings and readiness.
- `restaurant/infrastructure/DatabaseRuntimeConfiguration.java`: effective environment/default and
  persisted field/secret resolution.
- `restaurant/infrastructure/ProviderIntegrationDiagnostics.java`: connection delegation and explicit
  test email subject/body.
- `notification/infrastructure/email/SmtpEmailSender.java`: JavaMail SMTP configuration, authentication,
  STARTTLS enable+required flags, bounded timeouts, testConnection and message sending.
- `shared/security/SecurityConfig.java`: configuration routes ADMIN-only; CSRF retained.
- Existing integration_configuration/restaurant_settings persistence remains authoritative; no new
  backend schema or Android settings store was introduced.

### API contracts

All paths use the existing configured HTTPS backend base URL.

| Operation | Method/path | Request |
| --- | --- | --- |
| Load | GET /api/staff/restaurant/configuration | Existing ADMIN bearer |
| Obtain write CSRF | GET /api/staff/restaurant/csrf | Existing bearer; receive headerName/token and matching session cookie |
| Save | PUT /api/staff/restaurant/configuration/SMTP | version, fields, secrets, clearSecrets |
| Connection test | POST /api/staff/restaurant/configuration/SMTP/test | version only |
| Test email | POST /api/staff/restaurant/configuration/SMTP/test-email | version and recipient |

Every protected request sends Authorization: Bearer existing-access-token. PUT/POST obtain the
restaurant token and send the validated X-CSRF-TOKEN header and matching JSESSIONID cookie. The
existing cookie jar, TLS checks, redirects/retry policy, timeouts and serialized session worker are
unchanged. There is no second HTTP stack and no Android-to-SMTP transport.

Save DTO example (synthetic non-sensitive values, unchanged password):

```json
{
  "version": 7,
  "fields": {
    "host": "smtp.example.test",
    "port": "587",
    "username": "fixture-user",
    "from": "sender@example.test",
    "starttls": "true"
  },
  "secrets": {},
  "clearSecrets": []
}
```

All ordinary fields are strings; starttls is lowercase "true"/"false". A deliberate password
replacement belongs only in secrets.password. A deliberate clear adds "password" to clearSecrets
with no replacement. Blank input omits the password entry, preserving its existing effective value.

GET/PUT return the full configuration object. Android maps only SMTP.version, the five allowed
fields, source metadata, secretsConfigured.password, configured/enabled/state, validationStatus,
update/test metadata, and top-level encryptionAvailable. Password values are never mapped.
Diagnostic POST returns {status: VALID|INVALID, message, configuration}; Android adopts status and
authoritative configuration, with safe local descriptions rather than arbitrary provider/error text.

DTOs:
- Update: nonnull nonnegative Long version; nonnull string fields map; optional secrets and clearSecrets.
- Test: nonnull nonnegative Long version.
- TestEmail: same version; recipient @NotBlank @Email @Size(max=254).

Authentication failure is 401, authorization/CSRF denial 403, validation 400 and version conflict 409.
Connection/provider failures normally produce status INVALID with an updated configuration, not a
successful diagnostic. Backend exceptions/details must not be assumed to be safe credential text.

## Field mapping and validation

| Native control | Exact backend key | Semantics |
| --- | --- | --- |
| SMTP host | host | Nonempty host checked against [A-Za-z0-9.-]{1,253}; no client DNS lookup |
| Numeric SMTP port | port | Integer 1–65535; no silent decimal conversion |
| SMTP username | username | Up to 500 characters, no control characters; blank permits unauthenticated SMTP |
| Sender email | from | Nonempty value checked against backend readiness email pattern |
| Require STARTTLS checkbox | starttls | String true/false |
| Write-only password editor | secrets.password | Optional replacement, max 4096; never prepopulated |
| Explicit clear checkbox | clearSecrets: password | Suppresses saved and environment/default fallback |
| Test recipient | recipient | Separate diagnostic input; not part of configuration/dirty state |

Backend update validation allows incomplete host/sender values if effective feature dependencies
permit them. Native blank host/sender therefore remain saveable as incomplete configuration; readiness
is always taken from the backend. Nonempty invalid host/sender and invalid ports block native Save.
All ordinary fields reject more than 500 characters/control characters. Password replacement requires
encryptionAvailable; clearing and replacement are mutually exclusive. Masked placeholders are rejected.

Backend configured(SMTP) requires a usable host, sender, valid port and either blank username or an
effective password. Enabled email notification dependencies may block incomplete configuration or
password clearing. Native code does not guess provider readiness from local flags.

Recipient validation covers common unquoted ASCII addresses, excludes whitespace/header controls,
checks max 254/local part length and permits dotless domains as browser email inputs can. Backend
Jakarta @Email remains authoritative; unusual quoted/international/literal-domain syntax is not fully
mirrored by this native convenience validator. Recipient is trimmed and captured in the confirmation;
a changed recipient cannot silently replace the confirmed target.

## Fallback and password security

DatabaseRuntimeConfiguration starts with deployment/default SMTP values and overlays persisted ordinary
fields and decrypted persisted secrets. If no persisted password entry exists, SMTP_PASSWORD remains
the effective source. Explicit clearing persists an empty secret entry, suppressing that fallback.
A blank replacement does not mean clear. Source and configured status come from the server.

The established PayPal handling is retained:

- Secret characters live in the password EditText until explicit submission. ViewModel/LiveData contain
  only presence/validity and a revision used to clear the editor, never password text.
- Password input is masked, has no reveal toggle, no autofill, no text selection copying, no frozen
  text, saveEnabled=false and saveFromParentEnabled=false. Password value is excluded from accessibility
  traversal; surrounding labels/help/status remain available. Existing Activity FLAG_SECURE remains.
- No preferences, database, DataStore, SavedStateHandle, Bundle or credential logs store SMTP passwords.
- Submission uses short-lived char buffers; caller/repository buffers are wiped, and secret JSON
  references are removed after the call. Serialization creates transient managed strings/network
  buffers that Java cannot immediately erase; no stronger heap-erasure claim is made.
- Password clears after submission (success or failure), cancel/reload, rotation, backgrounding,
  session termination, view destruction and before instance-state capture.
- Non-secret draft and section expansion survive Activity recreation. Password replacement must be
  re-entered. A restored save confirmation cannot silently submit a lost required password.
- A lost password-changing request is not replayed. Non-secret edits remain with an explicit
  unknown-outcome/reload message. No password is cached for retry.
- UI errors use safe messages by status; arbitrary exception/provider bodies are not exposed.
- Test fixtures use synthetic values only; no real credentials are introduced.

## Android architecture and files

New Java package `features/smtpsettings/`:

- SmtpSettingsFragment: XML/view binding, control listeners, field errors, expandable sections,
  progress, confirmations, existing UnsavedNavigationGuard and password lifecycle cleanup.
- SmtpSettingsViewModel: baseline/version, editable ordinary fields, dirty/validation state, password
  presence only, recipient, load/save/cancel, saved-only diagnostics and generation/session checks.
- SmtpSettingsState: immutable safe presentation state and operation availability.
- SmtpSettingsRepository: injectable async boundary; Backend delegates to SessionManager.authorized.
- SmtpSettingsApi: allowlisted response mapping, versioned payload construction and diagnostic decoding.

New XML/resources: fragment_smtp_settings.xml, smtp_contents.xml, smtp_settings_strings.xml. Existing
section rows/chevrons and Material controls are reused. The bounded-width 880dp form scrolls vertically;
bottom Save/Cancel/Reload use wrapping Flow so narrow content panes do not clip actions.

Modified production files:
- StaffPlatformApplication supplies the repository using its existing session.
- MainActivity maps settings.emailSmtp to SmtpSettingsFragment.
- NavigationProvider places the existing Email / SMTP item after PayPal, before Printer; no IDs or
  other placeholders are removed. Existing PayPal label is preserved.

Modified test wiring: TestStaffApplication binds new FakeSmtpSettingsRepository exclusively in the
instrumentation APK. New tests: SmtpSettingsViewModelTest, SmtpSettingsApiTest,
SmtpSettingsAuthorizationTest, SmtpSettingsHttpTest, SmtpFixtures and SmtpSettingsUiTest.

No production authentication, shared HTTP/CSRF, printer authorization, Business Settings, PayPal
implementation, dependencies, manifest permissions or build configuration were changed.

## Session and asynchronous operation flow

1. Only the existing backend-verified ADMIN can open protected shell content.
2. Repository calls capture its session incarnation and run on the existing serialized worker.
3. Existing transport checks authorization before requests and after CSRF before sending writes.
4. Results are checked against the session and ViewModel generation before presentation.
5. Logout/expiry/role changes clear baseline/drafts/recipient/password flags and reject late results.
6. 401/403 delegate to existing authoritative revalidation/refresh. No write/diagnostic is auto-retried.
7. Already-sent external operations cannot be recalled; server-side authorization remains essential.
   Existing remote validation freshness limits are unchanged.

Dirty navigation, Back and Reload use rotation-safe DialogFragments. Busy operations prevent leaving
until completion; logout/session invalidation always removes protected content immediately.

## Diagnostics and delivery safety

Opening the screen, typing a recipient and changing checkboxes never invokes diagnostics.

Both actions require configured, clean saved configuration and an explicit confirmation:
- Test connection sends only the saved version, calls backend JavaMail testConnection, updates status
  and sends no email. The UI says no email was sent on a successful connection test.
- Send test email sends saved version plus the confirmed recipient. Backend sends one explicit
  administrator-requested integration email. The UI reports SMTP acceptance, not guaranteed inbox
  delivery. Duplicate submissions are disabled in both UI and ViewModel.

Neither action includes unsaved form fields/passwords. A dirty-state notice explains why diagnostics
are disabled. The recipient is independent of configuration dirty state. Backend INVALID status
produces a failure message; successful diagnostics adopt returned metadata/version. Lost email
responses explicitly warn that delivery may have happened: check before deliberately sending again.
There is no automatic retry.

## Verification

Final command completed successfully:

```bash
ANDROID_SERIAL=emulator-5554 ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

| Check | Final result |
| --- | --- |
| Debug APK | PASS |
| Unit tests | PASS: 189 tests across 18 classes, zero failures/errors; 56 new SMTP cases plus 133 existing |
| Lint | PASS: zero errors, 75 warnings including existing warnings |
| Instrumentation APK | Compiled successfully |
| API 37 Android 17 emulator | PASS: 53 tests, zero failures/errors: 13 SMTP, 9 Business Settings, 9 PayPal, 6 printer, 6 sidebar, 9 authentication, 1 context |
| Samsung Galaxy Tab A9+ | Not executed: connected but display Dozing; operator readiness required |
| Git review | Clean whitespace checks, no staged changes; all implementation changes uncommitted |

The full final emulator suite executed; it was not merely compiled. The isolated recipient test
also passed after the test synchronization correction described below. No real SMTP/email or
printer operation occurred.

The first full UI run stalled in the new invalid-recipient case and was stopped. Stack-only
inspection placed the wait in Espresso RootViewPicker, while window inspection showed a focused,
laid-out Activity and no recorded ANR. The test now updates the actual recipient EditText on the main
thread and asserts both its error caption and Send availability there, then uses normal Espresso
clicks/assertions for confirmation, request counting, duplicate prevention and result display. The
isolated case passed. No validation assertion was removed and no production workaround was added.
Temporary class/method-only probes and debugger forwarding were removed before final verification.

An existing API 37 emulator was started because none was running. The Samsung SM-X210 was connected,
but its read-only power check reported Dozing; physical UI tests were not run on an unready device.
No wake/unlock/security settings were changed.

Added unit coverage:
- 36 ViewModel cases: loading/retrieval/reload/error, host/port/sender validation, STARTTLS/dirty,
  password presence/replacement/clear/blank preservation, secret-key absence, cancel/save/failure/
  conflict/duplicates, rotation-clearing policy, session expiry/revocation/stale results, recipient
  validation, confirmation target matching, saved-only diagnostics, no automatic retry and safe errors.
- 9 API cases: exact mapping, password exclusion, blank/whitespace preservation, replacement/clear,
  mutual exclusion, masked placeholder denial, malformed response and diagnostic metadata.
- 6 MockWebServer cases: exact GET/PUT and both POST contracts, bearer/CSRF/cookies, post-CSRF denial
  and no replay after uncertain password write.
- 5 authorization cases using fake sessions/transports: ADMIN, no session, non-ADMIN, logout before
  operation and logout during save.

UI coverage includes three-section rendering, native field validation, password masking/security,
Save/Cancel, replacement/clear, failure retention, rotation and app background clearing, discard dialogs,
load retry, connection confirmation, recipient validation/email confirmation/duplicate prevention,
both orientations, flyouts and logout. Existing Business/PayPal/printer/sidebar/authentication tests
are included. All settings/email operations are fake; no real SMTP or email infrastructure is contacted.

## Manual verification

1. Build/run against an authorized isolated HTTPS test backend using the existing apiBaseUrl property.
   Do not mutate the default deployed backend as an automatic implementation check.
2. Sign in with an existing ADMIN and open Settings → Email / SMTP, expanded and collapsed.
3. Compare host/port/username/sender/STARTTLS, source metadata, readiness and password presence with React.
   Existing password text must never be displayed.
4. Change ordinary fields and Cancel. Test invalid host, port bounds, sender and dirty navigation;
   Reload/Back/leave should ask before discarding changes.
5. On controlled test configuration only, explicitly confirm a save. Compare authoritative values
   and version with React and reload. Test concurrent version conflict and lost response handling.
6. Test password replacement and explicit clearing separately on isolated configuration. Confirm blank
   preserves the existing credential and explicit clear suppresses environment fallback.
7. Enter a synthetic password, rotate/background/recreate, and verify it is empty with a re-entry notice.
   Non-secret draft and section state remain. Sign out during a delayed fake operation and verify cleanup.
8. Obtain separate explicit authorization before testing any real SMTP connection. Test connection
   must use saved settings and send no email.
9. Obtain separate explicit authorization before Send test email. Confirm the recipient, use a controlled
   mailbox, verify one message, and distinguish SMTP acceptance from inbox delivery. Do not blindly retry
   after an uncertain network outcome.
10. Verify portrait/landscape scrolling, visible actions, chevrons, flyouts and Business/PayPal/Printer
    navigation on a manually awakened/unlocked, full-screen Samsung Galaxy Tab A9+.

## Limitations

No live backend mutation, SMTP connection or email delivery was performed. Real persistence/fallback,
provider connectivity and delivery need the separately authorized non-production checks above.
Provider audit-history UI, unusual recipient syntax, full RBAC and process-death draft restoration
are outside this milestone. A compromised/debuggable device can inspect transient memory; no native
Java implementation can promise immediate managed-heap secret erasure.

No backend changes or new capabilities were required.

Recommended commit: `feat(settings): integrate native email and SMTP configuration`.

All changes remain uncommitted.
