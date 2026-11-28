# Holiday surcharge order pricing

Status: quotation and surcharge checkout paths are implemented but financial activation is not approved.
Charging defaults to disabled. Stage 3 consumer disclosure and accounting approval remain activation prerequisites.

Current checkout is immediate pickup. CreateOrderHandler checks the restaurant schedule and
calls EffectiveOrderPricing.price, which calls OrderPricingService.price within the existing transaction. The pricing service takes the
catalog advisory read lock, validates each collection, variation and selected option through
MenuCatalogRules and MenuPricing, checks expected unit prices, and returns the integer minor-unit
base total and transient line snapshots. The handler attaches and persists those snapshots, then
handles the existing order event and notification. Existing-order retries return before pricing.
The pricing service requires a caller transaction and does not persist or consume verification.
The React cart separately computes display totals and does not yet consume quotations. There is no
discount calculation in this path.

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
Staff order details separately sum line subtotals. Customer receipts and printed documents
need a disclosed surcharge breakdown before financial activation.

HolidaySurchargeResolver uses HolidayRecurrence, matches inclusive one-time and annual periods,
including crossing years and skipped missing leap-day endpoints. It chooses the highest positive
percentage and uses UUID order for ties. HolidaySurchargeCalculation multiplies the minor-unit
base by BigDecimal percentage, rounds HALF_UP to a minor unit, and checks overflow.

## Verification status

A clean PostgreSQL 16.15 database passed all 43 Flyway migrations and Hibernate validation.
The final clean Maven verification on Temurin Java 21.0.12 executed 559 tests with no failures, errors, or skips. This included 13 concurrency tests and nine surcharge-bearing payment lifecycle tests. An earlier clean run exposed shared state left by the concurrency test fixture; the fixture was isolated and the full clean run was repeated successfully.
The focused concurrency suite covers both lock orderings for holiday rate and activation, menu price and availability, timezone and opening hours, plus transaction rollback. The payment lifecycle tests create orders via confirmed checkout and exercise mocked PayPal, PayID, pay-at-restaurant, cancellation, and external refund reconciliation. Live provider transactions and real signature verification were not exercised. GST treatment and consumer disclosure remain open.

## Stage 3 handover and deployment

Spring properties: `nakorn.holiday-surcharge.enabled=false`,
`nakorn.quotation.signing-key-base64` (empty means quotation returns 503),
and `nakorn.quotation.validity-seconds=300`. Spring Boot's canonical environment
forms are `NAKORN_HOLIDAYSURCHARGE_ENABLED`, `NAKORN_QUOTATION_SIGNINGKEYBASE64`,
and `NAKORN_QUOTATION_VALIDITYSECONDS`; alternatively use corresponding Java
system properties. Verify the effective values on the staging service without logging
the secret. A malformed or shorter-than-32-byte signing key and a lifetime outside
30–900 seconds fail startup. Use the same randomly generated secret across nodes and
restarts; rotating it invalidates outstanding quotes. Never commit the key.

The supplied workflow `.github/workflows/deploy.yml` targets main and production;
it is not evidence of a staging pipeline. The systemd unit loads
`/etc/nakorn-thai/backend.env`. Provision a staging-specific secret before testing
the quote endpoint; keep the activation property false. A safe rollout must take a
database backup, verify V43 and startup/health, test legacy checkout and quote
responses with dedicated test orders, and retain the prior application artifact.
Rolling back application code does not automatically reverse Flyway V43; assess schema
compatibility and database recovery before rollback. No deployment is performed here.

The public checkout needs `frontend/src/domains/ordering/api/checkoutApi.js`,
`pages/CheckoutPage.jsx`, `components/CheckoutSummary.jsx`, cart model/components,
and `domains/menu/components/QuickOrderDialog.jsx` to request and display the
authoritative quote, require customer confirmation and submit its token. All flows,
including specials and each payment method, must obtain a fresh quote after expiry or
a pricing conflict; do not automatically accept a changed amount.
`domains/payment/components/PaymentForm.jsx` and `api/paymentApi.js` must present
the persisted final amount. `OrderConfirmationPage.jsx`, `ReadOnlyOrderTrackingPage.jsx`,
`shared/staff-orders/components/OrderDetails.jsx`, `StaffOrderCard.jsx`, and
`shared/staff-orders/printing/dockets.js` need snapshot-aware presentation.
Backend confirmation content is built by `OrderEmailDetails` and
`SendOrderConfirmationHandler`. Android StaffPlatform must render the same persisted
snapshot in order lists, details, payment/refund views and FOH/kitchen dockets, including
historical orders with null holiday identity and date.

`financialSnapshot` contains integer `baseTotalMinor` and `holidaySurchargeMinor`,
decimal `holidaySurchargePercentage`, nullable UUID `holidayDefinitionId`, nullable
string `holidayName`, and nullable ISO date `holidayApplicableDate`. Amounts are AUD
minor units; `totalMinor` is final payable. Historical orders have base equal to total,
zero surcharge and null holiday/date. New ordinary orders have zero surcharge and their
local checkout date. Staff and tracking responses carry the same snapshot; tracking
uses its separate read-only capability and must not expose contact details or payment
credentials.

POST /api/orders requires requestId UUID, 64 lowercase hex trackingToken, customerName,
phone, notes, items and any configured phone verification. email, paymentMethod and
quotationToken are optional. Payment methods are PAY_AT_RESTAURANT, PAYPAL and PAYID.
A valid replay returns the original snapshot before quote expiration or price checks.
The token is not a receipt or staff authentication credential.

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
expiresAt. The quote does not consume verification or persist an order. POST /api/orders accepts
an optional quotationToken alongside existing fields.

QuotationService uses a dedicated Base64-encoded HMAC-SHA256 key configured by
nakorn.quotation.signing-key-base64 (at least 32 decoded bytes). Set the same secret on all
instances; rotation invalidates existing quotes. Missing secret makes quotation unavailable.
nakorn.quotation.validity-seconds defaults to 300 and is bounded to 30–900 seconds.
QuotationFingerprint hashes a versioned, length-delimited canonical ordering of item IDs,
collections, quantities, option IDs and prices, base and final amounts, applicable date,
holiday snapshot, currency and activation policy. QuotationTokens authenticates that digest,
issuance and expiry. Identical-cart tokens can be reused for distinct order IDs until expiry.

nakorn.holiday-surcharge.enabled defaults to false. When disabled, snapshots use zero and legacy
orders need no quotation. When enabled, a nonzero monetary surcharge requires a valid token;
legacy requests are rejected with QUOTATION_REQUIRED. Any submitted token is checked before
contact verification. Other 409 codes are QUOTATION_INVALID, QUOTATION_EXPIRED and
QUOTATION_STALE. A client must request and explicitly confirm a fresh quotation after a conflict.
An already-created order is replayed before quotation or pricing checks.

The settings row is locked for reading before the catalog shared advisory lock; holiday and
schedule writes take the settings write lock, including holiday creation, which protects against
phantoms. Configuration is process-local immutable startup configuration; deployments must use
consistent values and signing secrets across instances. Mixed activation values invalidate quotes.
OrderPricingConcurrencyIntegrationTest verifies these lock interactions with separate PostgreSQL connections and bounded synchronization.

Stage 3 must add public cart price disclosure and confirmation, token refresh on expiry/conflict,
and update staff Android/web, customer tracking, emails, receipts and dockets to display the
persisted financial snapshot. Accounting treatment and customer disclosure require approval before activation. PayID relies on staff-confirmed receipts; automatic amount matching is not implemented. PayPal refunds are issued externally and reconciled here; partial refunds require manual review.
Do not enable the flag in staging or production until those prerequisites are met.

```mermaid
sequenceDiagram
  participant C as Customer
  participant Q as QuotationController.quote
  participant P as EffectiveOrderPricing.price
  participant T as QuotationTokens
  participant O as CreateOrderHandler.handle
  participant DB as PostgreSQL
  participant Pay as CreatePaymentHandler
  C->>Q: POST /api/orders/quote
  Q->>P: Price cart under schedule and menu locks
  P-->>Q: Lines and financial snapshot
  Q->>T: Sign canonical pricing fingerprint
  Q-->>C: Price, token and expiry
  C->>O: POST /api/orders with token
  O->>DB: Lock request ID; return existing replay if present
  O->>P: Recalculate current price
  O->>T: Verify digest and expiration
  O->>DB: Persist order and financial snapshot atomically
  C->>Pay: Request payment for persisted order
  Pay->>DB: Read persisted final total
  Pay-->>C: Payment response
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
```
