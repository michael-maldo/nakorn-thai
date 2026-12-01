# Google Reviews Phase 1B

## Executive summary

Phase 1A established Google Business Profile connectivity according to the supplied operational baseline. StaffPlatform on the Samsung SM-X210 reported the Nakorn Thai Restaurant & Bar location, 482 reviews, a rating near 4.6, and a last success on 1 December 2026 at 11:32 Melbourne time. It showed zero featured reviews and disabled website display. The supplied callback check returned an application-generated HTTP 400 without authorization parameters. These observations describe the live baseline. Phase 1B verification used synthetic reviews, mock Google HTTP responses, an isolated PostgreSQL instance, and separately installed Samsung test packages.

The accepted Phase 1B baseline at `82de57e` protected OAuth, corrected StaffPlatform rating presentation, limited backend retention, and closed public Google review publication. The backend still fetched every provider page at startup, hourly, after location selection and on manual sync. The final Phase 1B correction removes that corpus collection. An authorized staff member opens one page explicitly with **Load reviews** or **Next page**. Status polling, navigation and housekeeping are independent of Google review retrieval.

**Recommended closure status: Operationally accepted for the staff-only development release.** The deployment record identifies the activated backend revision. The owner completed live database and tablet acceptance. Direct observation of Google's response cache directives remains an open evidence item. Keep public publication disabled.

## Final operational acceptance

The development environment is `https://nakorn-thai.tech-labs.dev/`. The release contains the original Phase 1B commit `82de57e` and the final caching correction `48736de`, merged into main at `83cde07`. The local Git history confirms those relationships. The merge and the caching correction have identical backend, StaffPlatform and backend deployment source in the compared paths.

### Deployed backend revision

GitHub Actions deployment run **46559996244**, attempt **1**, records head SHA `83cde07c61753f654d86f588ec1e6fa9bf4daaa1`. The **Upload and activate backend** step succeeded on **1 December 2026 at 02:21:26 UTC**. Its log confirms backend release `83cde07c61753f654d86f588ec1e6fa9bf4daaa1-46559996244-1` was healthy. This was the latest main deployment run in the workflow history reviewed. The workflow builds the release name from the commit, run and attempt. The activation script switches `current`, restarts the service and emits the health confirmation after probing it. The systemd unit launches the JAR through that path. This establishes the exact activated revision for the accepted deployment. The closure review did not inspect the running VPS process or its symlink directly. [GitHub Actions backend deployment job](https://github.com/michael-maldo/nakorn-thai/actions/runs/46559996244/job/142344714342) · [Deployment workflow](../../.github/workflows/deploy.yml#L146) · [Activation script](../../infrastructure/scripts/activate-backend.sh#L4) · [Systemd unit](../../infrastructure/systemd/nakorn-thai-backend.service#L10)

### Completed checks reported by the owner

| Area | Accepted result |
| --- | --- |
| Local test executions | **1,372 successful executions** across the Phase 1B work. The focused results below are retained as historical evidence. |
| Recovery preparation | PostgreSQL backup encrypted and successfully restored to an isolated database with **52 tables**. The encrypted off-server database backup and encrypted master key backup each passed checksum verification. |
| Live PostgreSQL | **14/14 passed**. All six legacy metadata fields were cleared, namely `location_title`, `location_address`, `maps_url`, `metadata_loaded_at`, `total_reviews`, and `overall_rating`. The existing encrypted credential and selected location remained present. The OAuth attempt and review selection tables each held zero records. |
| Service and device | Backend service active. Updated StaffPlatform APK installed on the Samsung SM-X210. **12/12 live functional checks passed**. |

Manual acceptance covered the existing Google connection and selected location, no automatic review loading, explicit **Load reviews**, a maximum of 25 reviews per page, the provider aggregate rating and count, **Next page**, search and star filtering on the current page, page clearance on navigation, both orientations, and disabled public publication. The closure review used these completed results, Git history, and the existing CI deployment record. It made no VPS or database connection and issued no Google review request.

### Review retention and scheduling evidence

The activated revision has one Google Reviews scheduled method, `cleanup`. It clears expired authorization attempts and legacy metadata without calling the reviews API. The staff `POST /api/staff/restaurant/google-reviews/page` route performs one provider page operation per staff action, with bounded retries. The previous list and sync routes return HTTP 410. The service clears its shared in-flight reference before completing a page response. Completed review bodies have no reusable server cache or persistence path. The Android active view can hold a page briefly for presentation and clears it on expiry or navigation. [Scheduled cleanup and request lifecycle](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsService.java#L267) · [Staff review routes](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsController.java#L61)

The live database checks confirm the legacy persisted fields and selections were cleared. The tablet checks corroborate explicit retrieval and active-view clearance. Together with the verified activated revision, this supports operational acceptance of on-demand retrieval and the absence of a completed-page cache. The available runtime evidence establishes neither direct observation of the JVM heap nor a continuous count of outbound requests over an idle interval. If independent runtime corroboration is needed, correlate already-recorded route-template events for the staff page endpoint with any existing review-request timestamp samples from an idle interval. Those records can corroborate observed behavior within that interval.

### Provider cache directives and remaining policy uncertainty

The deployed Google client reads upstream cache metadata and applies it to in-flight sharing and display timing. Existing request-completion diagnostics emit the route template, status, timing and correlation fields. They provide no upstream cache directives. The staff endpoint's own `Cache-Control: no-store`, successful page display and database cleanup cannot identify Google's response headers. The available records therefore leave the actual upstream directives unverified. [Google response processing](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleBusinessClient.java#L245) · [Sanitized completion logging](../../backend/src/main/java/au/com/nakornthai/shared/observability/LoggingAspect.java#L28) · [Staff response cache control](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsController.java#L110)

If explicit verification is required, first use an existing sanitized upstream record if the operator has one. Otherwise, with separate authorization, enable temporary one-shot observation at the Google review response handler during the next ordinary staff **Load reviews** action. Record only normalized `no-store` and `no-cache` flags, the parsed freshness or expiry interval, and whether the headers were absent or invalid. Disable the observation after that response. Exclude raw headers, URLs and query strings, cursors, identifiers, credentials, tokens, authorization codes and review bodies. This procedure needs no extra Google request and records one observation for that response.

Google's published policy limits temporary retention to limited amounts for performance, requires secure storage and content integrity, and carries a 30-calendar-day ceiling. Its API terms also restrict caching beyond the upstream cache header. These sources do not set a permitted review count or establish that this integration's brief active-view presentation or durable selected-location pointer is approved in every circumstance. Actual headers would clarify the observed response behavior. They would leave questions about approved use, staff audience and public republication separate. **Close Phase 1B operationally for staff use, retain these policy limitations in the acceptance record, and keep `GOOGLE_REVIEWS_PUBLIC_USE_APPROVED=false`.** [Business Profile API policies](https://developers.google.com/my-business/content/policies#content-storage) · [Google APIs Terms, §5(e)](https://developers.google.com/terms#section_5_content)

## Request and storage trace

| Layer | Repository evidence |
| --- | --- |
| Provider | [GoogleBusinessClient](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleBusinessClient.java) constructs the OAuth URL, exchanges credentials and calls Account Management, Business Information and v4 Reviews. Each review response can supply `totalReviewCount` and `averageRating` for the location. |
| HTTP and security | [GoogleReviewsController](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsController.java#L15) defines staff status, authorization, location, review page and settings routes and the two public routes. [SecurityConfig](../../backend/src/main/java/au/com/nakornthai/shared/security/SecurityConfig.java#L26) permits the GET callback and empty public feed. Restaurant staff requests require ADMIN, and staff writes follow the existing CSRF flow. |
| Orchestration | [GoogleReviewsService](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsService.java) owns the state machine, JDBC bookkeeping, page request controls and lifecycle. [GoogleReviewsScheduling](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsScheduling.java) supplies the dedicated housekeeping scheduler. |
| Storage and encryption | [V40](../../backend/src/main/resources/db/migration/V40__google_business_reviews.sql) adds connection, OAuth and selection tables for restaurant ID 1. [AesCredentialCipher](../../backend/src/main/java/au/com/nakornthai/restaurant/infrastructure/AesCredentialCipher.java) uses AES-256-GCM and context-bound authenticated encryption with the existing versioned format. |
| Native application | [GoogleReviewsRepository](../../staff-platform/app/src/main/java/dev/techlabs/staffplatform/features/googlereviews/GoogleReviewsRepository.java) uses the ADMIN session key, protected API calls and CSRF. [GoogleReviewsViewModel](../../staff-platform/app/src/main/java/dev/techlabs/staffplatform/features/googlereviews/GoogleReviewsViewModel.java) owns in-memory UI state and pagination. [GoogleReviewsFragment](../../staff-platform/app/src/main/java/dev/techlabs/staffplatform/features/googlereviews/GoogleReviewsFragment.java) renders the Java/XML three-tab workspace. |
| Website | [HomePage](../../frontend/src/website/pages/HomePage.jsx) previously rendered [a static testimonial component](../../frontend/src/website/components/Reviews.jsx) with a Google badge. The component used bundled copy. The React source has no consumer of `/api/public/google-reviews`. |

The observed 482 is Google's reported **location total**. The former code wrote this number to the connection row. It never counted 482 stored review records because V40 has no review-body table. The number retrieved in a particular live run is unverified. The staff summary is the provider’s location-wide rating and review count when supplied on the open page. Search and star filters only change which rows are visible on that page. Missing or invalid aggregates remain absent, and the Android rating formatter preserves one decimal in the current locale.

| Data | Phase 1A | Phase 1B |
| --- | --- | --- |
| Review ID, displayed reviewer name or anonymous fallback, rating, text, create and update timestamps, owner reply | JVM snapshot. Staff DTO used a SHA-256 review ID. No reviewer photo, profile link or Google account ID was extracted. | One page in server request memory and one visible page in StaffPlatform. No reusable review snapshot, page history, or database rows. |
| Provider rating and count | Snapshot and PostgreSQL columns. | Current page response only. Legacy columns cleared by scheduled housekeeping. |
| Location resource and display metadata | Resource, title, address and Maps URL in PostgreSQL. | Owner-selected resource remains the routing pointer. Selection can populate location labels in memory subject to provider headers and the existing one-day ceiling. Review requests do not refresh location labels. The screen can show a generic label after a restart or label expiry. Housekeeping clears legacy metadata columns. |
| Featured associations | Durable location and review hashes, selection flags, staff actor and timestamp. | Selection and preview disabled. Housekeeping deletes legacy associations. |
| Administrative settings and diagnostics | Display preferences, connection generation, last attempt, success and sanitized error stored in PostgreSQL. | Preferences for count and ordering are retained as disabled configuration. Connection and diagnostic metadata remain durable. |
| OAuth | State hash, staff session, connection generation, expiry, encrypted verifier and pending refresh token. Active encrypted refresh token in the connection row. | Same credential format and linkage. Access tokens stay in memory. Used verifiers are wiped, and cleanup removes expired or unauthorized attempts. |

## Architecture

### OAuth authorization

```mermaid
sequenceDiagram
    participant A as StaffPlatform ADMIN
    participant S as Spring backend
    participant D as PostgreSQL
    participant G as Google OAuth
    A->>S: Connect with live staff session and CSRF
    S->>D: Save state hash and encrypted PKCE verifier for 10 minutes
    S-->>A: HTTPS consent URL with S256 challenge
    A->>G: Sign in and consent in browser
    G->>S: Callback with code and state
    S->>D: Consume state once and check session, role and generation
    S->>G: Exchange authorization code and verifier
    S->>D: Stage encrypted refresh token for the same attempt
    A->>S: Complete as initiating ADMIN
    S->>D: Install credential and advance generation
    A->>S: Select an accessible location
```

### Token refresh

```mermaid
flowchart LR
    R[Authorized provider read] --> C{Matching unexpired access token in JVM?}
    C -->|Yes| U[Use token]
    C -->|No| L[Renew under local lock]
    L --> D[Decrypt saved refresh token]
    D --> G[Google token endpoint]
    G -->|New refresh token| W[Commit encrypted replacement for same generation]
    G -->|Access token only| U
    W --> U
    G -->|Invalid grant| E[Require reconnect and retire cached content]
    U -->|HTTP 401| N[Invalidate and retry once with renewed token]
```

### Staff-initiated review retrieval

```mermaid
flowchart TD
    A[ADMIN taps Load reviews or Next page] --> B[POST page with CSRF and optional encrypted cursor]
    B --> C[Validate generation, order and cursor expiry]
    C --> D[Coalesce eligible matching requests and acquire advisory lock]
    D --> E[Read one Google review page]
    E -->|Complete and current generation| F[Record request success and return no-store response]
    E -->|Error or changed generation| G[Report error and discard page]
    F --> H[Display one page and provider summary]
    I[Status polling and cleanup] --> J[No Google review fetch]
```

### Review content retention

```mermaid
flowchart LR
    A[Provider freshness headers] --> B[Limit in-flight sharing and active display]
    B --> C[Delivered page and totals]
    C --> D[Withdraw on expiry, navigation, pause or connection change]
    E[Legacy database data] --> F[Scheduled cleanup]
```

The previous design followed provider pagination automatically in batches of 50 and retained a complete generation-scoped JVM snapshot for up to 65 minutes at the default cadence. The revised design reads one page per action. It uses the provider's review order and displays the original review text, authorship, rating and response. Search and star filtering are page-local. **Load reviews** returns to the first page. Forward pagination takes one explicitly requested provider token at a time. Changing order clears the open page and requires a new deliberate load.

| Limit | Rationale |
| --- | --- |
| 25 reviews per provider page and 1 MiB per provider GET response | 25 preserves the previous StaffPlatform display size while halving the former provider batch size. The response byte limit bounds input before JSON decoding. Google documents a provider maximum page size of 50. [Google Reviews list reference](https://developers.google.com/my-business/reference/rest/v4/accounts.locations.reviews/list) |
| One provider page operation in flight, with up to four matching waiters, and one second between operations per serving instance | Bounds concurrent memory and prevents repeated taps or distinct requests from piling up. The advisory lock serializes provider review reads across processes. Existing bounded network retries, one access-token renewal on 401, and provider Retry-After cooldown remain. [Google quota guidance](https://developers.google.com/my-business/content/limits) |
| Zero completed review pages retained by the backend | The in-flight entry is detached before the result is delivered. An identical request can join an existing operation only while it is pending, and receives content only if provider freshness permits. Other requests receive HTTP 429 and can retry explicitly. |
| One active Android page, up to two minutes and within provider freshness where specified | The timer is shortened by the round trip. The view clears the page, detail, summary and cursor on expiry, pause or tab change. The one-minute status check also clears the page when the grant or connection generation changes. There is no saved previous page or automatic reload. |
| Direct presentation for responses prohibiting reuse | A response with `no-store`, `no-cache` or zero freshness goes only to the initiating request as a no-store response. It is held only to render the active Android page for up to 30 seconds, shortened by the round trip. It never enters a reusable page cache or a waiter result. A positive freshness deadline that elapses while processing does not gain a new display window. Confirm actual provider response semantics in authorized staging. |
| Ten-minute, order- and generation-bound cursor | Allows sequential navigation without storing a provider token index or exposing a raw token in the URL. The cursor is encrypted using a distinct context under the existing credential cipher, travels in the protected POST body, and is usable only with the selected generation and sort. StaffPlatform discards it with the open page. |

The page size, byte limit, waiter count, throttle, presentation windows and cursor lifetime are application design decisions.

### StaffPlatform presentation

```mermaid
flowchart LR
    API[ADMIN API with no-store] --> Repo[StaffPlatform repository]
    Repo --> VM[ViewModel and LiveData]
    VM --> List[Explicit Load and Next, page-local filters, provider sort]
    VM --> Connection[Google Connection]
    VM --> Settings[Disabled Website Display preferences]
    VM --> Rating[Locale-aware one-decimal rating or placeholder]
```

### Public display approval

```mermaid
flowchart LR
    Public[Anonymous public endpoint] --> Deny[Disabled feed with empty reviews]
    Preview[ADMIN preview] --> Deny
    Settings[ADMIN publication or enable request] --> F[HTTP 403]
    React[React homepage] --> Other[Existing non-review sections]
```

## Findings and corrections

Line numbers below refer to the original revision `cb88dda` unless a link points to the current file.

| ID | Severity | Original evidence and cause | Correction and verification | Remaining limit |
| --- | --- | --- | --- | --- |
| GR-01 | Medium | `GoogleBusinessClient.reviews` parsed the provider average as a double. V40 and `GoogleReviewsService.status` carried it unformatted. `GoogleReviewsFragment.java:188` rendered the raw value. | Fragment applies `GoogleReviewRating`, which uses the display locale, one decimal and a placeholder for missing or invalid values. Summary values are single-line and bounded. JVM formatting tests and Samsung portrait and landscape checks use the original precision with synthetic fixture data. | Device coverage used the Samsung test configuration and English. German decimal punctuation is covered in JVM tests. |
| GR-02 | High | `GoogleReviewsService.java:367–412` allowed durable featuring and public republication when two flags were true. The preview bypassed the public flag. React separately rendered hard-coded Google-labeled copy. | Controller and service return an empty no-store public and preview response, reject featuring and enable attempts, and mask a legacy enabled setting. StaffPlatform removes featuring and preview controls. React no longer renders the static block. MockMvc exercises a true environment flag and directly seeded enabled setting. Production bundle scan checks that the old heading is absent. | Historic testimonial provenance was not established. Its dormant source stays in the repository. Phase 2 requires a new decision and implementation. |
| GR-03 | High | `GoogleReviewsService.java:243–257, 367–439` persisted summaries and selection identifiers independently of the snapshot. Expiration applied inconsistently to status, and housekeeping shared one worker with network calls. | The final correction replaces the snapshot with an authorized single-page response. Client and lifecycle tests verify provider restrictions, page expiry, lack of completed-page reuse, legacy cleanup, location isolation and disablement. | The owner-selected location routing pointer remains durable. Actual provider headers and the applicable terms for transient active presentation still require confirmation. |
| GR-04 | High | `GoogleReviewsService.java:93–140, 451–454` had S256 and one-time state already. Invalid credential decryption could fail outside feature error handling, consumed attempts could outlive revocation until expiry, and access tokens were immediately discarded and refreshed on every provider operation. | Callback validates the active ADMIN session again when staging. Housekeeping removes revoked or unauthorized attempts. Readiness and safe credential errors preserve ciphertext compatibility. Only a successful Google revocation response confirms remote revocation. Access tokens use a conservative expiry margin and a local single renewal lock. Explicit refresh-token replacement is encrypted and committed independently of review success. MockMvc and cipher tests cover state, replay, expiry, scope construction, and refresh handling. | Actual Google consent, OAuth verification status and reverse-proxy log settings were not examined on the live account. Access-token reuse and cooldown are local to one process. |
| GR-05 | High | `GoogleBusinessClient.get` treated a resource 401 as a revoked grant. Retry-After stopped one call without blocking the next. A review list read could launch provider sync after expiry. `GoogleReviewsService.runSync` wrote the transaction-start time as success and exposed no safe diagnostic for a failed SQL commit. | A resource 401 invalidates the token and allows one fresh-token attempt. 429 and Retry-After establish a client cooldown. Explicit one-page retrieval replaces the crawler. Status and housekeeping generate no Google review traffic. Only a successful write advances the completion timestamp. Simulated database failure, concurrent disconnect, coalescing and provider errors exercise those paths. | Complete database unavailability prevents persistence of attempt status. The server emits sanitized diagnostics. Review data appears after an explicit load. |
| GR-06 | Medium | Staff review rows and detail could survive route errors, deleted results and pause. Sync was enabled without a selected location. The empty filter state could hide an expired snapshot. | The ViewModel clears stale rows on access and location changes, failed reads, expiry and pause. The one-minute status check never fetches reviews. The fragment distinguishes loading, empty provider page, empty filtered page, expiry and errors. | Data visible on an active screen can lag a server-side withdrawal by one polling interval or the lifetime of an already-open view until the next refresh response. |

## Google policy assessment

The Business Profile Additional Terms, Business Profile API policies and general Google APIs terms apply in that order when they conflict. API access and the restaurant's authorization establish access to the listing for the approved project and use. Permission for copying or publicly redistributing reviewer content needs separate evidence. [Business Profile API Terms](https://developers.google.com/my-business/content/terms) [Business Profile Additional Terms](https://support.google.com/business/answer/9292476) [Google APIs Terms, §§5–6](https://developers.google.com/terms#section_5_content)

| Requirement and official section | Original state | Phase 1B evidence and status |
| --- | --- | --- |
| Authorized listing management and reporting. [Business Profile API policies, General API policies](https://developers.google.com/my-business/content/policies#general-api-policies) | Owner-selected location and ADMIN management UI, with a separate public feed switch. | Staff endpoints verify ADMIN under Spring Security. Location is validated against the grant. Public delivery is closed. Confirm the exact approved application and authorized audience through the owner's Google project records. |
| Temporary limited performance caching, secure storage and content integrity. [Business Profile API policies, Content storage](https://developers.google.com/my-business/content/policies#content-storage) | The original Phase 1B retained the whole list on its scheduled cadence in an expiring snapshot. | The policy permits limited temporary performance caching, calls for secure storage and sets an outer bound of 30 calendar days. It prohibits alteration or aggregation of stored content. Google does not set a numeric permissible review count here or establish permission for the former recurring complete collection. The correction retains no reusable completed review pages. Counts and averages come directly from Google. |
| Provider cache limits and post-termination deletion. [Google APIs Terms, §§5(e), 8(b)](https://developers.google.com/terms#section_5_content) | The original snapshot honored upstream freshness while retaining the complete reusable list when permitted. | The response observes `no-store`, `no-cache`, `max-age`, `Age`, `Date`, and `Expires` in its reuse or presentation path. Disconnect and generation change invalidate active retrieval and cursor use. Confirm exact headers, purpose, audience and applicable rules for active presentation and the durable owner-selected location pointer. |
| Attribution and source integrity. [Business Profile API policies, Branding and trademarks](https://developers.google.com/my-business/content/policies#unauthorized-use-of-branding-and-trademarks) [Google APIs Terms, §6](https://developers.google.com/terms#section_6_brand_features_attribution) | Review IDs and ratings were repackaged for both staff and public APIs. Staff cards labeled publication state. | Staff displays provider attribution and original reviewer names where available, without public testimonials. The end-to-end exact branding requirements for any future display remain open. |
| Transparent OAuth access and secure handling, with additional requirements for sensitive or restricted scopes where applicable. [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy) | Server-side OAuth using encrypted DB credentials, session linkage and ADMIN access. | Session revalidation, encrypted rotation, no-store responses and mock verification. Review the actual consent disclosure, privacy policy, project verification classification, staff audience, retention and any portability duties before acceptance. The app does not provide a review-content export. |
| Easy disconnection and relinquishing access, including third-party termination duties where applicable. [Business Profile API policies, Termination of end-client relationship](https://developers.google.com/my-business/content/policies#termination-of-end-client-relationship) | Existing disconnect called Google and cleared local state. It treated Google HTTP 400 as successful revocation, and featured associations could remain. | Disconnect clears local content and credentials. If remote revocation cannot be confirmed, Android instructs the user to remove access in their Google Account. Neither disconnect nor revocation was exercised live. [Google Web Server OAuth, Token revocation](https://developers.google.com/identity/protocols/oauth2/web-server#tokenrevoke) |
| Own-project automation and quota. [Business Profile API policies, Automated use](https://developers.google.com/my-business/content/policies#automated-use-of-your-business-profile-project) [Business Profile API quota limits](https://developers.google.com/my-business/content/limits) | Boot, hourly and explicit full-corpus retrieval. | Google distinguishes own-project automation from providing third parties programmatic access. The correction removes the schedule based on storage and request minimization considerations. Matching in-flight requests and bounded throttle reduce quota use. Keep verifying project-specific quota and approved use independently. |
| Public republication and curated testimonials. [Business Profile API policies](https://developers.google.com/my-business/content/policies) [Google APIs Terms, §5(e)](https://developers.google.com/terms#section_5_content) | Publication depended on environment and homepage settings. Prepared curation and preview were possible without public approval. | Closed for all flag combinations, stale states and credentials. Content reuse outside staff management remains unestablished. |

## Local test evidence from the caching correction

| Area | Command and result |
| --- | --- |
| Backend and database | In `backend/`, `mvn -o -B -ntp verify` with Java 21 and isolated PostgreSQL 16 settings. 595 tests passed without skips, including 11 provider HTTP tests and 14 PostgreSQL reviews integration tests. Flyway applied and validated V1–V45. The executable backend JAR was built. The tests cover no scheduled review retrieval, one-page HTTP requests, authorization and CSRF, pagination, bounded bodies, cache timing, throttling, coalescing, token renewal and expiry, concurrent disconnect, legacy cleanup and public denial. |
| Android JVM and builds | In `staff-platform/`, `./gradlew --offline --no-configuration-cache -I /tmp/nakorn-phase1b-android.gradle -PapiBaseUrl=https://phase1b.invalid/ :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`. The temporary init script applies the isolated debug package suffix `.phase1b`. 504 tests passed. One existing order integration test was skipped because it requires separate Stage 4 fixtures. Both APK builds succeeded. |
| Samsung SM-X210 | Ran the `GoogleReviewsUiTest` class through `adb shell am instrument -w -r` against the isolated fixture runner in both orientations. 13 passed in portrait and 13 passed in landscape, including explicit load, next page, active expiry, page-local filters, error states, and resume without a provider request. Both runs used `-e showSyntheticTestActivity true` after the tablet lock screen interrupted an initial run. The option affects only the instrumentation activity. The harness restored the prior device rotation. |
| Frontend | `npm test` passed all 247 tests and `npm run build` succeeded. No frontend changes were required for this correction. |

## Deployment and rollback

Baseline `82de57e` is the comparison point for this correction. The cleanup and backup preparations reported by the owner carry forward. This correction introduces no new data cleanup, database migration, secret, Nginx change, website publication setting or Google project configuration. `GOOGLE_REVIEWS_SYNC_DELAY_MS` has no effect in the revised backend. Preserve the existing encrypted credentials, signing requirements, callback protection, and `GOOGLE_REVIEWS_PUBLIC_USE_APPROVED=false`.

For future releases that change this API contract, deploy the backend and authoritative StaffPlatform APK in the same rollout window. Older APKs receive HTTP 410 from the retired review list and sync routes. The updated APK uses `POST /api/staff/restaurant/google-reviews/page` with ADMIN bearer authentication and existing CSRF. Use the established application ID and signing process for release builds.

For rollback, prefer a forward correction that retains the bounded route. Rolling back to `82de57e` restores the hourly crawler and the old API contract. If that backend must be restored, disable Google Reviews during rollback to keep corpus retrieval off. Roll back its APK as a matching pair if returning to the earlier contract. The public-use flag stays false, and the existing database schema and credential key require no rollback.

### Changed files

- Backend provider and staff API changes are in `GoogleBusinessClient.java`, `GoogleReviewsController.java`, and `GoogleReviewsService.java`. Synthetic tests are in `GoogleBusinessClientTest.java` and `GoogleReviewsIntegrationTest.java`.
- Android presentation and request changes are in `GoogleReviewsFragment.java`, `GoogleReviewsViewModel.java`, `GoogleReviewsRepository.java`, and `values/google_reviews.xml`. Test changes are in `GoogleReviewsRepositoryTest.java`, `GoogleReviewsUiTest.java`, `FakeGoogleReviewsApi.java`, `FakeAuthBackend.java`, and the instrumentation-only `StaffPlatformTestRunner.java`.
- The operational guide is `backend/GOOGLE_REVIEWS.md`. This report records the final Phase 1B correction. The caching correction is merged into main. This closure review updates this report only.

## Phase 2 readiness

A curated public feed using Business Profile API content has no established permission. Keep it closed while the owner confirms permitted scope, amount and purpose of internal caching, cache headers, allowable display and attribution, and any separate rights or written Google approval required. Eligibility for the Business Profile API and the restaurant's permission to manage its listing are separate from rights to republish reviews.

A link to the public Google Maps listing avoids copying API review content. First-party testimonials collected under appropriate publication consent provide another route without recycling Google text. A future Places API integration would need a separate assessment under its own display, retrieval, attribution, storage and billing rules. The Places policy does not establish permission to prepare curated testimonials. [Business Profile API policies](https://developers.google.com/my-business/content/policies) [Places API policies and attributions](https://developers.google.com/maps/documentation/places/web-service/policies)
