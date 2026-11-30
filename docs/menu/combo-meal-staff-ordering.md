# StaffPlatform combination orders and printing

Stage 4 extends the native StaffPlatform order board, detail dialog and existing Kitchen printer pipeline. Stage 4D physical restaurant printer acceptance is pending. [Public ordering contract and rollout](combo-meal-ordering.md).

## Contract and quantity semantics

`GET /api/staff/foh/orders?history=false` and `GET /api/staff/orders/{id}` return the existing ordinary `items`, authoritative `subtotalMinor` and `totalMinor`, `financialSnapshot`, payment fields and additive `comboLines`. V45 stores the combo data on the order. `OrderMapper.mapStaff` reads the persisted snapshots without consulting the current menu. Stage 4 uses the existing API and migration.

| Snapshot field | Meaning |
| --- | --- |
| Combo `comboId`, `name`, `quantity` | Purchased product identity, historical display name and number of combinations sold |
| Combo `unitPriceMinor`, `lineTotalMinor` | Historical unit selling price and extended selling total |
| Combo `standardUnitPriceMinor`, `standardTotalMinor`, `overridePriceMinor`, `savingsMinor`, `currency` | Original pricing context. Standard value and savings carry no additional charge. |
| Component `itemName`, `variationName`, `componentId`, variation/item/collection IDs and names | Purchased preparation details and provenance |
| Component `quantityPerCombo`, `quantity` | Units in one combo and already-expanded preparation units |
| Fixed option `name`, `groupName`, `optionId`, `quantityPerComponent`, `quantity` | Historical selection, per-component units and already-expanded total units |

Two Family Dinner Combos with two Pad Thai each arrive as combo quantity two and Pad Thai quantity four. A fixed option with two units per Pad Thai arrives as quantity eight. Android checks the quantity relationships with checked multiplication and uses the supplied counts. The decoder also checks canonical snapshot identifiers, required preparation text and arrays, integral field types, and nonnegative selling amounts. Malformed snapshots raise the repository's existing `IOException("Invalid order snapshot.")` so the queue cannot silently omit a required component or option. The UI and the dockets use the authoritative selling subtotal, surcharge, and final total. Older responses without `comboLines` continue to show their ordinary items.

## Conceptual flow

```mermaid
flowchart LR
  Customer --> Checkout
  Checkout --> Snapshots[(Immutable order snapshots)]
  Snapshots --> StaffAPI
  StaffAPI --> Android[Orders board and detail dialog]
  Android --> Accepted[Confirmed acceptance or authorized reprint]
  Accepted --> Profile[Device-local Kitchen printer profile]
  Profile --> Layout[Kitchen or detailed ESC/POS layout]
  Layout --> LAN[Existing LAN transport]
```

## Read and present

```mermaid
sequenceDiagram
    participant Handler as CreateOrderHandler
    participant DB as PostgreSQL
    participant API as ListOrdersController / ListOrdersHandler
    participant Mapper as OrderMapper
    participant Repo as ApiOrderRepository
    participant Monitor as OrderMonitor
    participant VM as OrdersViewModel
    participant UI as OrderAdapter / OrderDetailDialog
    Handler->>DB: handle persists OrderJpaEntity and comboLines
    Repo->>API: load calls front, detail calls detail
    API->>DB: handle queries the active queue, detail queries by ID
    DB-->>API: Persisted order snapshots
    API->>Mapper: mapStaff
    Mapper-->>API: StaffOrderResponse
    API-->>Repo: JSON order responses
    Repo->>Repo: decode and validateCombos
    Repo-->>Monitor: load returns Order list
    Monitor-->>VM: Publish BoardState
    VM-->>UI: Observe LiveData
    UI->>UI: OrderPresentation.items or detail
```

The card shows one summary line per combo. The existing detail dialog uses its scrollable Android XML body and groups expanded components, variations and fixed options beneath the purchased combo. Ordinary lines remain separate even when the same dish appears inside a combo. Staff-facing financial visibility follows the existing role rules. Alerts continue to use `OrderMonitor` and `NewOrderTracker`, with no per-component alerts.

## Confirmed acceptance and manual reprint

```mermaid
sequenceDiagram
    participant Dialog as OrderActionDialog / OrderDetailDialog
    participant VM as OrdersViewModel
    participant Monitor as OrderMonitor
    participant Repo as ApiOrderRepository
    participant Service as KitchenDocketService
    participant Format as OrderDocketFormatter / OnlineOrderDocketFormatter
    participant TCP as NetworkPrinterConnection
    alt Confirmed acceptance
        Dialog->>VM: submit(OrderAction)
        VM->>Monitor: mutate
        Monitor->>Repo: mutate
        Repo-->>Monitor: Confirmed status PATCH
        Monitor-->>VM: Successful completion
        VM->>VM: printAcceptedOnce
    else Manual reprint
        Dialog->>VM: reprint(id)
        VM->>Monitor: snapshot().find(id)
        Note over VM,Monitor: The active order snapshot carries the original combo lines
    end
    VM->>Service: requestPrint calls print
    Service->>Service: Acquire lease and selectKitchenProfile
    Service->>Format: format(profile, order, pickupMinutes)
    Format-->>Service: ESC/POS payload
    Service->>TCP: send through authorized PrinterConnectionManager
    TCP-->>Service: Return or transmission failure
    Service-->>VM: Report sent, failed or uncertain
```

The Kitchen profile selects the requested layout. The kitchen payload carries preparation details and notes without customer contact or prices. The detailed layout prints selling price and selling line total for each combo and the original financial and payment fields. Both support existing 58 mm and 80 mm widths and end with the existing Epson feed-and-partial-cut bytes `1D 56 42 00`. The automatic path sends once on confirmed acceptance, and the existing manual action submits a separate job for eligible active orders. A completed or cancelled order has no active-queue reprint action. The current profile model has no copy-count field and the dispatcher sends one payload per action. A successful send does not confirm paper output.

### Generated evidence

The following text was captured from the actual Java LAN sender through a disposable loopback TCP receiver. The test compared every captured byte with formatter output before stripping ESC/POS commands for these readable previews.

- [Kitchen docket](combo-meals/staff-ordering/kitchen-docket.txt)
- [Detailed online order docket](combo-meals/staff-ordering/detailed-docket.txt)

The fixture has two combinations, a separately purchased Pad Thai, expanded fixed options and a 15% surcharge. Its selling subtotal is $155.70, surcharge $23.36 and final total $179.06. The receiver is a software stub. Paper width, printer compatibility and cut behavior on the physical Epson require Stage 4D.

## Build the isolated device APK

Save the following as a temporary Gradle init script outside the repository.

```groovy
gradle.beforeProject { p ->
  p.pluginManager.withPlugin('com.android.application') {
    p.extensions.getByName('androidComponents').finalizeDsl { dsl ->
      dsl.buildTypes.getByName('debug').applicationIdSuffix = '.stage4acceptance'
    }
  }
}
```

From `staff-platform/`, use the test host provisioned for the visit.

```sh
./gradlew -I /tmp/stage4-isolated.gradle -PapiBaseUrl=https://test-host.example/ \
  :app:assembleDebug :app:assembleDebugAndroidTest
```

The connected runs use `https://127.0.0.1:18443/` in the APK. In the fixture run, the instrumented `TestStaffApplication` handles authentication and orders in process. The live instrumentation case uses an explicit HTTPS connection through ADB reverse. Its test client trusts the supplied short-lived certificate and keeps hostname verification. The ordinary app network configuration and Android trust store are unchanged. Check the package and compiled URL before installing either APK.

## Software acceptance evidence

### Recovered tablet failure and correction

The recovered run failed before it found `cardBody`. The timestamped rerun of the recovered APK on the Samsung SM-X210 passed that assertion and then failed after rotation with Espresso's `RootViewWithoutFocusException` at the detail assertion. The original board assertion only waited for the order to enter the monitor state. The fragment receives that state through LiveData and then submits an asynchronous RecyclerView list, leaving a window before the card is bound. The original transcript identifies a missing view. It does not establish the exact tab or adapter state at that earlier failure.

The corrected test waits for the visible card belonging to the specific order in the expected queue, then checks the original combo summary. The tablet diagnostics recorded a NEW fixture, a successfully decoded NEW order with one combo, a ViewModel New queue count of one, selected tab zero, and a rendered card containing the combo plus the ordinary Pad Thai. After rotation, the test waits for the existing detail dialog to regain focus and explicitly scopes the assertions to that dialog. It verifies the same order's content after rotation, the two sidebar states, and successful manual-reprint interaction. The production order board and detail dialog needed no changes during recovery.

Five captures were exported from the isolated app for inspection: board and detail in portrait, detail in landscape, the reprint outcome, and detail with the sidebar collapsed. The tablet's existing screen protection made the exported order surfaces black. The screenshot protection tests cover the order screen and its child dialog. Readable device screenshots are unavailable under the current protection policy. Instrumentation assertions and the runtime diagnostics provide the device evidence. The repository retains the textual loopback previews below.

### Isolated backend to StaffPlatform

The packaged Spring Boot application ran on loopback against a fresh PostgreSQL cluster. Flyway applied migrations through V45. Four orders were created using the actual quote and checkout API. The isolated DB supplied a 15% holiday and a synthetic captured PayPal state on the fourth order. Provider calls, PayID, and outbound notifications were disabled. The setup renamed the Family Combo and deleted the Rice Combo after purchase. It checked the staff detail response before and after those changes, and checked that the BOH response masks the customer name and payment reference.

| Order | Checkout contents | Subtotal | Surcharge | Total |
| --- | --- | ---: | ---: | ---: |
| 1 | Ordinary Vegetable Pad Thai, Pay in Store | $15.90 | $2.39 | $18.29 |
| 2 | One Family Combo, Pay in Store | $69.90 | $10.49 | $80.39 |
| 3 | Two Family Combos, Pay in Store | $139.80 | $20.97 | $160.77 |
| 4 | Two Family Combos, one Rice Combo, ordinary Vegetable Pad Thai, synthetic PayPal paid state | $164.70 | $24.71 | $189.41 |

On both the JVM and the Samsung tablet, StaffPlatform uses `SessionManager`, `HttpAuthBackend`, and `ApiOrderRepository` to authenticate and read the real queue and each detail. The tablet connected through ADB reverse and a certificate-verified loopback TLS connection. The first run exposed a connection reuse problem in the temporary HTTPS proxy after the CSRF GET. Making connection closure explicit in that proxy resolved it with no app transport change. It asserts matching models, the ordinary line, the original nested names, the two combo groups, fixed option quantities, payment state, and authoritative totals. For two Family Combos, the backend supplied four Chicken Pad Thai portions and four servings of the required sauce option.

To reproduce the data, start the packaged backend bound to `127.0.0.1:18444` with a new `stage4_acceptance` database in a cluster at `/tmp/nakorn-stage4-*/db` bound to `127.0.0.1:55464`. Enable online ordering, combo ordering and holiday surcharge with a disposable quotation signing key. Enable Pay in Store and disable verification, PayPal, PayID, reconciliation and outbound notifications. Run [the synthetic fixture script](combo-meals/staff-ordering/seed-live-fixtures.py) with Python 3, PostgreSQL client tools and `htpasswd`. Run Gradle with `STAGE4_LIVE_TEST_PASSWORD=stage4-synthetic-password` to include the opt-in JVM test. To run the tablet test, expose the isolated service via an HTTPS loopback listener on 18443 with an IP SAN for 127.0.0.1. Verify the separate APK and set up ADB reverse for that port. Run `dev.techlabs.staffplatform.identity.data.StageFourLiveOrderTest` with the DER certificate encoded as Base64 in `stageFourLiveCertificate` and the synthetic password in `stageFourLivePassword`. Remove the reverse forwarding when finished.

### Regression and simulated printing evidence

- The recovered backend regression is 581 passed, with zero failures, errors or skips. The backend source and migrations are at `511fdc6`. The new checkout and staff reads above ran against a fresh instance of that backend.
- React ran 247 tests successfully and the production build succeeded. The previous browser-script results were outside this rerun.
- StaffPlatform JVM ran 503 tests, with zero failures, errors or skips, including five combo docket tests, the repository boundary cases, and the opted-in live HTTP case. Both debug APKs assembled. Android lint reported zero errors and 181 warnings.
- The final Samsung run passed eight cases: three order and printing fixtures, four screenshot-protection cases, and one live HTTPS backend case. The fixture suite verified the combo board and detail, rotation, selected-order retention, both sidebar states, missing-profile recovery, rejected acceptance, and confirmed acceptance. A separate fixture case used the device's real print service and a TCP receiver bound only to the device's loopback interface. It verified a single acceptance dispatch, no additional dispatch from recreation or refresh, one explicit reprint, and matching preparation content.
- The JVM tests compare both printer layouts byte for byte with the output received over TCP. Existing tests cover persisted profiles, authorization loss before and during dispatch, blocked duplicate requests, and uncertain sends without automatic retry. The profile has no copy-count field. The automated evidence counts dispatched jobs. [Recorded test and transport evidence](combo-meals/staff-ordering/verification.txt).

### Changed files

Paths under `staff-platform/app/src/` below are relative to the Java package root `dev/techlabs/staffplatform` where applicable.

| Area | Files |
| --- | --- |
| Android production | `main/…/ordering/data/ApiOrderRepository.java`, `main/…/ordering/model/Order.java`, `main/…/ordering/model/OrderCombo.java`, `main/…/ordering/ui/OrderPresentation.java` |
| Android printer formatters | `main/…/printing/formatting/ComboDocketLines.java`, `main/…/printing/formatting/OrderDocketFormatter.java`, `main/…/printing/formatting/OnlineOrderDocketFormatter.java` |
| JVM tests | `test/…/identity/data/OrdersHttpTest.java`, `test/…/printing/connection/ComboDocketTest.java`, `test/resources/stage4-order.json` |
| Device tests | `androidTest/…/StageFourOrderUiTest.java`, `androidTest/…/identity/data/FakeAuthBackend.java`, `androidTest/…/identity/data/StageFourLiveOrderTest.java`, `androidTest/assets/stage4-order.json` |
| Docs and evidence | `docs/menu/combo-meal-ordering.md`, `docs/menu/combo-meal-staff-ordering.md`, `docs/menu/combo-meals/staff-ordering/{detailed-docket.txt,kitchen-docket.txt,seed-live-fixtures.py,verification.txt}` |

## Stage 4D restaurant printer acceptance

1. Build the reviewed StaffPlatform debug APK with a separate application ID and `-PapiBaseUrl=https://<isolated-test-server>/`. Provide the tablet with a trusted certificate for that test host. Check the package name using `aapt dump badging` and inspect the APK’s DEX strings for the intended URL before launching. Keep the installed restaurant app and its stored printer configuration intact. Use only synthetic staff and customer data on the isolated database, with mock payments and notifications isolated.
2. On site, read the established Epson TM-m30II Kitchen profile and copy its address, port, paper width and selected ESC/POS layout into the isolated APK’s device-local profile. Confirm LAN reachability on the approved network. Keep the original app’s profile and live catalogue settings intact. Use the profile’s existing connectivity diagnostic before attempting any order.
3. Create approved test orders on the isolated service. Cover one combo, two of the same combo, multiple different combos, a mixed order with a shared dish name, fixed options, long names, and Pay at Pickup or mock-paid PayPal. Include a holiday-priced example. Record the expected snapshot, selling subtotal and final total.
4. Select the Kitchen layout. Open a new test order and verify that paper remains idle before acceptance. Confirm acceptance once. Verify one docket with the correct reference, expanded quantities, distinct groups, variations, fixed options and notes. Observe the app after rotation and refresh. There should be no additional automatic docket.
5. From an accepted order, use the authorized reprint action once. Verify its preparation contents match the original. Archive, rename or delete the source combo on the disposable catalogue when permitted and reprint the same accepted order. Only legitimate print-time or acceptance-estimate differences may appear.
6. Use the Detailed Online layout on the isolated profile and repeat acceptance and reprint on another fixture. Verify the customer and payment sections, one billable amount per combo, the ordinary lines and the authoritative holiday breakdown. Inspect wrapping, indentation, actual paper width and partial cut for each supported profile width available on site. Confirm one output per action, unless printer hardware is independently configured to duplicate output.
7. Test the recoverable no-printer case using the isolated profile or an approved test connection interruption. Check that acceptance persists. If transmission is uncertain, inspect the printer and queue before considering a single manual reprint. The dispatcher does not retry an uncertain send. Restore the isolated test profile after testing.
8. Record APK commit, tablet model, Epson model and paper width, sanitized profile details, synthetic order references, expected and observed quantities, physical print counts, cut behavior and any failure output. Photograph both layouts with only synthetic data. Accept Stage 4D once both layouts, historical reprint, duplicate prevention and local failure recovery have physical evidence.

Production rollout remains subject to the owner’s physical Stage 4D acceptance.
