# Combo Meals ordering integration

The public website sells fixed Combo Meals through the existing pickup order pipeline. StaffPlatform manages the catalogue under Restaurant Menu → Combinations. See [Stage 1 management](../combo-meal-management.md).
See [StaffPlatform order presentation and printing](combo-meal-staff-ordering.md) for Stage 4 and the deferred Epson procedure.

## Rollout

`nakorn.combo-ordering.enabled` defaults to `false`. Keep it disabled for public service until StaffPlatform can display and print combinations correctly. The public catalogue also requires configured quotation signing. Restaurant closure or an ordering pause keeps otherwise eligible offers visible with purchasing disabled. Quote and new order creation enforce the flag in server pricing. Accepted-order replay checks the customer tracking credential and request fingerprint before pricing, so disabling new purchases does not affect historical access, payment or replay.

To enable on an isolated instance, set `--nakorn.combo-ordering.enabled=true` and configure the existing `nakorn.quotation.signing-key-base64` with a dedicated Base64-encoded key of at least 32 bytes. A blank key makes combo quotation unavailable. The holiday flag `nakorn.holiday-surcharge.enabled` is independent. Combo checkout always requires a signed quote, including with holiday charging disabled. Ordinary order quote rules continue to depend on the existing policy.

## Conceptual architecture

```mermaid
flowchart TD
    Customer --> React[React public website]
    React --> Cart[Cart and signed quotation]
    Cart --> Ordering[Spring Boot pickup ordering]
    Ordering --> Pricing[Authoritative menu and combo pricing]
    Pricing --> Snapshots[Immutable order snapshots]
    Snapshots --> DB[(PostgreSQL)]
    DB --> Payment[Pay in Store or PayPal]
    DB --> History[Receipt, confirmation email and private tracking]
```

## Execution paths

```mermaid
flowchart TD
    Catalogue[PublicComboCatalogueController.list] --> Offers[ComboOrderPricing.offers]
    Offers --> Available[ComboMealService.availableForOrdering]
    Available --> Card[ComboMealCard]
    Card --> Reducer[cartReducer]
    Reducer --> Hook[useCartQuotation]
    Hook --> Quote[QuotationController.quote]
    Quote --> Pricing[EffectiveOrderPricing.price]
    Submit[CreateOrderHandler.handle] --> Replay[Request advisory lock and replay lookup]
    Replay --> Pricing
    Pricing --> CatalogueLock[OrderPricingService.price and MenuCatalogLock.read]
    CatalogueLock --> Combo[ComboOrderPricing.price]
    Combo --> Resolve[ComboMealService.forOrdering and MenuPricing.calculate]
    Pricing --> Holiday[HolidaySurchargeResolver.resolve]
    Pricing --> Digest[QuotationFingerprint.calculate]
    Digest --> Signed[QuotationService.issue or verify]
    Signed --> Persist[CreateOrderHandler.handle persists OrderJpaEntity]
    Persist --> Payment[CreatePaymentHandler.start]
    Payment --> Provider[PayPalPaymentProvider.create]
    Provider --> Reconcile[PaymentReconciliationHandler.reconcile]
    Persist --> Email[SendOrderConfirmationHandler.handle]
    Email --> Format[OrderEmailDetails.format]
    Persist --> Receipt[OrderMapper.map]
    Persist --> Tracking[TrackOrderHandler.handle]
```

Quote and new order transactions acquire the shared restaurant settings lock before reading the restaurant schedule and then acquire the shared catalogue advisory lock. Schedule and holiday definition writers serialize through the restaurant settings row. Stage 1 combo and menu writers use the exclusive catalogue advisory lock. Order creation acquires its per-request advisory lock first and resolves idempotent replay before availability and pricing. A failed quote check occurs before consuming phone verification or persisting the order.

The catalogue uses the same Stage 1 effective availability and component resolution as checkout. Each component is evaluated against its recorded collection, exact variation, dish and category status, collection schedule and fixed item-specific options. The restaurant schedule and existing online ordering requirements apply to the entire order. Components contribute to the standard value and fulfilment quantities. The combo selling amount is the only charge for those components. The configured override remains effective after live repricing, including if it becomes higher than the standard value. The customer sees promotional savings only when the selling amount is lower.

V45 adds an immutable JSONB snapshot array on `restaurant_order.combo_lines`, with an empty default for older orders and a constraint limiting the array to 30 entries. Ordinary items retain their existing rows and snapshots. Combo records include catalogue identity, historical label, quantity, standard and selling prices, override, savings and currency. Nested components store component, dish, variation and collection identities and labels, fixed options, quantities per combo and expanded quantities, and component values. Snapshot references are self-contained and have no catalogue foreign keys. Checkout checks arithmetic and caps combo values and combo-containing order totals at AUD 1,000,000. Existing limits of 30 cart lines, 20 purchased units per line, 30 components per combo and 20 units per component bound a single component entry to 400 expanded units. A cart can request up to 4,000 expanded combo component units and 8,000 expanded fixed-option units.

## API

`GET /api/menu/combos` returns eligible offers in display order. Each offer contains `line` for the quantity-one pricing and component snapshot, `description`, `image`, `savingsPercentage`, `displayOrder` and `available`. The `available` field reflects whether the offer can be ordered. The menu and homepage show eligible offers with disabled purchase controls when restaurant-wide ordering is unavailable. Component and collection eligibility rules still apply. An empty response hides the Combo Meals destination. Administrative audit and version fields stay on the management APIs.

`POST /api/orders/quote` accepts both configurations in the existing `items` array.

```json
{
  "items": [
    {"comboId":"ac91068c-41bd-458c-ba9b-5de76c7ebefe","quantity":1},
    {"variationId":"13a51861-a156-4172-ba89-a4c5ad41ab8f","collectionId":"63d9c37e-1f11-40cb-88b7-fbc1c22450ca","quantity":1,"expectedUnitPriceMinor":1590,"selectedOptions":[]}
  ]
}
```

A combo line carries its ID and purchased quantity. Component replacements, option selection and client pricing are invalid. The quote response adds `comboLines` alongside ordinary `items`, the existing `financialSnapshot`, `totalMinor`, `quotationToken` and `expiresAt`. For the reference mixed order, the snapshot base is 8580 minor units, surcharge is 1287 and final total is 9867. Submit the same `items` and the issued `quotationToken` in `POST /api/orders` with the existing order identity and customer fields.

The canonical digest incorporates combo identity, name, purchased quantity, component identities and quantities, selected fixed options, standard values, override, effective price, savings and holiday parameters. Any incompatible change requires a fresh quote. Stage 1 saves create new component row IDs, so a save that replaces those identities can require review even if the visible terms match. Existing HMAC, expiry and constant-time validation remain in use. The idempotency fingerprint keeps the original ordinary encoding and uses the combo configuration key and quantity for combo lines.

Order creation, receipt lookup, private tracking and staff reads return a separate `comboLines` array. Staff totals include the selling subtotals. StaffPlatform uses these lines for grouped order details and both docket layouts. The backend supplies the expanded component and option quantities. Physical Epson acceptance remains the final printer release prerequisite. See the [Stage 4 acceptance guide](combo-meal-staff-ordering.md).

## Customer journey

The collection selector and homepage expose Combo Meals when offers are available. Cards reuse the existing menu grid, image presentation and placeholder. Fixed contents expand with the native disclosure control. The drawer and full cart share cart state, quantity controls and quotation rendering. Repeated additions increase a combo line without overwriting the contents previously seen by the customer. A changed quote lists revised contents and prices for explicit acceptance. An unavailable combo remains in the cart until removed. Checkout requires a reviewed, current quote, verifies contact details under the existing policy and retains the existing pending-submission recovery.

Customer confirmation and saved receipts use the same historical view. Private tracking remains scoped to the existing token authorization. The email generator renders snapshot contents and selling subtotal with the existing holiday financial breakdown and private link. PayPal creation and reconciliation use the persisted final amount. Pay in Store presents the same payable amount. PayID is unavailable for combo orders.

## Acceptance evidence

The after-hours visibility regression uses the real site, Spring Boot and disposable PostgreSQL. The Combo Meals collection remains selectable and its purchase controls are disabled on the menu and homepage. See the [desktop menu](combo-meals/after-hours/closed-menu-desktop.png), [mobile combo card](combo-meals/after-hours/closed-combo-card-mobile.png), and [desktop homepage](combo-meals/after-hours/closed-homepage-desktop.png).


The browser used the real React app, the loopback Spring Boot API and PostgreSQL 16.15. Pay in Store and confirmation delivery were exercised with synthetic data. Email delivery targeted a loopback SMTP capture. The PayPal browser run used the real React and Spring checkout with a test-only payment provider. Spring integration tests also exercise provider mismatches, verified duplicate webhooks, cancellation and external refunds.

| Area | Screenshots |
| --- | --- |
| Catalogue, fallback and pricing | [Desktop navigation](combo-meals/ordering/desktop-combo-catalogue.png), [desktop prices and savings](combo-meals/ordering/desktop-combo-pricing.png), [tablet](combo-meals/ordering/tablet-combo-catalogue.png), [mobile navigation](combo-meals/ordering/mobile-combo-catalogue.png), [mobile card](combo-meals/ordering/mobile-combo-card.png), [included contents](combo-meals/ordering/desktop-included-components.png), [mobile pricing](combo-meals/ordering/mobile-combo-pricing.png), [homepage quick ordering](combo-meals/ordering/mobile-homepage-combo-quick-order.png) |
| Cart and holiday surcharge | [Mobile combo drawer](combo-meals/ordering/mobile-combo-cart-drawer.png), [multiple units](combo-meals/ordering/mobile-expanded-quantities.png), [mixed drawer with holiday surcharge](combo-meals/ordering/desktop-mixed-cart-holiday.png), [desktop full cart](combo-meals/ordering/desktop-full-mixed-cart.png), [mobile full cart](combo-meals/ordering/mobile-full-mixed-cart.png) |
| Review and availability | [Changed contents](combo-meals/ordering/desktop-changed-contents.png), [changed price](combo-meals/ordering/desktop-changed-price.png), [unavailable](combo-meals/ordering/desktop-combo-unavailable.png), [recoverable quotation error](combo-meals/ordering/desktop-recoverable-quotation-error.png) |
| Checkout and history | [Desktop checkout](combo-meals/ordering/desktop-checkout.png), [mobile checkout](combo-meals/ordering/mobile-checkout.png), [Pay in Store receipt](combo-meals/ordering/desktop-pay-in-store-receipt.png), [mocked PayPal confirmation](combo-meals/ordering/desktop-mocked-paypal-confirmation.png), [private tracking](combo-meals/ordering/desktop-private-tracking.png), [captured email](combo-meals/ordering/captured-order-email.png) |
| Rollout disabled | [Catalogue](combo-meals/ordering/desktop-rollout-disabled.png), [ordinary ordering](combo-meals/ordering/desktop-ordinary-menu-ordering.png) |

Reference fixture results include AUD 81.60 standard value, AUD 69.90 selling price, AUD 11.70 savings at 14.34%, AUD 80.39 payable with 15% holiday surcharge, AUD 160.77 for two combos, and AUD 98.67 for the mixed order. The revised browser fixture purchases an additional Pad Thai serving in the combo and accepts a new AUD 72.90 selling price. Its persisted payable amount is AUD 102.12. The PostgreSQL integration test verifies replay after catalogue deletion, and the browser checks the saved receipt after reload. A separate V44 database containing an ordinary order was migrated to V45. Hibernate validation passed, the existing private receipt kept its original line and total, and PostgreSQL rejected a non-array combo snapshot.

The rollout checks verified that a disabled flag hides the catalogue and rejects direct quote and order requests while allowing ordinary ordering and replay of an already accepted combo purchase. A separate startup with holiday charging disabled accepted a signed combo checkout, rejected a missing quote and then hid offers and rejected combo quoting when the signing key was absent. Concurrent PostgreSQL tests cover both transaction orders for component quantity and override edits. An edit committed first invalidates the old quote. A checkout that acquires the catalogue lock first commits the original snapshot before the writer proceeds.

## Regression

| Suite | Established baseline | Final result |
| --- | ---: | --- |
| Java 21 backend on PostgreSQL 16.15 | 571 | 581 passed, 0 failed, 0 skipped. Flyway, Hibernate validation and Maven packaging passed. |
| React Node suite | 246 | 247 passed, 0 failed, 0 skipped. The Vite production build passed. |
| StaffPlatform JVM | 495 | 495 passed, 0 failed, 0 skipped. Debug APK, instrumentation APK compilation and lint passed. Lint reported 181 warnings and zero errors. |
| Existing browser scripts | | 14 passed, 2 failed at the same assertions on the starting commit. The staff layout retry passed all 672 assertions. |

The two baseline browser failures were `featureAvailability.browser.mjs`, which expects PayID in the public checkout, and `reservationVerification.browser.mjs`, which tried to click a calendar day absent from the rendered month. The reservation email browser check passed after its five local sample fixtures were generated. Android device instrumentation was outside this acceptance run. Existing Android instrumentation and legacy CI debt remain separate.

## Owner handoff

The clean starting branch was `main` at `f3865bbcd9837ec6852b90b27201f39060e2491a`, verified against live `origin/main`. It incorporates the Stage 1 native navigation correction, `06ffde882a2f5edfb9d32ff1ed092a3fe5bb2210`. The feature branch is `feature/combo-meal-ordering-integration`. Changes are left unstaged for review.

Suggested staging after review

```sh
git add -- backend frontend docs/combo-meal-management.md docs/menu/combo-meal-ordering.md docs/menu/combo-meals/ordering
git diff --cached --check
git diff --cached --stat
```

Suggested commit message

```text
feat(ordering): integrate fixed Combo Meals into pickup checkout

Resolve fixed components and selling prices under the existing catalogue lock,
bind fulfilment and totals to signed quotations, and persist historical combo
snapshots for payments, receipts, email and private tracking.

Expose Combo Meals through the public menu and shared cart. Require explicit
review of changed contents and keep new combo purchases disabled by default
until StaffPlatform can display and print them.
```

### Changed files

```text
backend/src/main/java/au/com/nakornthai/menu/managecombo/ComboMealService.java
backend/src/main/java/au/com/nakornthai/notification/orderconfirmation/OrderEmailDetails.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/ComboOrderPricing.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/CreateOrderHandler.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/CreateOrderRequest.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/CreateOrderResponse.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/EffectiveOrderPricing.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/OrderPricingService.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/PublicComboCatalogueController.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/QuotationController.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/QuotationFingerprint.java
backend/src/main/java/au/com/nakornthai/ordering/createorder/QuotationService.java
backend/src/main/java/au/com/nakornthai/ordering/infrastructure/OrderComboSnapshot.java
backend/src/main/java/au/com/nakornthai/ordering/infrastructure/OrderJpaEntity.java
backend/src/main/java/au/com/nakornthai/ordering/infrastructure/OrderMapper.java
backend/src/main/java/au/com/nakornthai/ordering/listorders/StaffOrderResponse.java
backend/src/main/java/au/com/nakornthai/ordering/trackorder/TrackOrderHandler.java
backend/src/main/java/au/com/nakornthai/shared/security/SecurityConfig.java
backend/src/main/resources/db/migration/V45__order_combo_snapshots.sql
backend/src/test/java/au/com/nakornthai/ordering/createorder/ComboOrderingIntegrationTest.java
backend/src/test/java/au/com/nakornthai/ordering/createorder/OrderPricingConcurrencyIntegrationTest.java
backend/src/test/java/au/com/nakornthai/payment/createpayment/HolidaySurchargePaymentLifecycleIntegrationTest.java
docs/combo-meal-management.md
docs/menu/combo-meal-ordering.md
docs/menu/combo-meals/ordering/captured-order-email.png
docs/menu/combo-meals/ordering/desktop-changed-contents.png
docs/menu/combo-meals/ordering/desktop-changed-price.png
docs/menu/combo-meals/ordering/desktop-checkout.png
docs/menu/combo-meals/ordering/desktop-combo-catalogue.png
docs/menu/combo-meals/ordering/desktop-combo-pricing.png
docs/menu/combo-meals/ordering/desktop-combo-unavailable.png
docs/menu/combo-meals/ordering/desktop-full-mixed-cart.png
docs/menu/combo-meals/ordering/desktop-included-components.png
docs/menu/combo-meals/ordering/desktop-mixed-cart-holiday.png
docs/menu/combo-meals/ordering/desktop-mocked-paypal-confirmation.png
docs/menu/combo-meals/ordering/desktop-ordinary-menu-ordering.png
docs/menu/combo-meals/ordering/desktop-pay-in-store-receipt.png
docs/menu/combo-meals/ordering/desktop-private-tracking.png
docs/menu/combo-meals/ordering/desktop-recoverable-quotation-error.png
docs/menu/combo-meals/ordering/desktop-rollout-disabled.png
docs/menu/combo-meals/ordering/mobile-checkout.png
docs/menu/combo-meals/ordering/mobile-combo-card.png
docs/menu/combo-meals/ordering/mobile-combo-cart-drawer.png
docs/menu/combo-meals/ordering/mobile-combo-catalogue.png
docs/menu/combo-meals/ordering/mobile-combo-pricing.png
docs/menu/combo-meals/ordering/mobile-expanded-quantities.png
docs/menu/combo-meals/ordering/mobile-full-mixed-cart.png
docs/menu/combo-meals/ordering/mobile-homepage-combo-quick-order.png
docs/menu/combo-meals/ordering/tablet-combo-catalogue.png
frontend/src/app/AppRouter.jsx
frontend/src/domains/menu/api/menuApi.js
frontend/src/domains/menu/components/ComboMealCard.jsx
frontend/src/domains/menu/hooks/useComboOffers.js
frontend/src/domains/menu/pages/MenuPage.jsx
frontend/src/domains/ordering/api/checkoutApi.js
frontend/src/domains/ordering/api/publicOrderWrites.js
frontend/src/domains/ordering/components/Cart.jsx
frontend/src/domains/ordering/components/CartDock.jsx
frontend/src/domains/ordering/components/CheckoutSummary.jsx
frontend/src/domains/ordering/components/ComboComponents.jsx
frontend/src/domains/ordering/components/ComboQuoteReview.jsx
frontend/src/domains/ordering/hooks/useCartQuotation.js
frontend/src/domains/ordering/model/cartModel.js
frontend/src/domains/ordering/model/cartModel.test.js
frontend/src/domains/ordering/model/cartReducer.js
frontend/src/domains/ordering/pages/CartPage.jsx
frontend/src/domains/ordering/pages/CheckoutPage.jsx
frontend/src/domains/ordering/pages/OrderConfirmationPage.jsx
frontend/src/domains/ordering/pages/ReadOnlyOrderTrackingPage.jsx
frontend/src/styles/globals.css
frontend/src/website/components/SignatureDishes.jsx
```
