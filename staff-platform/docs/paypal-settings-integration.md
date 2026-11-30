# Native PayPal Settings integration

## Scope and reference

StaffPlatform now consumes the existing Nakorn Thai PayPal configuration API using native Java/XML,
ViewModel and LiveData. Reference repository (read-only):
`/home/gnostex/Sync/Documents/nakorn/application/nakorn-thai`.

No backend, database, production environment, real PayPal credentials, checkout transaction,
capture/refund/webhook or printer operation was changed or invoked. There is no Android PayPal SDK,
direct Android-to-PayPal request, second authentication system or second HTTP client.

## React behavior investigated

Active component: `frontend/src/domains/restaurant/pages/IntegrationSettingsPage.jsx`.
Supporting files: `model/integrationSettings.js`, `model/settingsDraft.js`,
`api/restaurantApi.js` under the restaurant domain.

1. Initialization calls refresh and GETs the shared configuration object. Selecting PAYPAL initializes
   a draft from PAYPAL.fields and empty write-only secret replacements.
2. The two ordinary fields are environment (sandbox/live) and clientId (max 500 characters).
   clientSecret is write-only, with a secretsConfigured presence flag and source metadata.
3. Existing secret values are never returned or reconstructed from a mask. Replace exposes an empty
   input; blank means preserve. An explicit clear list suppresses deployment/environment fallback.
4. The deployment returnUrl is read-only. The overview separates configured/enabled/state from
   validationStatus, and notes that storing configuration does not imply tested or enabled.
5. Saving a switch to Live requires confirmation. Explicit secret clearing also requires confirmation.
   Save sends version, fields, nonblank secrets and clearSecrets to the category PUT.
6. A successful authoritative response becomes the new baseline. Failed writes keep non-secret edits.
   React clears replacement secret input after every completed write/test attempt.
7. Cancel restores the last confirmed draft without a request. Dirty refresh/navigation asks for discard.
8. Test connection is available only for configured, clean saved configuration. It POSTs the saved
   version and adopts returned configuration and validation status.
9. restaurantRequest supplies ADMIN bearer authentication and restaurant CSRF/cookies for writes;
   identity utilities handle refresh. Audit retrieval is independent of the configuration outcome.
10. Provider changes apply to runtime configuration immediately, but changed PayPal configuration
    disables its checkout offer. Re-enablement belongs in Business Settings, and dashboard-managed
    Live credentials require a successful validation test.

The existing Android staff source was searched for PayPal functionality; no native provider settings
implementation was available to import. StaffPlatform's existing authentication/settings patterns
were reused. Integration overview/audit UI for unrelated providers is outside this milestone.

## Authoritative backend

Inspected Java sources under `backend/src/main/java/au/com/nakornthai/`:

- restaurant/configuration/ConfigurationController.java: GET, versioned PUT and diagnostic POST DTOs.
- ConfigurationHandler.java: fields/secrets/clear semantics, validation, version locking, audit,
  checkout disabling, pending payment safety and test result persistence.
- ConfigurationFields.java: exact PAYPAL allowlist and readiness checks.
- restaurant/infrastructure/ProviderIntegrationDiagnostics.java: delegates PAYPAL to testConnection.
- payment/infrastructure/PayPalPaymentProvider.java: selected sandbox/live provider, configured
  snapshot and diagnostic access-token acquisition.
- shared/security/SecurityConfig.java: ADMIN-only restaurant configuration routes and retained CSRF.

Persistence remains the existing integration_configuration PAYPAL row (fields, encrypted secrets,
version, validationStatus, testedAt, updatedAt/updatedBy), restaurant_settings checkout configuration
and configuration_audit. No Android settings database or credential preferences were added.

### Contracts reused

All paths are on the configured Spring Boot base URL, using the existing bearer and cookie jar:

| Operation | Method/path | Payload |
| --- | --- | --- |
| Read | GET /api/staff/restaurant/configuration | None |
| Write CSRF | GET /api/staff/restaurant/csrf | None; returned headerName/token and matching cookie |
| Save | PUT /api/staff/restaurant/configuration/PAYPAL | version, fields, secrets, clearSecrets |
| Test saved connection | POST /api/staff/restaurant/configuration/PAYPAL/test | version only |

Every protected call uses Authorization: Bearer existing-access-token. PUT and POST obtain the
restaurant CSRF token and send X-CSRF-TOKEN with its matching session cookie. The shared HTTPS-only
client, certificate validation, timeouts, disabled redirect/retry policy and refresh-cookie behavior
are unchanged. The Android application never submits credentials directly to PayPal.

Save structure (replacement omitted deliberately):

```json
{
  "version": 4,
  "fields": {"environment": "sandbox", "clientId": "public-client-identifier"},
  "secrets": {},
  "clearSecrets": []
}
```

A deliberate replacement adds clientSecret under secrets; it never appears under fields. A deliberate
clear adds clientSecret to clearSecrets and sends no replacement. No masked placeholder is generated
or treated as the existing secret. Blank replacements preserve the backend value.

GET/PUT return the full configuration object. PAYPAL contains fields.environment/clientId, sources,
secretsConfigured.clientSecret, version, configured/enabled/state, validationStatus, returnUrl and
update/test metadata. encryptionAvailable is top-level. SETTINGS.fields.paypalEnabled supplies the
read-only checkout offer indicator. Android maps these known values only and never maps a secret.
A diagnostic response is {status: VALID|INVALID, message, configuration}; Android uses its status and
authoritative configuration with local safe messages rather than exposing arbitrary provider text.

The Update DTO requires a nonnegative version and fields map. Test requires a nonnegative version.
Backend checks include:

- exact sandbox/live environment; field allowlist, 500-character ordinary fields and no control chars;
- at most 4096 characters for a secret; nonblank replacement requires the deployment credential master key;
- replacement and clearing cannot be requested together;
- identity/environment changes blocked while unpaid pending PayPal orders exist;
- effective payment/notification dependencies and at least one usable payment method for online ordering;
- optimistic version comparison (409), validation (400), authentication (401), authorization/CSRF (403).

PayPal readiness requires an appropriate callback and credentials; Live callback requires HTTPS.
Android leaves deployment readiness checks authoritative on the server. The return URL is never editable.

### Diagnostic boundaries

Backend testConnection acquires a PayPal OAuth access token using saved server-side credentials.
It does not create a payment, capture, refund or webhook. It still contacts the provider and records
validation metadata, so Android requires explicit confirmation for both Sandbox and Live tests.
It is unavailable with unsaved edits or incomplete saved configuration and is never auto-run.
All automated diagnostic tests use fakes/MockWebServer; no real provider diagnostic was executed.

## Android architecture and files

New production files:

- features/paypal/PayPalSettingsFragment.java: view binding, native controls, section rendering,
  confirmations, input clearing and existing UnsavedNavigationGuard integration.
- PayPalSettingsViewModel.java: non-secret baseline/draft, validation, dirty state, request generations,
  section state, async load/save/test and session invalidation.
- PayPalSettingsState.java: immutable observable presentation state; never contains secret text.
- PayPalSettingsRepository.java: injectable async boundary and Backend implementation using the existing
  serialized SessionManager.authorized worker.
- PayPalSettingsApi.java: exact contracts, restricted response mapping and versioned payload construction.
- res/layout/fragment_paypal_settings.xml and paypal_contents.xml: scrollable bounded-width tablet form,
  native fields and wrapping Save/Cancel/Reload actions.
- res/values/paypal_settings_strings.xml: labels, messages, sections and confirmations.

Modified production files:

- MainActivity.java: maps existing settings.paypal to the new Fragment.
- navigation/NavigationProvider.java: labels the existing item PayPal Settings and places it after
  Business Settings, before Printer; existing IDs, renderer, flyouts and other items remain.
- StaffPlatformApplication.java: provides the repository from its existing session.
- shared/network/ProtectedApi.java: adds authenticated POST on the existing Retrofit client.
- identity/data/AuthBackend.java and HttpAuthBackend.java: adds protected POST with the same CSRF,
  authorization-before-send and error handling as existing GET/PUT; no new client.

No dependency/build configuration, permissions, backend URL, authentication policy, Business Settings
code, printer authorization or printer service was changed.

Test files: PayPalSettingsViewModelTest, PayPalSettingsApiTest, PayPalSettingsAuthorizationTest,
PayPalSettingsHttpTest and PayPalFixtures under src/test; PayPalSettingsUiTest and
FakePayPalSettingsRepository under src/androidTest; existing test-only TestStaffApplication binds the
fake PayPal repository. These fakes cannot be selected by production application settings.

## Native screen and state behavior

Five expandable groups: Connection status, Environment, Credentials, Checkout configuration and
Diagnostics. Existing Material components and chevrons match Business Settings. The form has a maximum
readable width of 880dp, vertical scrolling, 48dp-or-larger controls and wrapping bottom actions.
The application shell stays intact in both orientations.

The status group distinguishes current configuration/effective enablement/validation and update/test
timestamps. Environment is a native Sandbox/Live selector. Client ID is editable as the public
identifier; the secret displays only Configured/Not configured and source. No placeholder is populated.
Checkout shows the read-only callback and checkout flag, directing enablement to Business Settings.

Load blocks edits. Save validates and disables duplicate actions; all provider writes require a
confirmation explaining Live, clear, pending-order and checkout implications. Successful writes adopt
the authoritative returned baseline/version. Cancel restores confirmed values without I/O. Reload,
Back and sidebar/flyout navigation respect the existing discard guard, using DialogFragment intents
that survive Activity recreation.

Failed saves keep environment/Client ID edits, erase replacement input and explain that a lost write
response can be uncertain. No write or diagnostic is automatically replayed. Version conflicts require
reload/review. Error displays use safe local messages instead of arbitrary exception/provider content.

## Credential security

- Original client secrets never come from the backend. No saved/masked value is ever submitted.
- Typed secret text exists in the password EditText only until explicit submission. ViewModel/LiveData
  hold presence/validity flags, not its characters. toString methods redact state/configuration.
- The field has password transformation, no reveal toggle/autofill/text selection copying,
  saveEnabled=false, saveFromParentEnabled=false and no frozen text. Its value is excluded from
  accessibility traversal; labels/status/help remain accessible. The existing Activity FLAG_SECURE
  protects screenshots/recents content.
- Save copies a short-lived char buffer into the repository. Caller and repository buffers are wiped.
  JSON serialization necessarily creates transient managed strings/network buffers; Java/Android
  cannot guarantee immediate heap erasure. These are not logged or persisted, and payload references
  are released after the request.
- Input is cleared after any submitted write, cancel/reload, session invalidation, view destruction,
  backgrounding and before saved-instance-state capture. Rotation keeps non-secret draft/sections
  but clears secret input and explicitly requests re-entry.
- A save confirmation restored after rotation cannot silently submit a lost replacement: if it
  originally required secret input, the user must re-enter and initiate saving again.
- Session keys bind every operation and completion. Logout/expiry/role change reject stale results;
  queued writes and post-CSRF authorization loss fail closed. Already-sent bytes cannot be recalled.
  Existing backend authorization and session revalidation/refresh remain authoritative.
- No preferences, files, database, SavedStateHandle, Bundle, diagnostic log or request logging stores
  PayPal secrets. Test fixtures use clearly synthetic values only.

## Verification

Final command executed successfully:

```bash
ANDROID_SERIAL=emulator-5554 ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

| Check | Final result |
| --- | --- |
| Debug build | PASS |
| Unit tests | PASS: 133 tests, zero failures (40 PayPal cases plus 93 existing regressions) |
| Lint | PASS: zero errors, 74 warnings including existing warnings |
| Instrumentation APK | Compiled successfully |
| API 37 Android 17 emulator | PASS: 40 executed tests, zero failures (9 PayPal, 9 Business Settings, 6 sidebar, 6 printer, 9 authentication, 1 context) |
| Samsung Galaxy Tab A9+ | Not executed: connected but dozing; operator readiness required |
| Git whitespace/staged review | Clean whitespace checks; no staged changes |

All emulator assertions ran; they were not only compiled. The targeted nine-case PayPal suite also
passed before the final full regression run. No physical printer or live provider operation occurred.
The backend/reference repository remains unchanged and all destination changes are uncommitted.

The initial full emulator run executed 40 tests with one failure in the new orientation/navigation
test. Logcat reported InputDispatcher "Dropping untrusted touch event" under the system rotation
overlay. No application click reached the flyout. The test now waits for accessibility/input idle
after the orientation resource changes, following the existing printer UI test pattern. Touch,
visibility and navigation assertions were preserved; no production workaround was added.

Samsung SM-X210 was connected, but a read-only dumpsys power check reported mWakefulness=Dozing.
Physical UI tests were not executed because the device was not ready for interaction. Wake/unlock
it manually before rerunning; tests do not wake the device or dismiss its keyguard.

New unit coverage includes initial/loading/error state; environment/draft validation; ADMIN/non-ADMIN/
no-session authorization; unchanged/replaced/cleared secret semantics; no placeholder reuse; client and
secret length limits; no provider error leakage; save/cancel/failure/duplicates; expiry/revocation/
stale completion rejection; rotation-clearing policy; clean saved-version diagnostics; exact POST/PUT
CSRF/bearer/cookie contracts and no retry after a lost secret-bearing response.

New UI coverage includes native status/masking, write confirmation and input clearing, cancel and
unchanged-secret preservation, failed-save draft retention, recreation/section state, discard dialogs,
confirmed fake diagnostics, collapsed navigation, both orientations and logout protection.
Existing Business Settings, printer, sidebar and authentication regression suites are included.

## Manual verification (non-production first)

1. Build for a controlled HTTPS test backend using the existing apiBaseUrl property. The default
   deployment URL is not a license to mutate production configuration.
2. Sign in as an existing authorized ADMIN. Open Settings → PayPal Settings, including from the
   collapsed flyout. Compare safe metadata with React.
3. Inspect Sandbox/Live, Client ID, configured-secret flag/source, callback and status. No original
   client secret should be visible. Test the read-only screen before attempting any update.
4. Edit Client ID/environment, then Cancel. Verify no write occurred. Try leaving/reloading with dirty
   fields and test Stay/Discard, including Activity recreation.
5. Enter a synthetic replacement only on a dedicated test backend, rotate/background, and confirm it
   is empty with a re-entry notice while the public draft and section expansion remain.
6. On an authorized isolated Sandbox backend, explicitly approve a save. Confirm the authoritative
   metadata/version updates and checkout remains disabled until configured/tested and deliberately
   enabled through Business Settings. Never switch production to/from Live as part of this check.
7. Exercise backend validation/conflicts and disconnected writes on test infrastructure. Non-secret
   edits remain, replacements clear, uncertain writes require reload/review before deliberate retry.
8. Test explicit clearing only on isolated test configuration; it suppresses environment fallback.
9. Obtain explicit authorization before using Test saved connection against any real provider,
   especially Live. Automated verification never performs that action outside a fake repository.
10. Verify rotation, scroll, action visibility, Business Settings and Printer navigation on the Galaxy
    Tab A9+ while awake/unlocked/full-screen. Do not execute printer operations.
11. Sign out or revoke a test session during a delayed operation; protected content and secret inputs
    disappear, and late responses cannot restore them.

## Remaining boundaries

No real backend credentials/provider calls, production writes or financial operations were exercised.
Live/Sandbox server persistence and deployment/provider readiness require controlled manual verification.
Heap/debugger access on a compromised/debuggable device cannot be made secret-proof by Java UI code.
Payment transaction processing, provider infrastructure changes and integration audit UI are outside
this milestone. No missing backend capability requiring a backend modification was identified.

Recommended commit: `feat(settings): integrate native PayPal provider settings`.

Changes are left uncommitted.
