# Restaurant Menu UI/UX parity checklist

## Scope and baseline

This inventory was created **before Android UI implementation**. React reference is read-only. Existing uncommitted catalog-loading fixes are preserved. API contracts, Repository, HTTP/auth/session/CSRF, currency conversion, versions and image transport are outside this redesign.

Source locations below are relative to `frontend/src/domains/menu/`, unless otherwise stated. The actual active staff cascade (`styles/staff.css`) overrides legacy `globals.css` menu styles.

## Parity inventory and implementation checklist

| React screen / source location | Purpose, ordered content and behavior | Existing Android gap | Native target / required change | Status |
| --- | --- | --- | --- | --- |
| `MenuAdminLayout.jsx:21–32`, `pages/MenuAdminPage.jsx:19–32` | Breadcrumb → Items/Collections navigation → MENU MANAGEMENT kicker and resource heading → Refresh data → notices/loading → screen | Fixed Restaurant Menu heading; tabs disappear in details; duplicate refresh actions | Fragment header/breadcrumb, persistent primary tabs, dynamic heading and one header refresh | Implemented; verification below |
| `MenuItemList.jsx:5–19` | Search name/category, status, Create item in one toolbar; visible count; columns Item+slug, Category, Price/variations, Status, Availability, Collections; current excludes archived | Tall full-width toolbar buttons and one multiline card blob | Width-aware toolbar, compact recycled multi-column rows with headings on wide content, labelled compact rows on narrow content | Implemented; verification below |
| `MenuCollectionList.jsx:5–17` | Search name/slug, Create collection; count; Collection+slug, Status, Active, Available now, Items, Timing, Order | Boolean/raw reason output, no timing hierarchy | Same native list surface; human-readable backend availability and timing/order columns | Implemented; verification below |
| `MenuItemEditor.jsx:10–38`, `model/menuAdminNavigation.js:2` | Saved item status/enabled metadata; sections Overview → Pricing / variations → Options & extras → Collections → Images | All item fields/prices/memberships/options below one another | ViewModel-owned section selection and guarded section navigation; render only active section | Implemented; verification below |
| Item Overview `MenuItemEditor.jsx:24–30` | Canonical item hint; Name, Slug + help, full-width Description, Category, Status, Order + help, Enabled checkbox; allergen-review hint; Save/Cancel; separate archive danger zone | Ordering differs; unrelated fields overwhelm overview; generic confirmation before every save | Explicit overview field order, outlined fields, two columns when space permits, inline validation, normal Save action; archive confirmation retained | Implemented; verification below |
| Item creation `MenuItemEditor.jsx:10,17–19,30` | Overview only; Create item & configure options; after save open new item's Options | Pricing/membership mixed into create; generic action label; returns overview | Overview-only create, purpose-specific action, open Options after successful creation | Implemented; verification below |
| Pricing `MenuItemEditor.jsx:31` | AUD hint, one labelled price per existing variation; add Standard only if unpriced; unsupported extra creation explanation; Save/Cancel | Prices buried in main form | Dedicated Pricing panel; exact existing API mapping remains unchanged | Implemented; verification below |
| Item Collections `MenuItemEditor.jsx:32` | Membership explanation, checkboxes in two columns, removal consequences, Save/Cancel | Buried checkboxes | Dedicated membership section; preserve loaded membership identifiers/overrides | Implemented; verification below |
| Options `MenuItemOptionEditor.jsx:9–39` | Heading + Reload options; Create group / Reuse group; requirement hint; assigned-group cards with names, required/optional limits, choice prices; Edit prices/rules, Edit shared choices, Remove | Every library group expanded as repetitive actions; no distinct management landing | Assigned cards only; separate reusable-group chooser and shared-choice chooser; guarded transitions | Implemented; verification below |
| Assignment `MenuItemOptionEditor.jsx:42–66` | Reusable group selector; Required/Optional selector; max (locked for SINGLE), order; optional per-choice AUD fields; blank excludes, zero free | Raw min selection numeric; unclear grouping | Native requirement select, focused assignment form and nearby hints; business normalization unchanged | Implemented; verification below |
| New group / shared choices `MenuItemOptionEditor.jsx:69–98` | Group name/code/type; MULTIPLE limit; order; numbered choice groups; add/remove; shared choice picker and global-effect warning | Ungrouped repeated fields and all choices always shown | Grouped choice blocks; distinct shared-choice picker; contextual Save/Cancel | Implemented; verification below |
| Images `MenuImageEditor.jsx:48–98`, `MenuPhoto.jsx` | File selection; 1.45 preview max360; description; focus/zoom/rotation sliders and nudge/reset controls; independent Save/Cancel | Numeric coordinate text boxes only; oversized preview | Native sliders, move/zoom/90°/reset buttons and constrained preview; existing upload and picker retained | Implemented; verification below |
| Collection detail `MenuCollectionDetail.jsx:8–16` | Status/active/count metadata; Overview → Items → Categories → Availability | All content on one long page | Distinct sections with retained navigation/drafts | Implemented; verification below |
| Collection Overview `MenuCollectionOverview.jsx:15–25` | Name, Slug/help, Description, Status, Order, Active; timezone only for new collection if needed; availability caveat; Save/Cancel | Availability/timezone/instants mixed into overview | Match overview content; keep timing fields in Availability | Implemented; verification below |
| Collection Items `MenuCollectionItems.jsx:10–40` | Heading + Add existing; search memberships; Item, category placement, override, order, Edit/Remove; explicit empty state; focused editor | Missing membership search, raw summary and stacked buttons | Dedicated membership view/search and compact action rows; preserve optional override semantics | Implemented; verification below |
| Collection Categories `MenuCollectionCategories.jsx:9–26` | Heading + Add placement; category/order/assigned count/Edit/Remove; used placement removal disabled with reason; only unused categories selectable | No assigned count or deletion gating | Dedicated placements view with those presentation constraints | Implemented; verification below |
| Collection Availability `MenuCollectionAvailability.jsx:13–33`, `MenuScheduleEditor.jsx` | Effective availability summary → UTC bounds → restaurant-local cutoff → collection timezone → Save/Cancel → schedule list/Add/Edit/Remove | Raw codes, no hierarchy; fields mixed into Overview | Summary panel and ordered sections with zone-specific help; existing local-time/Instant requests unchanged | Implemented; verification below |
| Form actions `staff/components/StaffPresentation.jsx:29–31` | Primary Save + secondary Cancel + unsaved indication at form bottom; Save disabled when clean/busy; create/child forms have specific labels | Four giant vertical buttons; generic Save confirmation | Wrapping compact action row; no duplicate refresh; keyboard/scroll-friendly field errors | Implemented; verification below |
| Guards `hooks/useMenuAdminForm.js:3–23`, `model/menuAdminNavigation.js:55–69` | Draft registration, busy prevention, dirty leave confirmation, Cancel resets, commit clears guard; native-style browser validation | Shell guard exists but section/child back navigation incomplete | Retain shell guard and add section/tab/child transitions via same ViewModel-owned state; restore confirmation intent on rotation | Implemented; verification below |
| Notices / empty / responsive | Loading, error and success feedback; empty title + hint; 2-col fields and table at wide widths, 1-col/labelled rows below680; staff touch target44 | Unstyled generic text; one-column giant form at all widths | Token-based surfaces and notices; 48dp native targets; actual content-width breakpoint, not device orientation alone | Implemented; verification below |

## Design token translation

Staff CSS: accent #245446, hover #173d33, border #c5d0c9, control border #73857a, muted #526459, white surface, radius8. Success #e7f0ea/#245446; error #fff0ee/#8d2920; warning #fff4dc/#654713. Typography: sans, 28–36 heading, 20 section, 14 body, 12 secondary. Spacing follows 8/12/16/24, form max850–880 and list max1200; preserve StaffPlatform shell.

Translate into feature-scoped Android colors/styles/dimensions and native outlined Material controls. Do not alter global authentication/other settings themes.

## Visual verification plan

Attempt local rendering of the actual React components with synthetic data and no backend calls, using temporary files outside the read-only repository. Capture equivalent native test-fixture views in landscape and portrait, including lists, overview, pricing, options, image controls, collection availability and validation/confirmation.

If browser tooling or authenticated screens cannot be rendered, report that limitation. Native screenshots must be inspected; no claim of pixel parity without side-by-side observations. Production FLAG_SECURE must remain enabled; test-only View rendering can produce fixture screenshots without disabling it.

## Safety and results

No live mutations, uploads or external diagnostics. Automated UI uses test-only repositories. Results, observed screenshot differences, completed items and remaining deviations will be added after implementation.

## Implementation notes

- Feature-scoped theme and XML surfaces translate the React staff tokens without changing the shell or other features.
- `MenuCatalogAdapter` uses stable IDs, DiffUtil, React column ordering, secondary slugs, publication badges and readable server availability. Wide content gets compact table rows; narrow content gets labelled rows.
- The retained ViewModel owns the selected editor section, independent per-tab searches, collection-member search and field validation errors. Existing repository, request mapping, decimal/minor-unit calculations, versioning and authenticated image transport are preserved.
- Row projections carry their own item/collection type while DiffUtil updates are pending; switching tabs cannot bind a collection row with item-column widths. Width-triggered rendering is deferred until after layout, and LiveData rendering is coalesced on the view queue.
- Options assignments load on opening Options, rather than blocking the Overview. This uses the same existing request and session guards. A successful item creation opens Options.
- Parent forms keep complete backend DTO drafts while rendering one section at a time. Section/tab/child navigation uses the existing dirty/busy guard. Cancel restores the relevant baseline.
- A bounded native form grid fixes measured-width inflation from weighted columns plus full-span descriptions. Rotation coverage checks that fields fit within the form.
- Normal saves no longer require a generic confirmation. Destructive actions and dirty navigation retain native confirmation dialogs.
- Image presentation adds native sliders, movement/zoom/rotation/reset controls. File validation, byte transport and authorization remain unchanged.

## Deliberate native differences and outstanding parity details

- Material tabs, dropdowns, checkboxes and dialogs replace browser links/selects and inline confirmations. The existing StaffPlatform shell remains intact.
- Child editors open in the same native section rather than duplicating React's inline HTML form positioning. Category/member/schedule resource rows use compact native action groups rather than pixel-identical tables.
- Image controls use native sliders. The existing system document picker remains; no new broad storage permissions.
- New option groups initially show one choice, with Add choice, preserving the existing Android creation default; React initially shows two.
- Collection instant/local-time fields retain the existing Android validated text representations and help rather than introducing a new scheduling or conversion layer.
- Header spacing is reduced in short windows. Long notices are bounded to protect usable content space and can be opened in full.
- Visual comparisons use synthetic fixtures and actual React components. They are design/workflow comparisons, not proof of pixel identity or production-data behavior.

## Visual review and artifacts

Actual React pages were served locally with Vite (temporary configuration and cache under `/tmp`) and a headless Chromium CDP harness. The harness replaced all `/api` fetches with synthetic responses before page initialization. The reference repository was not edited. Captures cover 1280×800 and 800×1280 CSS-pixel viewports.

Native test fixtures were captured at equivalent 1280×800 / 800×1280 dp window sizes (1920×1200 / 1200×1920 physical pixels, 240 dpi). Tests draw their own fixture View trees to a Canvas; production `FLAG_SECURE` remains enabled. Fixtures intentionally have different names/counts/prices from React; no production menu data is shown.

| Screen | React landscape | Android landscape |
| --- | --- | --- |
| Items | [React](diagrams/menu-parity/react-items-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-items-landscape.png) |
| Collections | [React](diagrams/menu-parity/react-collections-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-collections-landscape.png) |
| Item Overview | [React](diagrams/menu-parity/react-overview-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-overview-landscape.png) |
| Pricing | [React](diagrams/menu-parity/react-pricing-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-pricing-landscape.png) |
| Options | [React](diagrams/menu-parity/react-options-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-options-landscape.png) |
| Images | [React](diagrams/menu-parity/react-images-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-images-landscape.png) |
| Collection Overview | [React](diagrams/menu-parity/react-collection-overview-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-collection-overview-landscape.png) |
| Membership | [React](diagrams/menu-parity/react-membership-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-membership-landscape.png) |
| Availability | [React](diagrams/menu-parity/react-availability-1280.png) | [Android](diagrams/menu-parity/tablet-rendered-menu-availability-landscape.png) |

Portrait counterparts use React `-800.png` and Android `-portrait.png` filenames. Native captures additionally include Categories and assignment-price forms.

Observed refinements: bounded two-column fields replaced inflated GridLayout weights; recycled rows now explicitly fill the list width so columns align with headers; tabs use compact minimum widths; dropdowns retain a trailing arrow. Forms preserve the reference's section and action order. Native outlines, text sizing, scroll position, dialog presentation and shell remain visibly different. The React fixture's Options view is an empty state; native fixtures also exercise an assigned group. Assigned-card fidelity was checked against source hierarchy rather than an identical populated React screenshot.

Validation and confirmation behavior is automated, but a complete screenshot comparison of validation bubbles and confirmation dialogs remains outstanding. The API 37 invalid-price instrumentation stall below prevents claiming full visual/interaction parity.

## Verification results (2026-11-17)

- `:app:assembleDebug`: passed.
- `:app:testDebugUnitTest`: **331 passed**, zero failed/skipped. Includes authentication, authorization, menu HTTP/DTO/currency/validation, settings, scheduling, printer and navigation tests.
- `:app:lintDebug`: passed with **0 errors, 90 warnings**. No lint baseline or restricted-API suppression was introduced.
- Latest selected tablet Menu UI suite: **20 passed**, zero failed. The final fixture-capture test was also rerun successfully after adding animation settling; Collections images were refreshed. Temporary emulator size/density overrides were restored. Covers lists/search, creation, section guards, Save/Cancel, collection children, images with fake upload failure, archive confirmation, logout, collapsed navigation and portrait/landscape recreation.
- `invalidPricePreservesInputAndProducesNoWrite`: repeatedly attempted independently and in the unfiltered suite; **blocked/stalled**, not passed. Save completed, but subsequent instrumentation idle waits did not return on the API 37 emulator. Thread capture showed the main thread in `MessageQueue.nativePollOnce` and instrumentation in `Instrumentation.waitForIdleSync`. Display power was ON/Awake. This is not evidence of an ANR; the precise framework/test cause remains unresolved. Its assertions remain enabled in source, without `@Ignore`. Unit coverage verifies decimal validation, field-error state mapping, edit retention and zero repository writes. The selected successful UI command explicitly excludes this one method.
- Broader emulator run executed **90 tests: 88 passed, 2 failed** (the invalid-price method excluded). One failure exposed the new-collection header reading an ID before authoritative refresh; corrected and its creation test now passes. The other was the existing scheduling time-picker recreation test reporting a missing dialog. Its independent retry also failed with `NoMatchingRootException` after Activity recreation; it never opens Restaurant Menu, and no scheduling code was modified. This remains an outstanding regression-test failure, not a claimed pass.
- Samsung SM-X210 was connected but reported **Dozing**. No physical-device UI test, wake/unlock, deployment or printer operation was performed.
- No live backend mutations, uploads, payments, email/SMS, or physical printer I/O were used. Test repositories/transports are fakes.

Reproduce selected passing menu UI coverage on an unlocked emulator:

```bash
ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuUiTest \
  '-Pandroid.testInstrumentationRunnerArguments.notClass=dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuUiTest#invalidPricePreservesInputAndProducesNoWrite'
```

Run the excluded method separately when investigating the API 37 idle-wait issue. It is not counted as a pass.

## Final review and manual verification

Production changes for this UI task are confined to the menu Fragment/form, presentation adapter/panels, ViewModel/state, and feature XML/styles/drawables. Repository, API DTO/currency mapping, HTTP/auth/CSRF and image byte transport were not rewritten. Earlier uncommitted loading fixes in those files remain preserved and should be reviewed separately.

On a Samsung Galaxy Tab A9+, using a controlled non-production ADMIN session:
1. Open Settings → Restaurant Menu; compare Items/Collections, search and filters with React.
2. Inspect all item sections. Edit a harmless draft, switch sections, choose Keep/Discard, and rotate before saving. Cancel restores the last loaded values.
3. Inspect collection Overview, Items, Categories and Availability. Confirm restaurant-local cutoff and collection-zone help remain distinct.
4. Inspect image positioning controls using a local test image. Cancel; do not upload without a controlled test authorization.
5. Check invalid price errors and no write before correction, especially the blocked instrumentation path.
6. Navigate via expanded sidebar and collapsed flyouts, then revisit Business, PayPal, SMTP, Scheduling and Printer. Do not trigger real provider/printer diagnostics.
7. Only save fixture data against a non-production backend after review.

Recommended Conventional Commit: `refactor(menu): align native management workflows with React`.

All changes remain uncommitted; no push or deployment.


## Files for review

Paths below are relative to the StaffPlatform root; these are the UI-task changes, separate from the preserved earlier loading fix.

| Files | Responsibility |
| --- | --- |
| `app/src/main/java/dev/techlabs/staffplatform/features/restaurantmenu/RestaurantMenuFragment.java` | Header, persistent tabs, width-aware rendering, guarded navigation, dialogs and lifecycle-safe rendering |
| `MenuEditorForm.java` in the same package | Section-specific fields, bounded grid, inline errors, image controls |
| `MenuCatalogAdapter.java` (new) | Stable recycled rows, per-row item/collection type, DiffUtil, columns and status presentation |
| `MenuRelatedPanels.java` (new) | Options, memberships, category placements and collection schedules |
| `RestaurantMenuViewModel.java`, `RestaurantMenuState.java` | Retained presentation state, drafts, section navigation, field errors and deferred option assignment reads |
| `app/src/main/res/layout/fragment_restaurant_menu.xml` | Native list/detail shell and compact form actions |
| `app/src/main/res/values/menu_parity.xml` (new) | Scoped theme, styles, colors, dimensions, labels and plural resources |
| `app/src/main/res/drawable/menu_parity_{surface,line,dropdown}.xml` (new) | Feature surfaces, dividers and dropdown affordance; existing expand-more vector reused |
| `app/src/test/java/dev/techlabs/staffplatform/features/restaurantmenu/RestaurantMenuViewModelTest.java` | Section guards, per-tab search, creation transition, child Cancel and inline validation-state regression coverage |
| `app/src/androidTest/java/dev/techlabs/staffplatform/features/restaurantmenu/RestaurantMenuUiTest.java` | Updated native workflows, real display rotation for large API 36+ windows, guards and fixture captures |
| `docs/restaurant-menu-ui-parity.md`, `docs/diagrams/menu-parity/` | Inventory, results, caveats, manual procedure and synthetic screenshots |

Git status, staged/unstaged diff statistics and `git diff --check` were reviewed. The staged diff is empty, and the whitespace check passes.
