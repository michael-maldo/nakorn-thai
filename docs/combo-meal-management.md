# Fixed combo meal management

For public ordering and rollout, see [Combo Meals ordering integration](menu/combo-meal-ordering.md).
Stage 1 adds ADMIN management of fixed combos in the native StaffPlatform app.
A combo contains ordered references to exact menu variations, collection
memberships and fixed item-specific choices. A component has a quantity from
1 to 20. A combo holds one to 30 distinct components. Repeating the same
variation, collection and fixed choices merges quantities, preserving the
position of the first entry. Different selections remain separate.

The combined repository contains the Spring application in `backend/`, the
React website in `frontend/` and the Java/XML StaffPlatform app in
`staff-platform/`. The existing Android workflow covers `android-staff/`.
The consolidated project requires its own Gradle verification until the owner
adds a separate CI job with the appropriate SDK and paths.

## Persistence and pricing

V44 creates `combo_meal`, `combo_meal_component` and
`combo_meal_component_option`. The definition stores metadata, an optional
existing menu image ID, an optional fixed price in AUD cents, display order,
active status, timestamps and a version. Component rows reference the actual
variation and collection membership. Options reference the item-specific
option price row and store a fixed quantity. Only dependent combo rows cascade
when a combo is deleted. Existing menu archiving and deactivation preserve
references. Existing images can be selected from the catalogue. Removing the
source image clears the optional reference.

`ComboMealService` uses `MenuPricing.calculate` and `MenuCatalogRules`, the
same catalogue and rules used by checkout. Collection membership overrides
apply to default variations. Option prices come from each dish's option
assignments, including required choices and per-choice quantities. The
service multiplies exact unit prices by component quantities and adds line
totals with checked integer arithmetic. The standard price is computed on
each read, preview and save. An override must be positive and no higher than
the current standard price when entered or changed. A later catalogue price
reduction preserves the override, shows a warning and reports zero savings.
Positive savings percentages round half up to two decimals.

The definition's active flag reflects the administrator's choice. Effective
availability also checks collection timing and cutoff, publication, category,
variation and fixed-choice validity. An invalidated option configuration
can make the standard price unavailable until the administrator reviews it.
An unchanged existing configuration can still be retained during unrelated
edits. Catalogue and combo writes serialize with pricing through
`MenuCatalogLock`. `ComboMenuDependencies` protects membership and
item-specific choice removals on existing management routes. Database foreign
keys backstop those checks.

## Management contract

All routes sit under `/api/staff/menu/combos` and inherit ADMIN authorization.
Writes use the existing menu CSRF endpoint. Responses use AUD minor units and
carry component metadata, fixed selections, prices, availability reasons and
the definition version.

| Method and suffix | Operation |
| --- | --- |
| GET / | List in display order, then name and ID |
| GET /{id} | Retrieve current authoritative definition |
| GET /components | List exact catalogue variations, contexts, image references and option groups |
| POST /preview | Validate a proposed definition and calculate current prices |
| POST / | Create. Clients may supply a stable UUID for recovery. |
| PUT /{id} | Update using the current version |
| DELETE /{id}?version={version} | Delete using the current version |

The write body has `name`, `description`, `imageId`, `overridePriceMinor`,
`active`, `displayOrder`, `version`, and `components`. Each component carries
`variationId`, `collectionId`, `quantity` and `options`. Each selected
option carries `optionId` and `quantity`. A stale version returns HTTP 409.
The service records the actor, combo identity, action and affected fields
using `ConfigurationHandler.recordChange` in the same transaction.

## StaffPlatform

Open **Settings → Restaurant Menu** and select **Combinations** in the
**Items | Collections | Combinations** tab bar. The breadcrumb reads
**Menu / Combinations**, and **Create combination** opens the editor. The
management list supports
name search, active filtering, reload, editing and confirmed deletion. The
editor groups general information, fixed components and pricing. Wider
layouts provide independent scroll areas for the component editor and price
summary. Portrait uses a single scrollable layout. The selector searches
dish and variation names and filters by collection. Fixed choices and
quantities are set before adding a component.

The ViewModel owns the draft, selector state, session identity and active
request generation. LiveData triggers rendering. Calculator results are
labelled provisional until verified. Save reloads the authoritative result.
After an uncertain mutation, the client requires reload before retrying. A
stable draft UUID lets it check whether a create already succeeded. Android
uses the established session-bound HTTP transport and existing catalogue
media. No additional image storage is introduced.

`RestaurantMenuViewModel` owns the selected tab. `RestaurantMenuFragment`
hosts `ComboMealsFragment` as a child and retains it when another tab is
selected. Tab switching and sidebar navigation use the combo editor’s
existing discard confirmation. The `settings.menu` compatibility route
continues to open Restaurant Menu.

### Conceptual architecture

```mermaid
flowchart LR
    Android[Native StaffPlatform UI] --> VM[ViewModel and LiveData]
    VM --> Repo[Session-bound repository]
    Repo --> API[ADMIN management REST API]
    API --> Service[Combo management transaction]
    Service --> Pricing[Existing menu pricing and availability]
    Service --> DB[(PostgreSQL)]
    Pricing --> DB
```

### Code execution

```mermaid
sequenceDiagram
    participant P as RestaurantMenuFragment
    participant F as ComboMealsFragment
    participant V as ComboMealsViewModel
    participant R as ComboMealRepository.Backend
    participant C as ComboMealController
    participant S as ComboMealService
    participant M as MenuPricing and MenuCatalogRules
    participant DB as PostgreSQL
    P->>P: TabLayout callback selects Combinations via RestaurantMenuViewModel.tab
    P->>F: showCombinations creates or shows the child fragment
    F->>V: Android onViewCreated subscribes to changes
    V->>R: reload calls list
    R-)C: async GET /api/staff/menu/combos
    C->>S: list in a transaction
    S->>DB: Read catalogue lock and definitions
    S->>M: Recalculate price and availability
    V-->>F: LiveData notification renders list
    F->>V: Edit calls open then resolve
    V->>R: get then loadDraft on completion
    F->>V: Add Item calls selector
    V->>R: list with choices
    R-)C: async GET /api/staff/menu/combos/components
    F->>V: Select calls select and option
    F->>V: Add calls addChoice
    F->>V: Plus or minus calls quantity
    V-->>F: LiveData notification renders editor
    F->>V: renderPricing calls standard
    F->>V: Check current prices calls preview
    R-)C: async POST /api/staff/menu/combos/preview
    C->>S: preview locks catalogue and validates draft
    S->>M: MenuPricing.calculate
    F->>V: Save calls save
    V->>R: write
    R-)C: async POST or PUT /api/staff/menu/combos
    C->>S: save checks version under write lock
    S->>DB: Persist definition, components, choices and audit
    V->>R: resolve calls get for authoritative reload
```

```mermaid
flowchart TD
    A[MenuConfigurationHandler.saveMembership] --> B[MenuCatalogLock.write]
    B --> C[Update membership price]
    C --> D[ComboMealService.get locks catalogue and reads current price]
    D --> E[MenuPricing.calculate and MenuCatalogRules.availability]
    F[MenuConfigurationHandler.deleteMembership] --> G[MenuCatalogLock.write]
    G --> H[ComboMenuDependencies.membership]
    H --> I[409 when referenced]
    H --> J[Remove unreferenced membership]
    K[MenuConfigurationHandler.saveAssignment or deleteAssignment] --> L[ComboMenuDependencies.choices]
    L --> I
```

## Verification and implementation inventory

Run backend `mvn clean verify` on Java 21 with the disposable PostgreSQL 16
test environment, frontend `npm test` and `npm run build`, and
`./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
:app:assembleDebugAndroidTest` from the consolidated Android project.

- Backend implementation is in `menu/managecombo` and
  `menu/infrastructure/ComboMenuDependencies.java`, with catalogue write
  guards in `MenuAdminService` and `MenuConfigurationHandler`.
- Migration is `V44__fixed_combo_meals.sql`. PostgreSQL API tests are in
  `ComboMealIntegrationTest`.
- Android implementation is in `features/restaurantmenu/combos` with
  `ComboMealsFragment`, `ComboMealsViewModel`, `ComboMealRepository` and
  `ComboPricing`. XML resources are `fragment_combo_meals.xml`,
  `combo_meal_card.xml` and `combo_meals.xml`. Navigation enters through
  `RestaurantMenuFragment` and `MainActivity`.
- Android JVM coverage is in `ComboMealsViewModelTest`.

### Regression and runtime results

| Suite | Baseline | Stage 1 |
| --- | ---: | --- |
| Backend | 563 | 571 passed with zero failures, errors or skips. Java 21.0.12, PostgreSQL 16.15 and all 44 migrations. |
| Frontend | 246 | 246 passed with zero failures or skips. Production build passed. |
| Android JVM | 487 | 495 passed with zero failures, errors or skips. Fresh debug APK, lint and instrumentation APK compilation passed. |

The disposable running Spring service returned a 8160-cent standard price,
6990-cent effective price and 1170-cent savings for the reference combo.
An existing menu membership price edit moved the standard to 8560 cents
and savings to 1570 cents. Removing the override moved the effective price
to 8560 cents and cleared savings. The live management API also rejected
referenced membership removal and a stale update.

### Shared navigation tablet verification

The Samsung SM-X210 verified Items, Collections and Combinations selection
against the isolated Spring Boot and PostgreSQL environment. The three tabs
remained usable across portrait and landscape, including with the sidebar
collapsed. The editor kept its draft and selected tab on rotation. Keeping
the draft left Combinations selected, and confirming discard opened the
requested tab. A disposable FOH account saw the ADMIN-required sign-in
screen, and the live combo list request returned HTTP 403.

- [Items selected in portrait](menu/combo-meals/nav-items-portrait.png)
- [Collections selected in portrait](menu/combo-meals/nav-collections-portrait.png)
- [Combinations selected in portrait](menu/combo-meals/nav-combinations-portrait.png)
- [Combinations selected in landscape](menu/combo-meals/nav-combinations-landscape.png)
- [Landscape editor and pricing rail](menu/combo-meals/nav-editor-landscape.png)
- [Collections selected with the sidebar collapsed](menu/combo-meals/nav-collections-landscape-collapsed.png)

The full Android JVM suite passed (495 tests). Debug assembly, lint and
instrumentation APK assembly passed. Three focused cases passed on the
Samsung, covering tab selection and draft protection through recreation,
legacy route compatibility, and non-ADMIN rejection.

### Initial Stage 1 physical acceptance evidence

The Samsung SM-X210 ran a dedicated debug application ID with a test-only
TLS trust anchor and ADB forwarding to an isolated Spring Boot service.
The original shop app and release network policy were preserved.
These screenshots record the original Stage 1 interface before the shared
tab correction.

- [Empty list](menu/combo-meals/combo-empty-portrait.png)
- [Collection-filtered selector](menu/combo-meals/combo-selector-portrait.png)
- [Exact variation and required fixed option](menu/combo-meals/combo-fixed-option.png)
- [Portrait override editor](menu/combo-meals/combo-override-portrait.png)
- [Override validation](menu/combo-meals/combo-invalid-override.png)
- [Landscape editor after authoritative repricing](menu/combo-meals/combo-repriced-landscape.png)
- [Editor after removing the override](menu/combo-meals/combo-no-override.png)
- [Unavailable component warning](menu/combo-meals/combo-unavailable-landscape.png)
- [Active combo shown as unavailable](menu/combo-meals/combo-list-unavailable.png)
- [List after availability recovery](menu/combo-meals/combo-list-landscape.png)
- [Portrait combo list](menu/combo-meals/combo-list-portrait.png)
- [Retained override warning](menu/combo-meals/combo-retained-override-warning.png)
- [Final landscape editor](menu/combo-meals/combo-editor-final-landscape.png)
- [Pricing stays visible after a quantity change](menu/combo-meals/combo-quantity-landscape.png)
- [Inactive list filter](menu/combo-meals/combo-list-inactive.png)
- [Long description in the list](menu/combo-meals/combo-list-long-description.png)
- [Native deletion confirmation](menu/combo-meals/combo-delete-confirmation.png)
- [Long dish name in the selector](menu/combo-meals/combo-selector-long-name.png)
- [Recoverable service error](menu/combo-meals/combo-recoverable-error.png)

Adding the same Pad Thai configuration twice yielded one row with quantity
two. The four-component draft retained its name, fixed choice, quantities
and price through rotation. Saving persisted component quantities 2, 1, 2
and 1 and one fixed Chicken choice. The authenticated menu API changed the
component price and rejected membership deletion while the combo referenced
it. The tablet recalculated the standard price and successfully removed the
override. Disabling a required dish made the combo effectively unavailable
while retaining its active flag. Restoring the dish restored availability.
Search and the active filter were exercised on the tablet. The final
landscape fix separates the editor rails from the portrait scroll container
so the pricing summary stays visible during quantity changes. Local edits
also clear the authoritative verification banner until the draft again
matches the verified payload. The final Android JVM, build and lint checks
passed after the layout correction. The tablet also saved deactivation and
reactivation, preserved the combo when the deletion dialog was cancelled
and removed it when deletion was confirmed. PostgreSQL reported zero
remaining reference-combo records after the confirmed deletion.
The selector rendered a long fixture dish name. A controlled HTTP 503
displayed a retryable error, and Reload recovered after the service was
restored. Two existing `RestaurantMenuUiTest` instrumentation cases for
catalogue rendering and search/filtering passed on the Samsung tablet.

### Session isolation closeout

The first disposable ADMIN opened Combo Meals on the Samsung and entered
an unsaved draft. After sign-out, a disposable FOH account authenticated
with the isolated Spring service, and the tablet displayed its existing
ADMIN-required sign-in message with management navigation absent. Direct
FOH requests to the combo list, component selector and price preview each
returned HTTP 403. A second disposable ADMIN opened Combo Meals and a new
editor with the prior draft absent. The entire check used disposable staff
accounts and the dedicated acceptance package.

The closeout also restored the existing `settings.menu` alias to Restaurant
Menu. The `legacyMenuRouteStillOpensRestaurantMenu` instrumentation test covers the
alias. After the correction, all 495 Android JVM tests re-executed and
passed, and the debug build, lint and instrumentation APK build passed.

### Samsung instrumentation closeout

Across closeout runs, 138 distinct cases were launched and completed with
114 passes, 22 failures and two assumption skips. The two Restaurant Menu
passes from initial acceptance bring the physical instrumentation record to
116 passes, 22 failures and two assumption skips across 140 cases. The
remaining case checks the production application ID and was left unexecuted
on the dedicated test package. The Samsung did not honor the activity-only
orientation requests in the two skipped cases.

All 22 remaining failures also failed on the pre-combo StaffPlatform
snapshot, built with a separate local application ID and run on the same
tablet. Of the 24 cases in that comparison run, 23 failed and one passed.
Focused retries recovered two initial failures on the corrected build.
The corrected legacy route passed on the Samsung. The broader physical
instrumentation suite remains red with the baseline failures recorded above.

### Owner release handoff

Review the consolidated Android import and Stage 1 changes together. The
`Deploy website and backend` workflow watches `backend/**` on `main`, so
merging this baseline starts the deployment workflow and selects the backend
test, package and activation steps. The workflow also builds and activates
the website. Schedule the merge for the intended deployment window.

Verify the deployed commit, application health and successful V44 migration
after activation. Check that authenticated ADMIN catalogue and combo reads
work, a non-ADMIN combo request is denied and the public menu still exposes
the existing catalogue. Follow the existing backend rollback procedure if
needed; restoring the prior JAR leaves the applied Flyway migration in place.
The `android-staff/` workflow does not build or publish `staff-platform/`.
Treat consolidated StaffPlatform build, signing and distribution as a
separate owner-controlled release step.

## Future boundary

Stage 2 can extend authoritative quotation and order creation to snapshot a
combo's identity, name, purchased quantity, standard and effective prices,
fixed component selections and expanded kitchen quantities. A holiday
surcharge applies to the effective $69.90 price in the reference example,
producing $10.49 surcharge and $80.39 total under the existing rounding rule.
Stage 3 can expose the combo to public browsing and checkout. Stage 4 can
render stored snapshots in StaffPlatform and printing, expanding two combos
to four Pad Thai, two Green Curry, four rice and two spring rolls for the
kitchen while preserving the combo line on the customer receipt. Stage 5
covers integrated release acceptance. Stage 1 changes only staff management.
