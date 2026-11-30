# Native Restaurant Menu integration

Loading correction: see [restaurant-menu-loading-fix.md](restaurant-menu-loading-fix.md). Backend V20 permits null item descriptions on reads; response validation is separate from save validation. Required item/collection reads still fail closed. An unavailable optional option-group library is reported explicitly and blocks option operations, rather than blocking Create Item.

## Reference investigation

Reference repository was read-only: `/home/gnostex/Sync/Documents/nakorn/application/nakorn-thai`. Git status in StaffPlatform was clean before edits. No reference files, live menu records, credentials, backend settings or database structures were changed.

The functional reference is the active `frontend/src/domains/menu` implementation, not its prototype copy. No screenshot attachment was available in the conversation.

### React execution flow

- `pages/MenuAdminPage.jsx`, `model/menuAdminNavigation.js`: routes `#/staff/menu/items`, `#/staff/menu/items/new`, item UUID/section routes, and analogous `#/staff/menu/collections` routes. Item sections include overview, pricing, collections, images and options; collection sections include overview, availability, categories and items.
- `hooks/useMenuAdminData.js`: loads the staff item dashboard and collection configuration. Mutations persist independently; after commitment, both authoritative reads run again. Refresh failure after a committed mutation blocks further changes. Conflicts require reload. This is not a batch-edit API.
- `components/MenuItemList.jsx`: local case-insensitive name/category search, current/all/published/draft/archived filtering, visible count, item/category/price/status/availability/membership columns.
- `components/MenuItemEditor.jsx`: separate draft from loaded item, overview/pricing/membership editing, create then configure extras, save/cancel, archive confirmation, restore through status. Editing names/descriptions causes backend allergen-review invalidation.
- `components/MenuItemOptionEditor.jsx`, `hooks/useItemOptionAdmin.js`, `model/itemOptionPrices.js`: reusable groups/choices, atomic create-and-assign, assignment selection rules and per-item prices, shared-choice editing and assignment removal. Blank option prices exclude a choice; zero means included free.
- `components/MenuCollectionList.jsx`: name/slug search and backend-evaluated availability.
- `components/MenuCollectionOverview.jsx`: name, slug, description, status, active, display order; new collection timezone defaults from existing restaurant-timezone metadata.
- `components/MenuCollectionAvailability.jsx`, `MenuScheduleEditor.jsx`: broad UTC validity instants, restaurant-local cutoff, separate collection schedule timezone, weekly/specific-date rules, all-day or overnight windows, independent versioned rule operations.
- `components/MenuCollectionCategories.jsx`: placement of existing canonical categories, display order, versioned editing/removal; used placements must be reassigned before removal.
- `components/MenuCollectionItems.jsx`: membership of existing items, collection category placement, integer-cent default-variation override and display order. Removing membership does not delete the canonical item.
- `components/MenuImageEditor.jsx`, `MenuPhoto.jsx`, `model/menuPhotoLayout.js`: JPEG/PNG replacement and metadata-only changes, independent save, focus/zoom/rotation, 1.45:1 public-menu preview frame.
- `api/menuApi.js`: existing bearer identity-aware fetch, cookies, CSRF immediately before writes, status/error handling, 204 support.
- `hooks/useMenuAdminForm.js`: draft/dirty tracking, cancel and navigation protection.

### Backend implementation

Inspected `menu/getitem/GetMenuItemController` and `MenuItemResponse`; create/update controllers and `CreateMenuItemRequest`; `infrastructure/MenuAdminService`; `configuremenu/MenuConfigurationController`, `MenuConfigurationHandler` and `MenuConfigurationRequest`; `updateitem/MenuImageController`; `infrastructure/MenuImageService`, `MenuItemMapper`, `MenuItemVariationJpaEntity` and `MenuCollectionJpaEntity`.

The existing JPA catalog persists canonical items, active variations/prices, images, collections, category placements, memberships, schedule rules, reusable option groups/choices and item/group assignments. Catalog locking and inherited versions protect concurrent updates. No Android database or parallel catalog was introduced.

Existing Spring Security requires ADMIN on `/api/staff/menu/**` and retains CSRF. Public media is served separately under `/media/menu/{uuid}.jpg`.

## Existing API contracts

Paths are relative to the existing configured HTTPS backend.

| Method | Path | Contract |
| --- | --- | --- |
| GET | `/api/staff/menu/csrf` | `headerName`, `token` |
| GET | `/api/staff/menu/items` | Dashboard `{items, categories, collections}` |
| POST | `/api/staff/menu/items` | Item request; 201 `{id}` |
| PUT | `/api/staff/menu/items/{id}` | Versioned item request; 204 |
| DELETE | `/api/staff/menu/items/{id}?version=N` | Archive, 204 |
| GET | `/api/staff/menu/collections` | Array of collection configuration views |
| POST / PUT | `/api/staff/menu/collections[/{id}]` | Collection DTO; resource response |
| DELETE | `/api/staff/menu/collections/{id}?version=N` | Archive collection |
| POST / PUT | `/api/staff/menu/collections/{collection}/schedules[/{id}]` | Schedule DTO |
| DELETE | `/api/staff/menu/collections/{collection}/schedules/{id}?version=N` | Remove rule |
| POST / PUT | `/api/staff/menu/collections/{collection}/categories[/{id}]` | Category placement DTO |
| DELETE | `/api/staff/menu/collections/{collection}/categories/{id}?version=N` | Remove unused placement |
| PUT | `/api/staff/menu/collections/{collection}/items/{item}` | Membership DTO |
| DELETE | `/api/staff/menu/collections/{collection}/items/{item}?version=N` | Remove membership |
| GET | `/api/staff/menu/option-groups` | Shared group/choice views |
| GET | `/api/staff/menu/items/{item}/option-groups` | Item assignment resources |
| POST | `/api/staff/menu/items/{item}/option-groups` | Atomic create group/choices and assign, including item prices |
| PUT | `/api/staff/menu/items/{item}/option-groups/{group}` | Assignment rules and prices, assignment + group versions |
| DELETE | `/api/staff/menu/items/{item}/option-groups/{group}?version=N` | Remove assignment and its item-specific prices |
| POST / PUT | `/api/staff/menu/option-groups/{group}/options[/{id}]` | Shared choice name/code/active/order |
| POST multipart | `/api/staff/menu/items/{item}/image` | Optional file + version, alt, focusX, focusY, zoom, rotation; 204 |
| GET | `/media/menu/{uuid}.jpg` | Existing public image bytes |

Backend group administration also has group-level edit/deactivate endpoints, but React's item editor does not expose a separate global group administration screen. Android follows the item-centric workflow rather than inventing one.

### DTOs and validation

**Item**: name (required, 150), slug (required lowercase hyphenated words, 180), description (required, 10000), canonical category UUID, status `DRAFT|PUBLISHED|ARCHIVED`, available boolean, non-negative displayOrder int, up to 100 collection UUIDs, existing version, prices.

**Prices**: active variation UUID + decimal AUD amount, maximum 7 integer/2 fractional digits. Existing names/IDs remain read-only. An unpriced item may receive one new standard price with null ID. Additional variation creation, rename, deletion and variation availability editing are not supported by the React item editor or these item-update contracts.

Backend stores minor units using Long. Android uses BigDecimal and exact decimal-to-minor conversion without floating-point currency arithmetic or silent rounding. Collection overrides are nullable non-negative Long cents; blank inherits the base variation price, zero means free. Other variations and option surcharges are unaffected.

**Collection resource**: `{id, version, data}`. Data has name/slug/optional description/status/active/order, timezone, nullable startsAt/endsAt UTC instants and nullable whole-second dailyCutoffTime. End must follow start. Restore by changing status. No destructive collection deletion is introduced.

**Collection view**: collection resource, schedules/categories/memberships arrays, availability, orderingAvailability, restaurantTimezone and restaurantOpen. Native UI uses backend availability results; published/active is not interpreted as currently orderable.

**Schedule**: ruleType WEEKLY or SPECIFIC_DATE; matching dayOfWeek (Monday=1) or local specificDate; paired nullable whole-second start/end times; active/order/version. Both times blank means all day. Different endpoints allow overnight windows belonging to the starting day. Collection timezone applies to rules; restaurant timezone applies to cutoff and restaurant availability.

**Placement**: categoryId/order/version. Existing canonical categories are selected; no unsupported canonical-category creation API is invented. Duplicate/used placement conflicts remain enforced by the backend.

**Membership**: collectionCategoryId nullable UUID, priceOverrideMinor nullable Long cents, displayOrder, version. Item ID is the path parameter. Selected item memberships preserve prior placement/override when the main item form saves; unchecking removes those membership-specific settings. Backend increments item versions on membership changes.

**Options**: reusable group name/code/type, options name/code/active/order. Assignment includes minSelections (0–100), maxSelections (1–100), order, assignment version, groupVersion and prices `{optionId, priceDeltaMinor}`. SINGLE allows at most one. Item-specific prices never update another item. Required groups need a priced active choice; backend remains authoritative. New-group atomic request contains group name/code/selectionType/maxSelections/order and 1–100 choices with names/codes/minor-unit prices.

**Image**: alt required/max255; focus coordinates 0–100; zoom 1–3; rotation -180…180; item version. Upload accepts JPEG/PNG, at most 8 MiB and 16 megapixels. Backend validates decoded format/dimensions, converts to JPEG, updates image metadata and increments item version. No image-delete endpoint exists.

## Android implementation

Package `features/restaurantmenu`:

- `RestaurantMenuFragment`: Material Items/Collections tabs, recycled card list, debounced local search, filters/count, detail forms, confirmation DialogFragments, shell navigation guard and system document picker.
- `RestaurantMenuViewModel`: catalog/filter/tab/selection/drafts, request generations, validation, save/cancel/reload, independent child operations, image preparation/upload boundary, session invalidation.
- `RestaurantMenuState`: immutable emitted state; JSON drafts are copied.
- `RestaurantMenuRepository`: shared SessionManager-bound asynchronous catalog/assignment reads and versioned writes; real Backend plus test-only fakes.
- `RestaurantMenuApi`: explicit DTO whitelist, statuses, filters, exact monetary mapping and validation. It never submits read-only image/dietary metadata as item fields.
- `MenuEditorForm`: native TextInputLayouts, spinners, checkboxes and typed price controls for the supported DTOs. No raw JSON editing.
- `MenuImageFiles`: bounded background reads, decoded-header validation and downsampled previews.
- `MenuPhotoView`: clipped 1.45:1 cover frame with the same focus, layer scale and rotation as React.
- `fragment_restaurant_menu.xml`, `item_restaurant_menu.xml`, `strings_menu.xml`: native resources.

Uses the existing transitive RecyclerView dependency, ListAdapter/DiffUtil and stable UUID-derived IDs. Search is debounced 250ms; typing does not recreate the list screen or detail form. The detail form is rebuilt on editor/schema changes, not each keystroke. Detail content is bounded at 880dp and scrolls vertically in either orientation. Local form and filter state survive Activity recreation in the ViewModel; sensitive credential drafts are not part of this feature.

The existing Restaurant Menu placeholder now uses `settings.restaurantMenu`. MainActivity retains `settings.menu` as a compatibility mapping. Restaurant Scheduling's `settings.restaurants` destination remains unchanged. Sidebar rendering, flyouts, chevrons and selection architecture are unchanged.

## Files created and modified

Created production files:
- `app/src/main/java/dev/techlabs/staffplatform/features/restaurantmenu/RestaurantMenuApi.java`
- `RestaurantMenuRepository.java`, `RestaurantMenuViewModel.java`, `RestaurantMenuState.java`, `RestaurantMenuFragment.java`, `MenuEditorForm.java`, `MenuImageFiles.java`, `MenuPhotoView.java` in that package.
- `app/src/main/res/layout/fragment_restaurant_menu.xml`, `item_restaurant_menu.xml`
- `app/src/main/res/values/strings_menu.xml`

Created tests:
- `app/src/test/java/dev/techlabs/staffplatform/features/restaurantmenu/FakeMenuRepository.java`, `RestaurantMenuApiTest.java`, `RestaurantMenuViewModelTest.java`
- `app/src/test/java/dev/techlabs/staffplatform/identity/data/RestaurantMenuHttpTest.java`, `RestaurantMenuAuthorizationTest.java`
- `app/src/androidTest/java/dev/techlabs/staffplatform/features/restaurantmenu/FakeMenuRepository.java`, `RestaurantMenuUiTest.java`, `MenuImageFilesTest.java`

Modified:
- `MainActivity.java`: destination mapping and old placeholder-ID compatibility.
- `StaffPlatformApplication.java`: real menu repository factory.
- `navigation/NavigationProvider.java`: requested `settings.restaurantMenu` ID.
- `identity/data/AuthBackend.java`, `identity/data/HttpAuthBackend.java`, `shared/network/ProtectedApi.java`: narrow array/multipart/media capabilities on the existing client.
- `androidTest/.../auth/TestStaffApplication.java`: in-memory test repository injection.

Created this documentation file. No build, manifest, credential, backend, existing feature implementation or sidebar-rendering configuration was changed.

## Authentication and networking

Reuses verified ADMIN sessions, bearer tokens, origin-bound refresh cookies and CSRF from the existing identity infrastructure. No credentials, role override, second networking client or new backend were added.

Narrow extensions to AuthBackend/ProtectedApi/HttpAuthBackend support JSON-array responses, multipart upload and bounded menu-image reads on the same configured Retrofit/OkHttp client. Upload obtains current CSRF and rechecks the captured session immediately before sending. No redirect or uncertain-write replay is enabled. Image requests contain no bearer token; previews accept existing backend-origin menu media, not arbitrary external URLs.

ViewModel state and requests are tied to the captured ADMIN session key. Logout, 401/403 and session changes clear protected catalog/drafts and reject stale completions. Revocation during image preparation prevents the upload from starting. Existing SessionManager controls refresh/expiry; backend authorization remains authoritative.

## Save, Cancel, Reload and safety

All writes require deliberate native Save/confirmation or confirmed removal/archive. Image operations save independently of item details. Native forms preserve draft values on errors.

Successful saves trigger authoritative catalog reload and reopen the saved detail using current versions. A committed mutation whose reload fails is clearly distinguished from an unconfirmed write. Conflict, uncertain network failure and 5xx block further mutations until reload. No mutation is automatically retried.

Cancel restores the loaded draft without a request. Reload and leaving dirty forms require discard confirmation. Confirmation intent survives rotation in DialogFragment arguments. Existing shell logout bypasses draft guards and removes protected content.

Photo selection uses ACTION_OPEN_DOCUMENT with JPEG/PNG MIME types. No broad storage permission is requested. URI grants and non-secret selection survive configuration recreation only; process-death restoration is not promised. File read/validation/preview decoding is off the main thread. Three downsampled previews are cached in memory and cleared on session loss/Fragment destruction. Failed upload retains prior authoritative item data and selected draft without automatically retrying.

React has four presentation-only bundled fallback photos keyed to specific item IDs. These are not backend images and are not hardcoded into Android; a backend-unpictured item displays a native placeholder and can receive a selected photograph. An externally configured media CDN is not automatically fetched; the current backend uses /media/ paths.

## Verification

Executed 17 November 2026:

| Check | Result |
| --- | --- |
| `:app:assembleDebug` | Passed |
| `:app:testDebugUnitTest` | 304 passed, 0 failed, 0 skipped across 26 classes |
| New menu JVM tests | 65 passed: API 20, ViewModel 30, HTTP 10, authorization 5 |
| `:app:lintDebug` | Passed, 0 errors / 82 warnings (existing and non-blocking checks) |
| `:app:connectedDebugAndroidTest` | 85 passed, 0 failed, 0 skipped on Medium Phone API 37 / Android 17 |
| New menu instrumentation | 15 UI workflow tests + 3 image-validation tests passed |
| Existing UI regression | All 67 passed, including Restaurant Scheduling, Business Settings, PayPal, SMTP, Printer, sidebar and authentication |
| `git diff --check` | Passed |
| Staged changes | None |
| Physical tablet | Not executed: Samsung SM-X210 was Dozing / non-interactive |
| Real backend mutations and uploads | Not executed |

The final combined command was `ANDROID_SERIAL=emulator-5554 ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain`, and completed successfully. The earlier 81-test UI run also passed before the additional image bounds and collection membership tests were added.

Automated tests use test-only in-memory catalogs, fake identity/session providers, MockWebServer and generated local image fixtures. No production menu reads/writes, real image uploads, ordering, notifications, payments, SMTP diagnostics or printer operations are executed.

Unit coverage includes search/status/count, decimal precision, DTO validation, item/collection creation/editing, versions, membership/placement/ordering, overnight collection schedules, option assignments/shared choices, cancel/reload, conflicts, duplicate prevention, session revocation/stale responses, image preparation and authenticated multipart transport.

UI coverage includes native listing/forms, filtering, Save/Cancel, creation, invalid price, failed save, collection schedules, placements/memberships, options, archive confirmation, dirty navigation, Activity recreation, both orientations, collapsed navigation, unauthenticated denial/logout, and fake image-upload failure. Image tests validate actual PNG selection, unsupported data, 8 MiB limit and 16-megapixel limit. System picker selection is wired natively; external picker interaction itself should also be checked manually.

## Known limitations and manual verification

- No controlled non-production end-to-end backend write was performed. Server persistence, deployment-specific media origin and concurrent real-user behavior need a separate approved integration test.
- Physical Samsung Tab A9+ was connected but Dozing; no unlock/security settings were changed. Physical layout/picker verification remains outstanding.
- Backend DST/availability decisions remain server-owned; Android preserves local times, UTC instants and backend status rather than building a second availability engine.
- No unsupported additional variation creation, food-declaration editing, canonical-category creation, image deletion or permanent menu deletion is exposed.
- Non-secret ViewModel drafts survive rotation, not process death.
- StaffPlatform's configured backend is remote; do not use live Save/Archive/Upload actions for verification without separate authorization.

On an approved non-production backend:

1. Sign in using an existing ADMIN test account. Open Settings → Restaurant Menu in expanded and icon-only navigation.
2. Compare Items/Collections counts and values to React. Search category/name and collection slug; exercise each status including archived.
3. Create a DRAFT test item with an existing category. Edit description, availability/order and slug; observe backend validation/conflicts. Verify cancel does not write.
4. Set exact prices such as 0.01 and 15.90. Edit existing variations; verify no implicit rounding or new variation creation.
5. Assign collections. From collection details, add/edit category placements, item memberships, price overrides/order and schedules. Check that memberships preserve canonical item/other collection data.
6. Create/reuse an option group; edit item-specific prices, blank exclusion and zero-priced inclusion; edit a shared choice and inspect effects on other assignments.
7. Select a test JPEG/PNG through the system picker. Adjust focus/zoom/rotation, compare the preview with React, save independently, then reload. Test failures without losing prior saved state.
8. Archive and restore a test item/collection. Confirm historical data remains.
9. Rotate portrait/landscape with filters, edits, picker selection and confirmations. Check keyboard, scrolling and all actions on Samsung Tab A9+.
10. Simulate 409, timeout after a write, refresh failure and session expiry/logout. Ensure stale results cannot restore protected state and mutations are not replayed.
11. Verify Restaurant Scheduling, Business Settings, PayPal, SMTP, Printer, Dashboard and Orders navigation. Do not run external diagnostics or printer jobs.

Recommended Conventional Commit: `feat(menu): add native restaurant menu management`.

All changes are left uncommitted for review.
