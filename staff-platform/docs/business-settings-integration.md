# Native Business Settings integration

## Scope

StaffPlatform implements the existing Nakorn Thai Business Settings form as a Java/XML Fragment.
It consumes the same Spring Boot endpoints and restaurant configuration used by React. No backend,
database, production record, provider credential, environment variable or source-reference file was
modified. Automated tests use in-memory repositories or MockWebServer; no live settings mutation,
SMS, email, payment, printer connection or printer job was performed.

Reference repository: `/home/gnostex/Sync/Documents/nakorn/application/nakorn-thai` (read-only).

## Reference implementation and execution trace

The active React form is `frontend/src/domains/restaurant/pages/IntegrationSettingsPage.jsx`.
The similarly named `staff-pwa-proto` component is not the active domain page.

| Stage | Actual React behavior |
| --- | --- |
| Initialization | Category defaults to SETTINGS; configuration starts null; useEffect calls refresh; a request ticket prevents duplicate actions and ignores results after unmount |
| Retrieval | restaurantRequest('/configuration') reads all categories; the form selects configuration.SETTINGS |
| Form initialization | savedDraft copies row.fields; secrets/replacement/clear collections start empty; dirty compares fields against the loaded row |
| Input | Checkbox values become strings 'true'/'false'; text inputs update the draft; email and URL input types provide browser validation, maxLength 500 |
| Validation | Conditional required staff email; dependencyWarnings shows provider readiness, SMS/verification, email and payment warnings; backend performs authoritative dependency validation |
| Save | Versioned PUT of SETTINGS fields; confirmations before disabling pay-at-restaurant or required verification; SETTINGS has no credential editor |
| Success | loaded(response, SETTINGS) adopts the authoritative returned fields/version and clears dirty; displays success; audit retrieval failure does not undo the save result |
| Failure | Displays backend error; retains non-sensitive edits; suggests correction/retry or refresh for conflicts |
| Cancel | Restores savedDraft from the last confirmed row without a request |
| Refresh/leave | Dirty refresh and navigation use a discard dialog; busy requests block leaving; refresh replaces baseline from the server |

Direct dependencies inspected:

- `frontend/src/domains/restaurant/api/restaurantApi.js`: bearer requests; restaurant CSRF before writes;
  same-origin cookies; error message/status decoding; fetchWithIdentity delegates refresh/401 handling.
- `frontend/src/domains/restaurant/model/integrationSettings.js`: exact 16 SETTINGS fields, labels,
  boolean membership, dependency warnings and replacementBody(version,fields,...).
- `frontend/src/domains/restaurant/model/settingsDraft.js`: copy/dirty semantics.
- Existing Android staff application was searched for Business/Configuration implementations; it
  contains printer configuration, not a reusable native business settings screen. Existing StaffPlatform
  identity transport, session management and secure cookies were reused instead.

Provider configuration tabs, credential editors, diagnostics, test email, integration overview and
configuration audit UI are outside this milestone. Android does not call their test or audit endpoints.

## Authoritative backend

Inspected under `backend/src/main/java/au/com/nakornthai/`:

- `restaurant/configuration/ConfigurationController.java`: mappings, request validation and no-store responses.
- `restaurant/configuration/ConfigurationHandler.java`: transactional read/save, optimistic version,
  category/field allowlists, normalization, provider dependency checks and returned configuration.
- `restaurant/configuration/ConfigurationFields.java`: SETTINGS fields, booleans and provider readiness.
- `restaurant/configuration/BusinessWebsiteUrl.java`: trusted URL normalization.
- `restaurant/infrastructure/DatabaseRuntimeConfiguration.java`: database overrides deployment defaults,
  consistent runtime snapshots and selected SMS/verification providers.
- `restaurant/infrastructure/RestaurantSettingsJpaEntity.java`: operationalConfiguration JSON map on
  the existing restaurant_settings row; version inherited from RestaurantAuditJpaEntity.
- `restaurant/openinghours/OpeningHoursController.java`: authenticated restaurant CSRF endpoint.
- `shared/security/SecurityConfig.java`: all configuration routes ADMIN-only; restaurant CSRF allows
  ADMIN/FOH but does not grant permission to configuration routes.
- `backend/src/main/resources/db/migration/V33__admin_managed_configuration.sql`: existing
  operational_configuration JSONB, integration configuration and configuration audit persistence.

### Exact API contracts

| Operation | Method/path | Headers/body |
| --- | --- | --- |
| Read | GET /api/staff/restaurant/configuration | Authorization: Bearer existing access token |
| Obtain write CSRF | GET /api/staff/restaurant/csrf | Same bearer; response headerName/token and matching JSESSIONID cookie |
| Save business category | PUT /api/staff/restaurant/configuration/SETTINGS | Bearer, returned X-CSRF-TOKEN and matching cookie; JSON below |

```json
{
  "version": 7,
  "fields": {
    "businessWebsiteUrl": "https://restaurant.example/",
    "orderingEnabled": "false"
  }
}
```

The example abbreviates fields: Android sends all 16 supported fields, each as a string. Booleans are
lowercase "true"/"false", not JSON booleans. The backend Update record additionally accepts optional
secrets, clearSecrets and acknowledgePendingPayments for other categories; Android omits all of them.
SETTINGS explicitly rejects credentials. No second configuration API or settings store was introduced.

Both read and successful PUT return the complete configuration object, with SETTINGS, PAYPAL, PAYID,
TWILIO, SMTP and encryptionAvailable. Each category has fields, sources, secretsConfigured, version,
configured/enabled/state and validationStatus (plus category-specific metadata). Raw provider secrets
are not returned. Android maps only SETTINGS.version and the 16 allowlisted SETTINGS.fields into its
immutable snapshot; other categories and metadata are not rendered or persisted.

Backend writes lock the restaurant row and compare the submitted version. Conflict is HTTP 409
("Configuration changed; refresh before saving or testing"). Validation/dependency errors are 400.
Invalid authentication is 401; authorization/CSRF denial is 403. Existing backend authorization remains
the security boundary. Changes are audited server-side without credential values.

### Field mapping

| Section | Backend string field | Native control |
| --- | --- | --- |
| Business identity | businessWebsiteUrl | URL text |
| Online ordering | orderingEnabled | Checkbox |
| Reservations | reservationsEnabled | Checkbox |
| Customer verification | orderPhoneRequired | Checkbox |
| Customer verification | reservationPhoneRequired | Checkbox |
| Order notifications | orderSms | Checkbox |
| Order notifications | orderEmail | Checkbox |
| Order notifications | staffOrderEmail | Checkbox |
| Order notifications | staffOrderEmailAddress | Email text |
| Reservation notifications | reservationSms | Checkbox |
| Reservation notifications | reservationEmail | Checkbox |
| Reservation notifications | staffReservationEmail | Checkbox |
| Reservation notifications | staffReservationEmailAddress | Email text |
| Payment methods | paypalEnabled | Checkbox |
| Payment methods | payidEnabled | Checkbox |
| Payment methods | payAtRestaurantEnabled | Checkbox |

All fields remain editable after loading. Staff email addresses are required when their staff
notification checkbox is enabled; nonempty addresses are validated even when the checkbox is off,
matching backend semantics. Blank business website uses the deployment fallback. No integration secrets
or extra settings were added.

## Android components and files

New production Java under `features/businesssettings/`:

- BusinessSettingsFragment: view binding, XML inflation, control listeners, rendering, section headers,
  save-risk confirmation, dirty refresh/navigation/back dialogs, lifecycle cleanup.
- BusinessSettingsViewModel: baseline/version, draft, validation, dirty/save availability, request
  generation, section expansion and async load/save/cancel.
- BusinessSettingsState: immutable LiveData presentation snapshots.
- BusinessSettingsRepository: injectable async boundary; Backend uses the existing SessionManager.
- BusinessSettingsApi: exact paths, allowlisted mapping and versioned payload. It creates no HTTP client.

Other production files:

- New `shared/network/ProtectedApi.java`: Retrofit GET/PUT calls on the existing client.
- New `navigation/UnsavedNavigationGuard.java`: small destination guard, reused by the shell callback.
- Modified AuthBackend / HttpAuthBackend: protected JSON requests, restaurant CSRF, shared Retrofit,
  cookie jar, HTTPS/TLS policy and authorization checks.
- Modified SessionManager: serialized authorized request wrapper with session-key checks before/after
  requests and 401/403 delegation to existing authoritative validation.
- Modified StaffPlatformApplication: supplies the production repository using its existing session.
- Modified MainActivity: maps the existing settings.businessSettings ID and consults the draft guard
  in the existing OnNavigationClick callback before selecting a different destination.
- XML: fragment_business_settings, item_business_section, item_business_text, item_business_checkbox.
- Strings: business_settings_strings.xml; existing Settings/chevron vectors are reused.

No dependencies, manifest permissions, backend URL, authentication policy, printer authorization,
sidebar renderer, navigation model or navigation definitions were changed.

## Layout and navigation

Seven expandable sections have titles, subtitles, chevrons and native Material controls. The form
scrolls vertically and is centered with a maximum width of 880dp. Save/Cancel/Reload sit outside the
form scroll. A ConstraintLayout Flow wraps action buttons when the content pane is narrow, keeping
them reachable without horizontal overflow. Fields stack in both orientations. Headers and controls
have at least 48dp touch targets and accessible labels/state descriptions.

Settings already contains Business Settings at `settings.businessSettings`, alongside Printer
(`settings.printer`) and existing future destinations. Those definitions and labels were preserved.
Only the new ID's Fragment mapping was added. Existing expanded sidebar, recursive submenu generation,
chevrons, flyouts, selection styling and printer routing remain.

Dirty navigation invokes a DialogFragment with Stay/Discard. Its intended destination survives
Activity recreation. Back and dirty Reload are guarded too. Busy requests block user navigation
until completion; authentication invalidation/logout always removes protected content immediately.
Confirmed discard restores the baseline before selecting the requested destination. Cancel never writes.

## Authentication and asynchronous safety

Only the existing backend-verified ADMIN grant permits loading/saving. Session incarnation keys bind
repository requests and drafts; no local role preferences or credentials are trusted. Operations run
on the same serialized worker as login/refresh/logout and use its memory-only bearer token and cookie
jar. There is no second HTTP client or refresh protocol.

Authorization is checked before queuing, before starting, after CSRF immediately before PUT, and after
completion. Logout or grant changes prevent queued writes and reject late results. In-flight bytes
cannot be recalled; backend checks remain authoritative. A rejected 401/403 revokes the local grant
and invokes existing session revalidation/refresh. It never retries a PUT automatically. Failed
revalidation keeps the existing fail-closed login/recovery behavior.

The ViewModel subscribes to session changes, erases drafts/baselines on invalidation, and rejects
completions after session change, request replacement or ViewModel clearing. It survives Activity
rotation but deliberately does not persist drafts/settings to preferences or SavedStateHandle across
process death or another authenticated session. New navigation back to the screen loads fresh data.

Existing periodic remote identity validation and bounded local authorization freshness are unchanged;
there is no new instantaneous server-push revocation mechanism.

## Validation, persistence and failure behavior

- Inputs: maximum 500 characters, no control characters; staff emails maximum 254 with the same
  basic non-space/address pattern as the backend.
- Business URL: blank allowed; HTTPS, trusted host, no credentials/query/fragment, invalid ports,
  traversal, percent-encoded or doubled paths. HTTP loopback syntax may be submitted in development,
  but the backend alone decides whether its dev/test environment permits it.
- SMS requires verified mobile contacts; enabled online ordering requires a selected payment method.
- SMTP, PayPal/PayID configuration, live PayPal validation and selected SMS provider readiness remain
  authoritative server checks. Native validation does not guess deployment/provider settings.
- Disabling pay-at-restaurant or required mobile verification requests explicit confirmation, following React.
- Save is available only with a valid dirty draft; duplicate submissions and editing during save are blocked.
- Successful PUT is decoded as the authoritative new baseline/version, including normalized URL.
- Errors preserve edits and never display success. HTTP 409 instructs reload/review; malformed responses
  fail closed. A lost write response is explicitly described as uncertain; reload to confirm rather
  than blindly retry. Cancel restores the last confirmed values without I/O.
- Server database persistence is shared with React. Android does not create duplicate preferences/tables.

## Automated verification

Final commands executed:

```bash
ANDROID_SERIAL=emulator-5554 ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

| Check | Final result |
| --- | --- |
| Debug APK | PASS |
| Unit tests | PASS: 93 executed, zero failures (36 new Business Settings cases plus 57 existing) |
| Lint | PASS: zero errors; 73 warnings (including two new background-overdraw warnings) |
| Instrumentation APK | Compiled successfully |
| Connected emulator API 37 / Android 17 | PASS: 31 executed, zero failures: 9 Business Settings, 6 sidebar, 6 printer, 9 authentication, 1 context |
| Physical Samsung tablet | Not executed: no physical device connected in adb devices |
| git diff --check / staged check | PASS; no staged changes |

The final combined Gradle run completed successfully. Emulator orientation and recreation assertions
were executed, not merely compiled. Unit result XMLs and the connected XML under
app/build/outputs/androidTest-results/connected/debug provide the detailed results. Existing build
configuration and printer authorization files are unchanged.

Unit tests added:

- BusinessSettingsViewModelTest: 22 cases covering initial/loading/failure state, all-field initialization,
  text/checkbox changes, dirty/save availability, authoritative saves and version updates, failed-save
  draft preservation, conflicts, cancel, URL/email/control/length/dependency validation, duplicate prevention,
  unauthenticated denial, expiry/revocation/stale results, session isolation and retained section state.
- BusinessSettingsApiTest: 4 cases for exact mapping, payload allowlisting, missing fields and invalid booleans.
- BusinessSettingsAuthorizationTest: 6 cases using fake identities/transport, ADMIN/non-ADMIN/no-session
  decisions, queued-operation denial, logout during save and backend revocation.
- BusinessSettingsHttpTest: 4 MockWebServer cases for exact GET/PUT, bearer, CSRF/cookie/version contract,
  revocation between CSRF and PUT, backend error propagation and no write replay.

Instrumentation adds BusinessSettingsUiTest and FakeBusinessSettingsRepository and extends the existing
test-only TestStaffApplication. Production cannot select these fake repositories. UI cases cover
expanded/collapsed navigation, native controls, save/cancel/failure/reload, draft and section recreation,
dirty navigation and recreated dialogs, both orientations with completely visible actions, logout
and printer navigation. Existing authentication, sidebar and printer regressions are included.

The first emulator run exposed a genuine new layout defect: a plain horizontal action row squeezed
Save to zero width on a narrow pane. It was replaced by wrapping Flow; original visibility/click
assertions were preserved. The targeted eight-case rerun passed. No synchronization delays or weakened
assertions were added to hide that defect.

The additional dialog-recreation case initially selected the unfocused Activity window while the
restored dialog owned focus. Lifecycle logs confirmed Activity recreation and restoration without an
application crash. The test now explicitly uses Espresso's isDialog root matcher, retaining the same
visibility and destination assertions. Its targeted rerun and the final full 31-case suite passed;
production dialog behavior required no change.

## Manual verification

1. Build for an authorized **non-production** HTTPS backend with existing configuration APIs:
   `./gradlew :app:assembleDebug -PapiBaseUrl=https://your-test-backend.example/`.
   The project default is a deployed URL; this task did not send settings writes to it.
2. Run normally and sign in with an existing backend ADMIN; do not create/reset real credentials for this test.
3. Open Settings → Business Settings in the expanded sidebar and then from the collapsed flyout.
4. Compare all 16 values with React on the same test backend. Toggle sections and scroll to Payment methods.
5. Edit the URL and checkboxes; ensure unsaved state and Save/Cancel availability update. Cancel and verify
   the saved values return without a request.
6. On the test backend, explicitly save a harmless approved change; verify normalized saved values,
   confirmation and persistence after leaving/reopening and via React.
7. Test missing staff email, invalid URL, SMS without verification, missing providers/payment methods,
   and a concurrent edit from React. Errors must retain edits; a version conflict requires reload/review.
8. Attempt Orders navigation with a dirty form. Stay retains the draft; Discard proceeds. Recreate while
   the dialog is open. Dirty Reload and system Back also require confirmation.
9. Rotate portrait/landscape with a draft and collapsed sections; verify retained draft/sections, scrolling,
   visible actions and normal sidebar/printer navigation.
10. Sign out or invalidate the session during a delayed fake/test request. Protected content disappears
    and a delayed result cannot restore it. Never trigger real notification/payment/printer tests.
11. For Samsung Galaxy Tab A9+, wake/unlock it manually before connected UI tests; confirm a full-screen
    Activity when testing orientation. No physical tablet was connected during this implementation run.

## Known boundaries

No live backend save was performed; deployment-specific validation and cross-client persistence still
need the controlled manual test above. Tablet hardware verification remains pending when disconnected.
Provider configuration, credentials, diagnostics, audit UI, full RBAC and process-death draft restoration
are outside this milestone. Backend remains the final validator; no required backend change was found.

Recommended commit: `feat(settings): add native backend-managed business settings`

All changes remain uncommitted.
