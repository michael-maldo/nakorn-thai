# Restaurant Menu catalog loading correction

## Confirmed reproduction and limits

The original code failed on valid backend read data:

```text
java.lang.IllegalArgumentException: description: required, maximum 10000 characters.
RestaurantMenuApi.required → request("item", row)
→ RestaurantMenuRepository.Catalog
```

The regression was first run against the original code and failed with this exact exception. It passes after the correction.

The affected response is **GET /api/staff/menu/items**, specifically a nullable item description. This is a local read-validation failure, not evidence of a failing HTTP status. Mock HTTP regression verifies the response with HTTP 200. The physical tablet was not connected (`adb devices -l` listed only the emulator), so its actual HTTP statuses/Logcat could not be captured. No claim is made that a newly built APK was installed or verified there.

Backend evidence, inspected read-only:

- `backend/src/main/resources/db/migration/V20__extend_main_menu_numbered_items_and_drinks.sql:25–31` explicitly makes descriptions optional and drops NOT NULL.
- Lines 149 onward seed rice, sides, desserts and drinks with NULL descriptions.
- `menu/getitem/MenuItemResponse.java` returns description as a nullable String; the GET controller does not apply write validation.
- `MenuAdminService.list/response` returns the persisted value unchanged.
- React `MenuItemList.jsx` renders this data without running the save validators.
- `CreateMenuItemRequest.java` still requires a nonblank description for saves. Read and write semantics therefore differ. Android preserves the existing save rule; no backend change was made.

## Execution flow and disabled Create Item

1. RestaurantMenuFragment creates its Fragment ViewModel and observes state.
2. ViewModel captures the verified ADMIN session key and loads through RestaurantMenuRepository.
3. SessionManager verifies that key before serialized background work and after completion; HttpAuthBackend uses the existing bearer/cookie client.
4. Initial requests are Items, Collections and Option Groups.
5. Previously Catalog called `RestaurantMenuApi.request("item", row)` on every received item. That save-request validator rejected a valid null description and threw before a catalog could be adopted.
6. SessionManager completed the future exceptionally. ViewModel set a generic message and retained a null catalog.
7. Fragment's old `editable` condition required a non-null catalog, so Create Item stayed disabled. This reproduction is not caused by busy state, missing authorization or an object/array root mismatch.

Generated debug BuildConfig confirms the configured base URL is `https://nakorn-thai.tech-labs.dev/`. No URL, auth header, refresh-cookie or CSRF configuration was changed.

## Endpoint contracts

| GET | Actual root | Dependency |
| --- | --- | --- |
| `/api/staff/menu/items` | Object: items, categories, collections | Required for item data and category/membership choices |
| `/api/staff/menu/collections` | Array of collection configuration views | Required for this screen's collection/membership workflows |
| `/api/staff/menu/option-groups` | Array of shared group/choice views | Required only for option operations |

The original protectedJson/object and protectedArray/array choices matched the controllers. They were not swapped. The new narrow raw-response read method preserves those root expectations while retaining HTTP status when parsing fails.

React initially reads Items and Collections; its option editor reads groups separately. Android had unnecessarily made a group-library outage fatal to the initial Items screen.

## Focused corrections

- `MenuCatalogDecoder` validates response structure independently of form submission. Nullable/omitted descriptions remain null/omitted; Android does not fabricate descriptions, categories, memberships or collections.
- `MenuResponseException` identifies a fixed endpoint and field path without echoing response values.
- Catalog now represents unavailable optional groups as **null plus an explicit error**, never an invented empty library.
- Non-authorization group failures permit the required catalog to load. The UI reports the unavailable endpoint and hides option actions; the ViewModel also rejects option operations at its boundary.
- Any 401/403 still fails the load and follows existing SessionManager revocation handling. Old-session results remain rejected.
- Item and collection reads remain required. Their failures block Create; a legitimately empty category list also blocks item creation. Create Collection remains possible when its required data is valid.
- Create Item now uses one state predicate: verified ADMIN, no busy/reload block, valid required catalog and at least one category.
- ViewModel preserves safe endpoint-specific read/parsing details and actionable HTTP/network errors instead of replacing them all with the generic message.
- Existing navigation, pricing, persistence requests, CSRF and mutation behavior were not rewritten.

## Safe structured diagnostics

Logcat tag: **MenuLoad**. Scope: the three initial catalog GETs.

Recorded fields: method, fixed endpoint path, HTTP status (or unavailable), exception class, fixed sanitized description, and location. Semantic decoding reports paths such as `$.items[0].categoryId`; syntax errors include numeric line/column when Gson supplies them.

No Authorization headers, passwords, bearer/CSRF tokens, cookies, request/response bodies, raw server error messages or throwable stack traces are logged. HTTP error bodies are closed without extracting their contents. Authentication errors remain ApiFailure objects so existing 401/403 handling is preserved.

## Tests

The original failing null-description regression was executed before the fix.

New regression coverage includes null/omitted descriptions without changing save validation; malformed required fields and endpoint-specific locations; every initial endpoint's correct root, wrong root, malformed JSON and HTTP error behavior; preserved bearer headers and 401/403 exception identity; redaction canaries; optional group unavailability without fake data; required-read failures; ADMIN/no-session/busy/missing-category Create enablement; and UI rendering/option-action gating without live writes.

Final verification on 17 November 2026:

| Check | Result |
| --- | --- |
| `./gradlew :app:assembleDebug` | Passed |
| `./gradlew :app:testDebugUnitTest` | 326 passed, 0 failed/skipped across 27 classes |
| `./gradlew :app:lintDebug` | Passed: 0 errors, 81 warnings |
| Relevant emulator UI suite | 19 RestaurantMenuUiTest tests passed, 0 failed/skipped on API 37 |
| Original null-description regression before fix | Failed as expected with the exact IllegalArgumentException quoted above |
| Git diff whitespace check | Passed; no staged changes |
| Physical Samsung | Not connected; no device Logcat or physical confirmation possible |

The emulator command used `ANDROID_SERIAL=emulator-5554 ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuUiTest --console=plain`.

Only the relevant 19 UI tests were executed for this correction; the historical full-suite result in the original integration document is not presented as a new run. All JVM tests, including existing feature regressions, were run. A final independent build/unit/lint invocation passed after the last HTTP contract test was added.

Files added: `MenuCatalogDecoder.java`, `MenuResponseException.java`, `shared/network/MenuReadDiagnostics.java`, `MenuCatalogLoadingTest.java`, this report.

Files modified: menu Repository/ViewModel/State/Fragment, `HttpAuthBackend.java`, `ProtectedApi.java`, menu ViewModel/HTTP/authorization/UI tests, and the integration documentation link. Authentication policy, CSRF writes, sidebar/navigation, backend, build configuration and other features remain unchanged.

## Manual physical-device confirmation

1. Connect and manually unlock the Samsung tablet.
2. Run the reviewed debug build through the IDE when ready; this task did not deploy it.
3. Filter Logcat by `tag:MenuLoad` in Android Studio, or use `adb -s <connected-serial> logcat -s MenuLoad:I`.
4. With the existing ADMIN session, open Settings → Restaurant Menu and tap Refresh data only.
5. Confirm Items/Collections return 200 and nullable-description items are shown. Create Item should be enabled if categories exist.
6. If options are unavailable, verify the explicit warning and absence of option actions; do not treat an unavailable library as empty.
7. Do not press Save, Archive, Upload or any diagnostics/payment/printer action while checking loading.

No live menu write, upload, archive, payment, notification, printer operation or backend modification was performed. All changes remain uncommitted.
