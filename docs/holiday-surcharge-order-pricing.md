# Holiday surcharge order pricing

Backend and public website quotation, checkout, payment and customer financial presentation are implemented. Charging defaults to disabled. Cross-platform acceptance and business approval are pending.

Current checkout is immediate pickup. CreateOrderHandler checks the restaurant schedule and
calls EffectiveOrderPricing.price, which calls OrderPricingService.price within the existing transaction. The pricing service takes the
catalog advisory read lock, validates each collection, variation and selected option through
MenuCatalogRules and MenuPricing, checks expected unit prices, and returns the integer minor-unit
base total and transient line snapshots. The handler attaches and persists those snapshots, then
handles the existing order event and notification. Existing-order retries return before pricing.
The pricing service requires a caller transaction and does not persist or consume verification.
The React cart drawer and checkout request authoritative quotes. While current pricing is unavailable, the cart prices are shown as an estimated subtotal.

V43 adds base_total_minor, holiday_definition_id, holiday_name,
holiday_surcharge_percentage NUMERIC(5,2), holiday_surcharge_minor, and holiday_applicable_date.
Existing rows backfill base_total_minor from total_minor; their rate and surcharge are zero
and their holiday identity and applicable date remain null. New orders store their restaurant-local
checkout date and financial snapshot atomically; the surcharge is zero while charging is disabled. A before-insert trigger initializes an
omitted base to the existing total for legacy direct SQL inserts. Constraints require nonnegative
amounts, a 0–100 percentage, total = base + surcharge, and matching holiday identity fields for
positive rates. No holiday foreign key exists, so later holiday edits or deletion cannot alter
the snapshot. Positive rates may round to a zero minor-unit surcharge.

OrderMapper exposes financialSnapshot on create, customer order and staff responses; the read-only
tracking view also includes it. The fields are baseTotalMinor, holidayDefinitionId, holidayName,
holidaySurchargePercentage, holidaySurchargeMinor and holidayApplicableDate. totalMinor remains
the final payable amount. Example current order: totalMinor=8550, baseTotalMinor=8550,
holidaySurchargePercentage=0.00, holidaySurchargeMinor=0, holiday identity null. A nonzero
test fixture has totalMinor=9833, baseTotalMinor=8550, holidaySurchargePercentage=15.00,
holidaySurchargeMinor=1283, with a copied holiday UUID/name and date. This fixture is not
evidence of customer charging.

OrderMapper maps persisted totalMinor to customer and staff responses. CreatePaymentHandler
uses that persisted total for PayPal. PaymentReconciliationHandler and PayPalWebhookInbox
validate provider values against the stored order total; pay-on-pickup and PayID also use it.
The public receipt, order confirmation and private tracking view display the persisted subtotal, holiday rate and amount, and final total. Customer confirmation email uses the same persisted values. Staff order details separately sum line subtotals.

HolidaySurchargeResolver uses HolidayRecurrence, matches inclusive one-time and annual periods,
including crossing years and skipped missing leap-day endpoints. It chooses the highest positive
percentage and uses UUID order for ties. HolidaySurchargeCalculation multiplies the minor-unit
base by BigDecimal percentage, rounds HALF_UP to a minor unit, and checks overflow.

## Public website

The menu and homepage quick-order dialog place configured dishes in the same
pickup cart. Quick order offers a direct checkout link after adding a dish.
Opening the cart drawer requests a server quote. Checkout requests its own quote
and requires the customer to confirm the exact response before submitting. A
cart change invalidates the corresponding response and confirmation. The hook
aborts superseded requests and checks cart identity and quote revision before
rendering. An expired quote can be refreshed. On a quotation conflict, checkout
first checks whether the original submission exists, then refreshes the cart and
quote if lookup confirms it is absent. The customer confirms the replacement.
On an uncertain submission, the browser retains the original request ID, tracking
credential and payload for retry. On replay the server returns the stored order
before checking availability, pricing or expiry.

The public payment choices are Pay in Store (`PAY_AT_RESTAURANT`) and PayPal
(`PAYPAL`) when enabled in payment settings. PayID controls and transfer
instructions are absent from the public website. Its existing backend and staff
paths remain available behind their configuration gates for deferred work. Keep
PayID disabled for the rollout. Historical orders with deferred methods retain
their stored amount and payment history and get contact guidance in the website.

`OrderConfirmationPage` polls the existing tracking-credential protected order
resource and uses its snapshot for the receipt and payment display. The email
capability link uses `ReadOnlyOrderTrackingPage` and its separate read-only
endpoint and token. It does not gain guest contact or payment credentials.
`OrderEmailDetails.format` uses the saved entity when building customer email.
Both plain text and the existing HTML renderer use that content. The subtotal,
holiday rate, surcharge and final total come from the saved order. Old rows with
no holiday keep their original totals.

## Configuration and rollout

| Spring property | Environment variable | Default and effect |
| --- | --- | --- |
| `nakorn.holiday-surcharge.enabled` | `NAKORN_HOLIDAYSURCHARGE_ENABLED` | `false`. When true, every new order requires a signed quote. |
| `nakorn.quotation.signing-key-base64` | `NAKORN_QUOTATION_SIGNINGKEYBASE64` | Blank. With charging disabled the quote is unsigned. With charging enabled a blank key makes quoting unavailable. |
| `nakorn.quotation.validity-seconds` | `NAKORN_QUOTATION_VALIDITYSECONDS` | `300`, valid range 30–900 seconds. |
| `ONLINE_ORDERING_ENABLED` | `ONLINE_ORDERING_ENABLED` | Ordering default. Effective availability also uses the stored operational configuration, restaurant schedule and required verification settings. |
| `PAYPAL_ENABLED` | `PAYPAL_ENABLED` | PayPal default. Effective availability also requires configured credentials and the existing live-configuration validation where applicable. |
| `PAYID_ENABLED` | `PAYID_ENABLED` | `false`. Keep disabled, including any operational configuration override. |

The systemd unit reads `/etc/nakorn-thai/backend.env`. Spring properties can also
be set as JVM system properties. Use a dedicated randomly generated secret with
at least 32 decoded bytes. Use the same key and activation value on every backend
instance and verify effective settings without logging the key. Rotating the key
invalidates outstanding quotes. A malformed key or a lifetime outside the valid
range fails startup.

Before rollout, make a database backup, verify Flyway V43 and backend health,
confirm operating hours and timezone, and verify ordinary checkout against the
deployed frontend contract with charging disabled. Confirm the effective Pay in
Store, PayPal and verification settings and retain the prior application artifact.
Rolling back the artifact does not reverse Flyway migrations. The existing main
workflow deploys to production. Stage 3 validation ran in disposable local environments.

Before activation, require approved consumer price disclosure and GST/accounting
treatment, consistent signing configuration across instances, and cross-platform
acceptance. Verify each in-scope client can place and read orders while the
configuration requires a signed quote.

## Backend and website verification

- Temurin Java 21.0.12 and disposable PostgreSQL 16.15 ran clean Maven verification
  with 563 tests, zero failures, zero errors and zero skips. A fresh schema applied
  all 43 Flyway migrations. Coverage included no-key ordinary orders, signed
  holiday orders, expired and stale quotes, overlaps, annual recurrence, Melbourne
  midnight, request replay, historical integrity, 13 concurrency tests and nine
  surcharge-bearing payment lifecycle tests using mocked providers.
- Node 24.13.0 ran 246 frontend tests with zero failures or skips. Vite completed
  the production build.
- Mocked Chrome browser suites covered checkout and receipts at 390, 768 and
  1440 pixels, PayPal navigation and reconciliation UX, the Pay in Store flow,
  expired and stale quote reconfirmation, a delayed cart response after quantity
  changes, duplicate submission, lost-response recovery, private tracking and
  the homepage quick-order route into checkout.
- The reference disclosure is **$85.50 subtotal**, **15.00%** holiday rate,
  **$12.83 surcharge** and **$98.33 total**.

## Android and remaining acceptance

Established native StaffPlatform evidence from the separate Android assignment
covers 487 passing JVM tests, a debug APK build, lint, instrumentation APK
compilation, 58 mm and 80 mm detailed docket payload tests, and historical and
incomplete financial snapshots. These results are carried forward from the Android assignment.
Physical Android and printer acceptance remain pending. Cross-platform acceptance
must verify the same persisted figures from a website order through staff
handling, payment/refund presentation, and actual printed dockets, including
historical orders and the reference holiday fixture. Staff Web, Staff PWA,
prototypes and legacy Android are outside this implementation.

## Public API contracts

| Operation | Input and access | Result |
| --- | --- | --- |
| `GET /api/orders/csrf` | Same-origin browser request | CSRF header name and token for quote and order writes |
| `POST /api/orders/quote` | CSRF and cart items with expected unit price, quantity and option IDs | 200 with the authoritative quote, or an ordering, availability or pricing error |
| `POST /api/orders` | CSRF, request UUID, tracking token, accepted cart, customer details and configured contact verification | 201 with the persisted snapshot on creation or exact replay. A quotation conflict returns 409 with a machine-readable code. |
| `GET /api/orders/{id}` | `X-Order-Token` with the existing tracking credential | Customer order, receipt, payment and refund state, and financial snapshot |
| `GET /api/order-tracking` | Private email capability in `X-Order-View-Token` | Read-only order status, item snapshots and financial snapshot |
| `GET /api/payments/options` | Public availability read | Website uses `payAtRestaurant` and `paypal` |
| `POST /api/payments/{id}` | Payment CSRF and `X-Order-Token`. Website sends `{"method":"PAYPAL"}`. | Persisted total, payment status and an approval URL when the provider response allows continuation |
| `POST /api/payments/{id}/check` | Payment CSRF and `X-Order-Token` | Reconciled payment state and persisted final total |

An order write requires `requestId`, a 64-character lowercase hexadecimal
`trackingToken`, `customerName`, `phone`, `notes` and `items`. The website
also supplies the selected `paymentMethod`, any required
`phoneVerificationId`, and `quotationToken` from the confirmed response.
`email` is optional. The order UUID and tracking credential are distinct
from the quote token and the private email capability.

## Quotation and confirmation

Example response (IDs, expiry and token are illustrative):

```json
{
  "items": [{"variationId":"<uuid>","collectionId":"<uuid>","dishName":"Curry","variationName":"Standard","quantity":1,"unitPriceMinor":8550,"selectedOptions":[]}],
  "currency":"AUD",
  "financialSnapshot":{"baseTotalMinor":8550,"holidayDefinitionId":"<uuid>","holidayName":"Holiday","holidaySurchargePercentage":15.00,"holidaySurchargeMinor":1283,"holidayApplicableDate":"2026-12-25"},
  "totalMinor":9833,
  "quotationToken":"<signed token>",
  "expiresAt":"2026-12-25T01:05:00Z"
}
```

Example confirmed checkout (values illustrative):

```json
{"requestId":"<uuid>","trackingToken":"<64 lowercase hex>","customerName":"Example",
 "phone":"0400000000","notes":"","phoneVerificationId":"<uuid>",
 "paymentMethod":"PAY_AT_RESTAURANT","items":[{"variationId":"<uuid>","collectionId":"<uuid>",
 "quantity":1,"expectedUnitPriceMinor":8550,"selectedOptions":[]}],"quotationToken":"<signed token>"}
```

A 201 order response retains the existing `id`, `reference`, `status`,
`totalMinor`, `currency`, timestamps, customer fields, version, items, payment
and refund fields and adds `financialSnapshot`. Historical example:
`{"baseTotalMinor":8550,"holidayDefinitionId":null,"holidayName":null,"holidaySurchargePercentage":0.00,"holidaySurchargeMinor":0,"holidayApplicableDate":null}`.
A new ordinary order uses the same fields with a non-null local date. Staff responses
also retain `subtotalMinor` for the item subtotal; read-only tracking has
`reference`, status, item snapshots, `totalMinor`, currency and the same snapshot.

Checkout retains its existing fields, with `"quotationToken":"<signed token>"` added.
A conflict has the form `{"code":"QUOTATION_STALE","message":"Please obtain and confirm a new quotation before ordering."}`.
The client should request a new quote and ask the customer to confirm it.

POST /api/orders/quote accepts {"items":[{"variationId":"<uuid>","collectionId":"<uuid>","quantity":1,"expectedUnitPriceMinor":8550,"selectedOptions":[]}]}.
CSRF protection remains enabled; obtain the existing /api/orders/csrf token. The response is
no-store and contains items, currency (AUD), financialSnapshot, totalMinor, quotationToken and
expiresAt. The quote does not consume verification or persist an order. If the key is absent
and charging is disabled, the response contains an authoritative base total, zero
surcharge, `quotationToken: null` and a display expiry. Checkout still validates
menu prices, opening hours and contact verification. Missing key with charging
enabled makes the quote return HTTP 503. Other failures remain errors in the
website. POST /api/orders accepts a quotationToken alongside existing fields.

QuotationService uses a dedicated Base64-encoded HMAC-SHA256 key configured by
nakorn.quotation.signing-key-base64 (at least 32 decoded bytes). Set the same secret on all
instances; rotation invalidates existing signed quotes.
nakorn.quotation.validity-seconds defaults to 300 and is bounded to 30–900 seconds.
QuotationFingerprint hashes a versioned, length-delimited canonical ordering of item IDs,
collections, quantities, option IDs and prices, base and final amounts, applicable date,
holiday snapshot, currency and activation policy. QuotationTokens authenticates that digest,
issuance and expiry. Identical-cart tokens can be reused for distinct order IDs until expiry.

nakorn.holiday-surcharge.enabled defaults to false. When disabled, snapshots use zero and legacy
orders need no quotation. When enabled, every new order requires a valid token, including on a day with a zero surcharge. Requests without a token receive QUOTATION_REQUIRED. Any submitted token is checked before
contact verification. Other 409 codes are QUOTATION_INVALID, QUOTATION_EXPIRED and
QUOTATION_STALE. A client must request and explicitly confirm a fresh quotation after a conflict.
An already-created order is replayed before quotation or pricing checks.

The settings row is locked for reading before the catalog shared advisory lock; holiday and
schedule writes take the settings write lock, including holiday creation, which protects against
phantoms. Configuration is process-local immutable startup configuration; deployments must use
consistent values and signing secrets across instances. Mixed activation values invalidate quotes.
OrderPricingConcurrencyIntegrationTest verifies these lock interactions with separate PostgreSQL connections and bounded synchronization.

PayPal refunds are issued externally and reconciled here. Partial refunds require
manual review. Neither cancellation nor a browser redirect records payment or
executes a refund.

```mermaid
sequenceDiagram
  participant C as Cart or CheckoutPage via publicOrderWrites
  participant Q as QuotationController.quote
  participant P as EffectiveOrderPricing.price
  participant T as QuotationTokens
  participant OC as CreateOrderController
  participant O as CreateOrderHandler.handle
  participant DB as PostgreSQL
  participant Pay as CreatePaymentHandler.start
  C->>OC: GET /api/orders/csrf
  OC-->>C: CSRF header and token
  C->>Q: POST /api/orders/quote with CSRF
  Q->>P: Price cart under schedule and menu locks
  P-->>Q: Lines and financial snapshot
  alt Signing key configured
    Q->>T: Sign canonical pricing fingerprint
    Q-->>C: Price, token and expiry
  else Charging disabled and key absent
    Q-->>C: Base price, null token and expiry
  else Charging enabled and key absent
    Q-->>C: 503 quotation unavailable
  end
  Note over C: Checkout requires confirmation of current response
  C->>OC: POST /api/orders with request ID and quote
  OC->>O: handle validated request
  O->>DB: Lock request ID and look for existing order
  alt Existing request matches order and tracking credential
    O-->>OC: Map original persisted order
  else First submission
    O->>P: Recalculate current price
    opt Signed token provided
      O->>T: Verify digest and expiration
    end
    Note over O: Reject missing token while charging is enabled
    O->>DB: Consume contact verification and persist the financial snapshot
    O-->>OC: Map persisted order
  end
  OC-->>C: 201 order response
  opt PayPal selected
    C->>Pay: POST /api/payments/{id} after order creation
    Pay->>DB: Read persisted final total
    Pay-->>C: Payment response
  end
```

```mermaid
sequenceDiagram
  participant C as Customer
  participant O as CreateOrderHandler.handle
  participant DB as PostgreSQL
  participant A as HolidayDefinitionService.save
  participant Pay as CreatePaymentHandler.start
  participant R as PaymentReconciliationHandler
  participant W as PayPalWebhookInbox.processOne
  participant P as PayPal provider
  C->>O: Submit quote and cart
  O->>DB: Begin transaction; idempotency and shared pricing locks
  A->>DB: Request settings write lock
  Note over A,DB: Conflicting administrator update waits
  O->>O: Recalculate and verify quotation
  alt Quote differs
    O-->>C: 409 QUOTATION_STALE; rollback
  else Quote matches
    O->>DB: Persist order and financial snapshot; commit
    O-->>C: Confirmed order
  end
  DB-->>A: Lock released; administrator commits change
  C->>Pay: Start payment
  Pay->>DB: Read persisted final total
  Pay->>P: Create provider order for persisted total
  R->>P: Fetch or capture; validate amount and currency
  Note over C,W: Cancellation creates an obligation; refund is external
  P-->>W: Verified event enters inbox
  W->>P: Read capture and refund evidence
  W->>DB: Reconcile against persisted final total
```

```mermaid
flowchart LR
  Cart --> Quote[QuotationController.quote]
  Quote --> Pricing[EffectiveOrderPricing.price]
  Cart --> Confirmation[Customer confirms quote]
  Confirmation --> Create[CreateOrderHandler.handle]
  Create --> Pricing
  Pricing --> Menu[OrderPricingService and MenuPricing]
  Pricing --> Holiday[HolidaySurchargeResolver and calculator]
  Create --> Snapshot[Persisted order financial snapshot]
  Snapshot --> Pickup[Pay on pickup]
  Snapshot --> PayPal[PayPal and reconciliation]
  Snapshot --> Receipt[OrderMapper and OrderConfirmationPage]
  Snapshot --> Tracking[Read-only tracking endpoint and ReadOnlyOrderTrackingPage]
  Snapshot --> Email[SendOrderConfirmationHandler and OrderEmailDetails]
```
