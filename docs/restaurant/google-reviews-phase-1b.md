# Google Reviews Phase 1B

## Executive summary

Phase 1A established Google Business Profile connectivity according to the supplied operational baseline. StaffPlatform on the Samsung SM-X210 reported the Nakorn Thai Restaurant & Bar location, 482 reviews, a rating near 4.6, and a last success on 1 December 2026 at 11:32 Melbourne time. It showed zero featured reviews and disabled website display. The supplied callback check returned an application-generated HTTP 400 without authorization parameters. These observations describe the live baseline. Phase 1B verification used synthetic reviews, mock Google HTTP responses, an isolated PostgreSQL instance, and separately installed Samsung test packages.

Phase 1B preserves staff review browsing, OAuth, location selection, and scheduled and manual synchronization. It formats the overall rating to one decimal in the Android display locale, binds staff-visible aggregates to the same usable snapshot as the review list, and stops persisting review aggregates and Google location labels. It closes API and preview publication paths, disables featured selections, and removes an independently hard-coded Google-labeled testimonial block from the homepage render. The existing connection, credential format, master key, callback URL, and default one-hour interval carry forward.

The release requires sign-off for legacy cache deletion, backup and callback logging controls, and verification of actual Google cache headers. The official sources do not establish that caching the full review corpus each hour or publishing curated testimonials is permitted. Publication is closed in code and must remain closed.

## Request and storage trace

| Layer | Repository evidence |
| --- | --- |
| Provider | [GoogleBusinessClient](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleBusinessClient.java) constructs the OAuth URL, exchanges credentials and calls Account Management, Business Information and v4 Reviews. The first review page supplies `totalReviewCount` and `averageRating`. |
| HTTP and security | [GoogleReviewsController](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsController.java#L15) defines staff status, authorization, location, review, settings and sync routes and the two public routes. [SecurityConfig](../../backend/src/main/java/au/com/nakornthai/shared/security/SecurityConfig.java#L26) permits the GET callback and empty public feed. Restaurant staff requests require ADMIN, and staff writes follow the existing CSRF flow. |
| Orchestration | [GoogleReviewsService](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsService.java) owns the state machine, JDBC bookkeeping, snapshot and lifecycle. [GoogleReviewsScheduling](../../backend/src/main/java/au/com/nakornthai/restaurant/googlereviews/GoogleReviewsScheduling.java) supplies the dedicated worker pool. |
| Storage and encryption | [V40](../../backend/src/main/resources/db/migration/V40__google_business_reviews.sql) adds connection, OAuth and selection tables for restaurant ID 1. [AesCredentialCipher](../../backend/src/main/java/au/com/nakornthai/restaurant/infrastructure/AesCredentialCipher.java) uses AES-256-GCM and context-bound authenticated encryption with the existing versioned format. |
| Native application | [GoogleReviewsRepository](../../staff-platform/app/src/main/java/dev/techlabs/staffplatform/features/googlereviews/GoogleReviewsRepository.java) uses the ADMIN session key, protected API calls and CSRF. [GoogleReviewsViewModel](../../staff-platform/app/src/main/java/dev/techlabs/staffplatform/features/googlereviews/GoogleReviewsViewModel.java) owns in-memory UI state and pagination. [GoogleReviewsFragment](../../staff-platform/app/src/main/java/dev/techlabs/staffplatform/features/googlereviews/GoogleReviewsFragment.java) renders the Java/XML three-tab workspace. |
| Website | [HomePage](../../frontend/src/website/pages/HomePage.jsx) previously rendered [a static testimonial component](../../frontend/src/website/components/Reviews.jsx) with a Google badge. The component used bundled copy. The React source has no consumer of `/api/public/google-reviews`. |

The observed 482 is Google's reported **location total**. The former code wrote this number to the connection row. It never counted 482 stored review records because V40 has no review-body table. The number retrieved in a particular live run is unverified. Staff list totals count deduplicated, parsed records matching the current filters. Missing or invalid provider aggregates remain absent, and the backend retains the original numeric precision.

| Data | Phase 1A | Phase 1B |
| --- | --- | --- |
| Review ID, displayed reviewer name or anonymous fallback, rating, text, create and update timestamps, owner reply | JVM snapshot. Staff DTO used a SHA-256 review ID. No reviewer photo, profile link or Google account ID was extracted. | Same management view. Memory only, bounded by provider headers and the local TTL. Successful complete refresh replaces the snapshot. |
| Provider rating and count | Snapshot and PostgreSQL columns. | Snapshot only. Legacy columns cleared by scheduled housekeeping. |
| Location resource and display metadata | Resource, title, address and Maps URL in PostgreSQL. | Owner-selected resource remains the routing pointer. Title, address and Maps URL are memory-only and subject to provider headers and a one-day ceiling. Legacy metadata columns are cleared by housekeeping. |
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

### Review synchronization

```mermaid
flowchart TD
    M[ADMIN manual sync or hourly worker] --> L[Coalesce locally and acquire PostgreSQL advisory lock]
    L --> P[Fetch provider pages under bounded retry and time limits]
    P -->|Failed or not cacheable| E[Record attempt and error]
    P -->|Complete and cacheable| D[Update success for unchanged connection generation]
    D -->|Commit| S[Replace JVM snapshot]
    D -->|Rollback or generation changed| K[Discard candidate snapshot]
```

### Content expiration

```mermaid
flowchart LR
    P[Provider response headers] --> E[Earlier of provider deadline and local ceiling]
    E --> S[Generation-scoped JVM snapshot]
    S --> R[Reads check expiry and connection state]
    S --> C[Minute housekeeping releases expired data]
    G[Disconnect, location change or revoked grant] --> C
    D[Legacy SQL content and expired OAuth attempts] --> C
```

### StaffPlatform presentation

```mermaid
flowchart LR
    API[ADMIN API with no-store] --> Repo[StaffPlatform repository]
    Repo --> VM[ViewModel and LiveData]
    VM --> List[Reviews, search, star filter and sort]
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
| GR-03 | High | `GoogleReviewsService.java:243–257, 367–439` persisted summaries and selection identifiers independently of the snapshot. Expiration applied inconsistently to status, and housekeeping shared one worker with network calls. | Provider cache directives and a local ceiling govern review reuse. Staff status reads the same active snapshot. Aggregate and label writes were removed. A separate scheduler slot permits cleanup during network reads. Tests cover provider restrictions, expiry before cleanup, legacy cleanup, edited/deleted reviews, location isolation and disablement. | The owner-selected location routing pointer remains durable. Actual production header behavior, cache amount and cadence, and historical backup copies require review. |
| GR-04 | High | `GoogleReviewsService.java:93–140, 451–454` had S256 and one-time state already. Invalid credential decryption could fail outside feature error handling, consumed attempts could outlive revocation until expiry, and access tokens were immediately discarded and refreshed on every provider operation. | Callback validates the active ADMIN session again when staging. Housekeeping removes revoked or unauthorized attempts. Readiness and safe credential errors preserve ciphertext compatibility. Only a successful Google revocation response confirms remote revocation. Access tokens use a conservative expiry margin and a local single renewal lock. Explicit refresh-token replacement is encrypted and committed independently of review success. MockMvc and cipher tests cover state, replay, expiry, scope construction, and refresh handling. | Actual Google consent, OAuth verification status and reverse-proxy log settings were not examined on the live account. Access-token reuse and cooldown are local to one process. |
| GR-05 | High | `GoogleBusinessClient.get` treated a resource 401 as a revoked grant. Retry-After stopped one call without blocking the next. A review list read could launch provider sync after expiry. `GoogleReviewsService.runSync` wrote the transaction-start time as success and exposed no safe diagnostic for a failed SQL commit. | A resource 401 invalidates the token and allows one fresh-token attempt. 429 and Retry-After establish a client cooldown. Bounded pagination and existing advisory locking remain. Staff reads do not generate Google traffic. Only an atomic successful write advances the completion timestamp. Simulated database failure, partial reads, coalescing and provider errors exercise those paths. | Complete database unavailability prevents persistence of attempt status. The worker emits sanitized diagnostics. Startup rehydrates memory on the first scheduled attempt. |
| GR-06 | Medium | Staff review rows and detail could survive route errors, deleted results and pause. Sync was enabled without a selected location. The empty filter state could hide an expired snapshot. | The ViewModel clears stale rows on access and location changes, failed reads and pause. It revalidates the active screen once per minute and polls manual sync at 1.5 seconds. The fragment distinguishes unavailable snapshots from empty search results and enables sync only for a selectable valid connection. | Data visible on an active screen can lag a server-side withdrawal by one polling interval or the lifetime of an already-open view until the next refresh response. |

## Google policy assessment

The Business Profile Additional Terms, Business Profile API policies and general Google APIs terms apply in that order when they conflict. API access and the restaurant's authorization establish access to the listing for the approved project and use. Permission for copying or publicly redistributing reviewer content needs separate evidence. [Business Profile API Terms](https://developers.google.com/my-business/content/terms) [Business Profile Additional Terms](https://support.google.com/business/answer/9292476) [Google APIs Terms, §§5–6](https://developers.google.com/terms#section_5_content)

| Requirement and official section | Original state | Phase 1B evidence and status |
| --- | --- | --- |
| Authorized listing management and reporting. [Business Profile API policies, General API policies](https://developers.google.com/my-business/content/policies#general-api-policies) | Owner-selected location and ADMIN management UI, with a separate public feed switch. | Staff endpoints verify ADMIN under Spring Security. Location is validated against the grant. Public delivery is closed. Confirm the exact approved application and authorized audience through the owner's Google project records. |
| Temporary limited performance caching, secure storage and no manipulation or aggregation. [Business Profile API policies, Content storage](https://developers.google.com/my-business/content/policies#content-storage) | Full short-lived review snapshot, separately persisted aggregates and display labels, durable derived identifiers. | Review and aggregate data live in one generation-scoped memory snapshot. At the default interval the local ceiling is 65 minutes and the maximum supported ceiling is two hours. The app does not calculate a new average, retain review history or curate. Google does not quantify allowable volume here or explicitly confirm repeated full-list caching. Internal display filtering and deduplication serve management and do not create a derived content archive. Confirm amount, cadence and intended presentation. |
| Provider cache limits and post-termination deletion. [Google APIs Terms, §§5(e), 8(b)](https://developers.google.com/terms#section_5_content) | Local TTL only for review bodies. Legacy associations could survive disconnect and location changes. | Reviews and labels observe explicit `no-store`, `no-cache`, `max-age` and `Expires` limits. Review restrictions withdraw the snapshot. Disconnect and grant/location replacement hide or retire old data. Termination must also cover stored routing data, credentials, logs, backups and retained WAL operationally. Verify actual response headers in approved staging. |
| Attribution and source integrity. [Business Profile API policies, Branding and trademarks](https://developers.google.com/my-business/content/policies#unauthorized-use-of-branding-and-trademarks) [Google APIs Terms, §6](https://developers.google.com/terms#section_6_brand_features_attribution) | Review IDs and ratings were repackaged for both staff and public APIs. Staff cards labeled publication state. | Staff displays provider attribution and original reviewer names where available, without public testimonials. The end-to-end exact branding requirements for any future display remain open. |
| Transparent OAuth access and secure handling, with additional requirements for sensitive or restricted scopes where applicable. [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy) | Server-side OAuth using encrypted DB credentials, session linkage and ADMIN access. | Session revalidation, encrypted rotation, no-store responses and mock verification. Review the actual consent disclosure, privacy policy, project verification classification, staff audience, retention and any portability duties before acceptance. The app does not provide a review-content export. |
| Easy disconnection and relinquishing access, including third-party termination duties where applicable. [Business Profile API policies, Termination of end-client relationship](https://developers.google.com/my-business/content/policies#termination-of-end-client-relationship) | Existing disconnect called Google and cleared local state. It treated Google HTTP 400 as successful revocation, and featured associations could remain. | Disconnect clears local content and credentials. If remote revocation cannot be confirmed, Android instructs the user to remove access in their Google Account. Neither disconnect nor revocation was exercised live. [Google Web Server OAuth, Token revocation](https://developers.google.com/identity/protocols/oauth2/web-server#tokenrevoke) |
| Own-project automation and quota. [Business Profile API policies, Automated use](https://developers.google.com/my-business/content/policies#automated-use-of-your-business-profile-project) [Business Profile API quota limits](https://developers.google.com/my-business/content/limits) | Hourly reads plus manual sync and an expiry-triggered read. No external automation API for delegated clients. | Hourly own-project reads remain read-only, subject to verified access and policy. Removed read-triggered fetches. Pagination is capped at 200 pages per endpoint with a two-minute budget per traversal plus the final in-flight timeout. Connect and read timeouts are 5 and 12 seconds. Quota cooldown observes Retry-After with a one-minute minimum, or one minute when absent on 429. Exact project quota and scheduled full-list permission remain owner verification items. |
| Public republication and curated testimonials. [Business Profile API policies](https://developers.google.com/my-business/content/policies) [Google APIs Terms, §5(e)](https://developers.google.com/terms#section_5_content) | Publication depended on environment and homepage settings. Prepared curation and preview were possible without public approval. | Closed for all flag combinations, stale states and credentials. Content reuse outside staff management remains unestablished. |

## Testing

Test runs and their acceptance evidence are listed below. Synthetic Google replies were used throughout. No production Google calls or live mutations were required.

| Area | Command and result |
| --- | --- |
| Backend | From `backend/`, `mvn -o -B -ntp verify` with Java 21 and `DB_TEST_URL`, `DB_TEST_USERNAME` and `DB_TEST_PASSWORD` set to a fresh loopback PostgreSQL 16 database. All 592 tests passed with zero skips, including 10 mocked Google client tests, 12 Google Reviews PostgreSQL integration tests and two shared cipher tests. The executable JAR was packaged. |
| Flyway | Applied and validated migrations V1–V45 on the fresh PostgreSQL schema during Maven verification. V40 connection/OAuth/selection compatibility, legacy cleanup and transaction rollback were exercised by the PostgreSQL integration tests. |
| Android JVM and build | From `staff-platform/`, `./gradlew --offline --no-configuration-cache -I /tmp/nakorn-phase1b-android.gradle -PapiBaseUrl=https://phase1b.invalid/ :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`. Gradle succeeded with 504 tests passed and one pre-existing skipped test, `OrdersHttpTest.repositoryReadsOrdersFromIsolatedSpringBoot`, which requires separate Stage 4 fixture services. The init script set the debug `applicationIdSuffix` to `.phase1b`. |
| Samsung SM-X210 | Installed isolated application and instrumentation APKs with `adb install -r`. Ran `adb shell am instrument -w -r -e expectedOrientation portrait -e class dev.techlabs.staffplatform.GoogleReviewsUiTest dev.techlabs.staffplatform.phase1b.test/dev.techlabs.staffplatform.auth.StaffPlatformTestRunner`. All 10 portrait tests passed. Ran the rating test again with `expectedOrientation landscape` and the class selector ending `#displaysRoundedRatingInConfiguredOrientation`. The landscape test passed. |
| Frontend | From `frontend/`, `npm test` passed all 247 tests and `npm run build` succeeded. The sandbox reported that it could not bind Vite's test WebSocket listener, and the tests completed. `rg -l 'Loved by Our Customers' dist` returned no match in the final bundle. |
| Working tree | `git diff --check` passed. The working tree started clean and contains 13 modified and three new Phase 1B files. All changes are unstaged. No commit, push, merge or deployment was performed. |

Environment findings. The sandbox blocked the initial PostgreSQL listener and ADB daemon bind. The isolated PostgreSQL instance and ADB ran through approved host commands. Initial Java 21 runs pointed at an empty JDK directory and were rerun using Temurin 21. One reused-database run failed the unchanged `ConfigurationIntegrationTest.businessSettingsNeverAcceptCredentialFields` assertion because pre-existing fixture audit rows remained. Fresh-database runs use a new database to avoid that dependency. The first tablet run encountered a sleeping, locked screen and Android 16's large-screen per-app orientation behavior. The successful runs used system rotation through ADB, checked each effective Android configuration, and restored the prior rotation afterward.

## Deployment and rollback

- **Inventory.** Backend changes are `GoogleBusinessClient.java`, `GoogleReviewsController.java`, `GoogleReviewsScheduling.java`, `GoogleReviewsService.java`, `GoogleBusinessClientTest.java`, `GoogleReviewsIntegrationTest.java`, and the existing `backend/GOOGLE_REVIEWS.md` guide. StaffPlatform changes are `GoogleReviewRating.java`, `GoogleReviewsFragment.java`, `GoogleReviewsViewModel.java`, `google_reviews.xml`, `GoogleReviewRatingTest.java`, `GoogleReviewsUiTest.java`, and `FakeGoogleReviewsApi.java`. The website change is `HomePage.jsx`. This report is the remaining addition.
- **Database.** Phase 1B adds no migration and edits no applied migration. Honor existing Flyway deployment order through V45. The first cleanup clears legacy title, address, Maps URL and aggregate columns and deletes all `google_review_selection` rows. This is irreversible runtime data cleanup, even though the migration is unchanged. Obtain owner sign-off before deploying the backend. The refresh ciphertext, selected location, application settings and encryption master key are preserved.
- **Environment.** Preserve the existing `GOOGLE_BUSINESS_CLIENT_ID`, `GOOGLE_BUSINESS_CLIENT_SECRET`, `GOOGLE_BUSINESS_REDIRECT_URI`, and `NAKORN_CREDENTIAL_MASTER_KEY`. Keep `GOOGLE_REVIEWS_ENABLED=true`, `GOOGLE_REVIEWS_PUBLIC_USE_APPROVED=false`, and `GOOGLE_REVIEWS_SYNC_DELAY_MS=3600000`. The public-use flag no longer opens a publication path.
- **Proxy.** In the active HTTPS vhost, add an exact match for the callback before validating and reloading Nginx. Disable access logging and route-local error logging on that location, keep upstream routing and forwarding headers consistent with the existing API location, and confirm that proxy errors, tracing, CDN and WAF logs omit or redact query values. Use Spring route-template completion logs and health monitoring for callback diagnostics. Check the full telemetry path for query or body recording, and avoid HTTP client wire logging. No live configuration was edited.

```nginx
location = /api/integrations/google/callback {
    access_log off;
    error_log /dev/null crit;
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_cache off;
    proxy_read_timeout 30s;
}
```

- **Backups.** Inventory legacy dumps, replicas, WAL archives, snapshots and application/device logs. Encrypt and restrict backups, ensure old provider content cannot survive beyond the applicable provider deadline, and establish deletion procedures for disconnect or termination. Exclude `google_review_oauth` and `google_review_selection` data from new logical backups where restore requirements allow. Preserve the active credential and settings in controlled encrypted backups. Physical backups cannot exclude those tables. Document the actual purge window, including off-site replicas and restores, before accepting retention compliance. Never restore obsolete featured content into a routable service.
- **Order and post-deploy checks.** Approve cleanup and resolve cache-policy acceptance in staging. Confirm proxy logging and validate the existing encrypted connection on the staged backend. Roll out the backend and website together to close both publication paths. Check anonymous public feed HTTP 200 with `enabled:false` and no reviews, malformed callback HTTP 400, ADMIN-only staff access, and existing location, last success, summary and device UI. Let the ordinary scheduled sync rebuild memory and verify with the existing connection. Keep real review content and callback query values out of reports. Install the APK after the backend so the device reflects the server's publication behavior.
- **APK.** Build from `staff-platform/` with Java 21 and its Android SDK. Use `./gradlew :app:testDebugUnitTest :app:assembleDebug` for a debug build, or the established signed release packaging for a managed deployment. Set `-PapiBaseUrl=https://<target>/` when the default production origin is inappropriate. An in-place update requires an APK signed with the existing app's signing key. The acceptance APKs used the temporary `.phase1b` suffix and `https://phase1b.invalid/` with the fake instrumentation backend.
- **Rollback.** No Flyway rollback is required. Prefer a forward fix or a rollback binary carrying the closed publication behavior. Any pre-Phase-1B backend rollback requires verifying the server's public flag is false before routing traffic. Keep the Phase 1B website or block the old testimonial render. Rolling back native presentation would restore the raw rating and obsolete controls. The legacy rows purged during cleanup cannot be recovered from the new application, and restoring old cache data would undo the retention correction. Keep the credential key and OAuth registration unchanged.

## Phase 2 readiness

A curated public feed using Business Profile API content has no established permission. Keep it closed while the owner confirms permitted scope, amount and purpose of internal caching, cache headers, allowable display and attribution, and any separate rights or written Google approval required. Eligibility for the Business Profile API and the restaurant's permission to manage its listing are separate from rights to republish reviews.

A link to the public Google Maps listing avoids copying API review content. First-party testimonials collected under appropriate publication consent provide another route without recycling Google text. A future Places API integration would need a separate assessment under its own display, retrieval, attribution, storage and billing rules. The Places policy does not establish permission to prepare curated testimonials. [Business Profile API policies](https://developers.google.com/my-business/content/policies) [Places API policies and attributions](https://developers.google.com/maps/documentation/places/web-service/policies)

Suggested commit message is `fix(google-reviews): harden staff sync and close public display`.
