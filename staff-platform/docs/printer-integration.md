# Printer integration

> Historical printer milestone report for commit 249bd8b. The subsequent
> [authentication integration](authentication-integration.md) now binds printer permissions to
> backend-verified ADMIN sessions and gates the whole shell behind login. The deny-only/unauthenticated
> screen descriptions below record the earlier milestone, not the current application behavior.

## Finalization status

Settings → Printer (`settings.printer`) opens `PrinterFragment` inside the existing shell,
including without authentication. The navigation provider, sidebar renderer, chevrons, flyout
callbacks, and shell ViewModel are unchanged.

**The current policy remains authenticated ADMIN only.** Until StaffPlatform has a real session
provider, every production printer operation is denied by default. The screen stays available for
inspection and explains why management actions are disabled. Navigation visibility and Android
runtime permissions do not grant printer authorization. No account, role framework, credentials,
unlock flag, preference, or Intent-based bypass has been added.

The injection constructor of the printer ViewModel is package-private. Test-only authorization
providers and the instrumentation construction bridge live exclusively in `src/test` or
`src/androidTest`; they are not in the application APK.

## Provenance

Read-only source:
`/home/gnostex/Sync/Documents/nakorn/application/nakorn-thai/android-staff`

The following source Java classes under
`app/src/main/java/au/com/nakornthai/staffapp/printing/`
were reused with the destination package `dev.techlabs.staffplatform.printing`:

- `model/PrinterProfile.java`, `model/PrinterCapabilities.java`
- `data/PrinterConfigurationRepository.java`
- `connection/PrinterConnection.java`, `PrinterConnectionManager.java`,
  `AndroidPrinterConnections.java`, `NetworkPrinterConnection.java`, `BluetoothPrinterConnection.java`
- `driver/PrinterDriver.java`, `PrinterDriverRegistry.java`,
  `EscPosPrinterDriver.java`, `UnsupportedPrinterDriver.java`
- `diagnostics/PrinterDiagnostics.java`
- `discovery/PrinterDiscovery.java`, `NetworkPrinterDiscovery.java`, `BluetoothPrinterDiscovery.java`
- `formatting/TestDocketFormatter.java`

The source `ui/PrinterManagementViewModel.java` was adapted to an injectable authorization/storage/
transport boundary. Its single worker executor, diagnostics journal, busy state, profiles, messages,
draft, and lifecycle cleanup remain. The source `ui/PrinterManagementFragment.java` was adapted into
`features/printer/PrinterFragment.java`, removing dependencies on the source Activity/NavController/
authentication screen while retaining the management workflow and permission checks.

The source XML layout structure and field IDs were inspected through Android Studio search.
Full reads of source XML/Gradle files repeatedly timed out; source manifest/dependency declarations
were inspected through indexed search. Destination XML uses the same fields and workflow with a
vertical editor and vertical action buttons, without copying the source dashboard theme dependencies.
The standalone source test formatter is reused unchanged, including its restaurant heading.

## Destination changes

- `MainActivity.java`: one Fragment mapping for `settings.printer`, with the existing instance guard.
- `printing/**`: reused transport, profile, repository, discovery, driver, diagnostics, formatter, and ViewModel.
- `features/printer/PrinterFragment.java`: view-lifecycle LiveData observers and user actions.
- `res/layout/fragment_printers.xml`, `item_dashboard_printer.xml`, `item_dashboard_action.xml`:
  scrollable profile/editor UI and action rows.
- `res/values/printer_strings.xml`: screen guidance and docket layout choices.
- `app/build.gradle.kts`: view binding and Gson. No printer vendor SDK is needed.
- `AndroidManifest.xml`: optional Bluetooth hardware; Internet, version-scoped Bluetooth/location
  permissions, and Android 17 local-network permission.
- `PrinterIntegrationTest.java`, `PrinterNavigationTest.java`: fake-transport and UI regression coverage.
- Existing navigation tests: update obsolete General/Printing names and IDs to the current
  Business Settings/Printer definitions. Assertions and navigation coverage are retained.

## How it works

```text
SidebarRenderer.OnNavigationClick.onNavigate("settings.printer")
  → MainViewModel.selectNavigation(...)
  → existing selectedNavigation LiveData observer
  → FragmentTransaction.replace(mainContent, new PrinterFragment()).commit()
  → PrinterFragment obtains the Activity-scoped PrinterManagementViewModel
  → ViewModel loads profiles on its worker executor
  → profiles/message/busy LiveData update the current Fragment view
```

The Fragment gathers and validates editable profile fields. The ViewModel owns storage and executes
diagnostics off the main thread. Diagnostics resolve a driver and open a connection through
`PrinterConnectionManager`. The Fragment and sidebar never open sockets directly.

Profiles use device-private SharedPreferences (`printer_profiles_v1`, key `profiles`) and a versioned
JSON envelope. Malformed/future schemas are retained and block overwriting. Saved profiles survive a
new ViewModel/app launch. The Activity-scoped ViewModel retains the editor draft and in-flight operation
across rotation; observers belong to the current view lifecycle. The draft is reapplied after view-state
restoration so restoration does not silently clear compatibility confirmation. Drafts are not guaranteed
after process death.

## Implemented capabilities (gated by the ADMIN policy)

- Multiple profiles: add/edit/remove/enable/disable.
- LAN hostname/IP and configurable TCP port (default 9100).
- Paired Bluetooth Classic secure RFCOMM SPP.
- LAN advertised-service discovery and Bluetooth discovery, explicitly started and cancellable.
- Paper width 58/80 mm, timezone, Kitchen/FOH assignment, and saved docket layout choice.
- Connection test: opens/closes the transport without sending print data.
- Operator-confirmed generic ESC/POS ASCII test docket; requires explicit confirmation each time.
- Persisted diagnostic text/time, a single-operation gate, bounded DNS/connect/write work,
  cleanup, and no automatic retries after uncertain transmission.
- Runtime permission rationale/denial recovery. Permission grants require the user to select the
  operation again; they never automatically print. Android 17 LAN access is gated using
  [ACCESS_LOCAL_NETWORK](https://developer.android.com/privacy-and-security/local-network-permission).

## Authorization boundary and future session integration

`printing/auth/PrinterAuthorization.java` is the small adapter contract. It exposes explicit
CONFIGURE, DISCOVER, CONNECT, DIAGNOSE, and PRINT operations, an opaque session-incarnation key,
and change notifications. The only production provider today is `DENY_ALL`. The role check belongs
in the future session adapter, not in Fragments, navigation, repositories, or transports.

`PrinterAccess.Lease` captures the session at request time. Every operation must remain authorized
under that same incarnation. Logout followed by another login, including the same user, cannot
revive an old queued request. Providers must be thread-safe, check validity/expiry, publish state
before notifications, and change the incarnation on session/role/permission changes.

| Boundary | Enforcement |
| --- | --- |
| Configuration repository | CONFIGURE at entry and immediately before store commit; queued owner lease also rechecked |
| Connection service | CONNECT before opening, after opening, and throughout use; raw transports are package-private |
| LAN/Bluetooth opening | Captured authorization checked before DNS/connection steps; existing connection timeouts retained |
| Connection send | PRINT plus the original connection lease checked immediately before sending |
| Diagnostics | DIAGNOSE + CONNECT (+ PRINT for printing), request-time session binding, checks after journaling and before send |
| Diagnostic persistence | CONFIGURE; results after revocation are shown in LiveData without unauthorized profile writes |
| Discovery | DISCOVER before constructing/starting transport, before subsequent service resolution/scan starts, and before publishing callbacks |

`AuthorizedPrinterConnections` closes open transports on revocation and unsubscribes on close.
`AuthorizedPrinterDiscovery` stops discovery on its callback executor and discards callbacks from
stopped/revoked generations. Fragment view destruction stops discovery. ViewModel clearing invalidates
leases, closes authorization subscriptions, and shuts down workers after bounded in-flight work.
Authorization changes clear unsaved editor drafts on the main thread and refresh the UI.

Bytes already submitted to the OS cannot be recalled. Revocation during a write closes the
connection and reports an uncertain outcome with no automatic retry. An in-flight connect may take
its existing bounded timeout to return, but a revoked request cannot subsequently send data.
Configuration checks occur immediately before commit; a commit that already began while authorized
is not treated as a transaction that can be rolled back on later revocation.

Next steps for real authentication/RBAC:

1. Build the session provider separately, with authenticated identity, validity/expiry, logout, and
   trusted role information. Keep printer access denied for missing, expired, disabled, or non-ADMIN sessions.
2. Implement `PrinterAuthorization` as an adapter to that provider. Initially grant these printer
   operations only to valid ADMIN sessions; do not infer grants from menu membership or device permissions.
3. Supply one adapter instance to the repository, connections, diagnostics, and discovery through the
   printer ViewModel factory in `printing.ui`. Replace the default binding only when real session data exists.
   Do not make the test factory/providers part of production.
4. Notify on logout, expiry, role/permission changes and new login. Use a new incarnation, not a stable user ID.
5. Add adapter tests for ADMIN/non-ADMIN, invalid/expired/disabled sessions, concurrent revocation,
   same-user re-login, and process recreation. Keep boundary regression tests and deny defaults.
6. Perform approved physical printer and permission/discovery tests before production use.

Additional finalization files: `auth/PrinterAuthorization.java`, `auth/PrinterAccess.java`,
`connection/AuthorizedPrinterConnections.java`, `discovery/AuthorizedPrinterDiscovery.java`,
`PrinterAuthorizationTest.java`, test-only `TestPrinterAuthorization.java` in each test source set,
and instrumentation-only `printing/ui/TestPrinterViewModels.java`.

## Unsupported or deliberately excluded

- BLE is discovery/profile storage only: no GATT printing or connection testing.
- Thai/non-ASCII text, raster/QR/barcode jobs, printer status queries, and device-verified protocol
  identification are not implemented by this source test driver.
- Successful send does not prove physical output. IPP/LPR advertisements do not imply raw ESC/POS.
- Source order workflows/automatic kitchen dispatch and their order-specific ESC/POS formatters were
  not imported: StaffPlatform currently has placeholder destination Fragments, not that order domain.
  Assignment and layout preferences are preserved but do not enable automatic order routing.
- The source test docket is printable ASCII plus newlines; it does not issue a cut command.
  Source order formatters include ESC/POS emphasis/size and GS V partial-cut commands; those
  order-only commands are outside this integration.
- Physical LAN/Bluetooth connectivity, discovery behavior, pairing, paper rendering, and hardware
  failure recovery require later operator-approved printer testing.

## Final verification — 2026-11-17 (Australia/Melbourne)

| Check | Result |
| --- | --- |
| `./gradlew :app:assembleDebug` | Passed; final debug APK built |
| `./gradlew :app:testDebugUnitTest` | Passed: 32 tests (16 authorization, 9 printer functionality, 6 navigation, 1 existing sample) |
| `:app:assembleDebugAndroidTest` | Passed; instrumentation APK compiled |
| `:app:lintDebug` | Passed: no errors; 60 warnings, primarily localization, dependency and existing layout/resource issues |
| `:app:connectedDebugAndroidTest`, Android 17/API 37 emulator | Passed: all 13 cases executed, no skips |
| `:app:connectedDebugAndroidTest`, Galaxy Tab A9+ SM-X210/Android 16 | 9 passed, 4 failed; two failures were blocked in keyguard setup before the test bodies |
| `git diff --check`, `git diff --cached --check` | Passed; index is empty |

Printer UI test results:

| Test | Emulator | Galaxy Tab A9+ |
| --- | --- | --- |
| `startupAndPrinterScreenRemainAccessibleWithNoSession` | Passed | Passed |
| `sessionRevocationClearsDraftAndRejectsFurtherOperations` | Passed | Passed |
| `configurationAndUnsavedDraftSurviveRecreationAndFreshViewModel` | Passed | Passed |
| `diagnosticsUseFakeTransportAndRetainResultAfterRecreation` | Passed | Passed |
| `missingAuthorizationCannotSaveOrOpenTransport` | Passed | Passed |
| `printerRoutesFromExpandedAndCollapsedMenusInBothOrientations` | Passed | Orientation setup timeout |

Tablet failures from the actual result XML:

- `chevronsSupportIndependentParentsAndNestedScrollableChildren`: keyguard stayed locked during
  the existing readiness check; the test body did not run.
- `chevronsFollowMenuStateAcrossRotationAndRailMode`: same keyguard setup failure; body did not run.
- `settingsChildrenRemainReachableAcrossOrientationChanges`: Activity did not become interactive
  in the requested portrait window orientation.
- `printerRoutesFromExpandedAndCollapsedMenusInBothOrientations`: timed out in the rotation
  helper before reaching menu assertions.

These are device/readiness and orientation precondition failures, not evidence of a printer-operation
defect. Earlier tablet investigation identified Samsung desktop/freeform windows retaining bounds
while the display rotated. An unlocked, normal fullscreen tablet rerun is still needed; physical
portrait/landscape verification is not being claimed as passed. Assertions, keyguard safeguards,
and global desktop settings were not weakened or changed.

The 16 new authorization unit tests verify default denial, no denied writes or transport/discovery
creation, explicit operation grants, request-time session binding, queued work after re-login,
revocation during connection/journaling/writing, stale discovery callback suppression, subscription
cleanup, and executor rejection. The original printer tests still verify persistence, validation,
ASCII/timezone/width formatting, compatibility gating, bounded writes, and no automatic retries.

All automated printer operations use fake connections/discovery or are rejected before hardware
construction. Android OS permission prompts, actual discovery, Bluetooth pairing, physical connections,
and hardware output remain unverified. Hardware exception paths are compiled but not exercised
against printers. Source repository files were not modified or built. No printer command was sent.

## Commit readiness

Safe as an **intermediate development milestone**, with production printer operations locked.
No known authorization bypass remains in the reviewed application paths. This is not a production
printer release: a real authenticated ADMIN session adapter, physical printer verification, and the
tablet environment rerun remain outstanding.

Reviewed tracked differences: view binding/Gson, relevant manifest permissions, one Fragment mapping,
and navigation-test expectations matching the current provider. The sidebar production implementation
was not changed. New files were reviewed separately because `git diff --stat` excludes untracked files.

Git review found 5 modified tracked files and 34 new untracked files, with nothing staged. The tracked
stat is 44 insertions and 20 deletions; it does not include the new subsystem, tests or this document.
All changes are left uncommitted and unstaged. Include the new files when preparing a future commit.

Recommended Conventional Commit message:

```text
feat(printer): integrate admin-gated printer management
```

## Manual verification on Samsung Galaxy Tab A9+

1. Open Settings → Printer through the expanded sidebar, then through the collapsed Settings flyout.
2. Rotate between portrait and landscape; verify Printer remains selected, Settings is highlighted,
   and sidebar width/expanded-menu state remain independent.
3. Check Dashboard, Orders, and Settings still display their existing Fragments.
4. Production currently displays an authorization-lock message and disables Add/management actions.
   Do not interpret this as a printer connection failure.
5. After real ADMIN session integration, add a manual profile without testing/printing. Rotate while
   editing and after saving; reopen the screen and relaunch the app to check persistence.
6. Check Bluetooth permission denial/recovery and discovery cancellation only when explicitly intended.
7. Do not choose Test Connection or confirm Print Test Docket against real equipment until the
   operator authorizes that hardware test. Never automatically retry an uncertain job.
