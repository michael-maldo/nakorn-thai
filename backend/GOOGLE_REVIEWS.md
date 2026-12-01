# Google Business Profile reviews

## Data flow and access

StaffPlatform uses the existing ADMIN session, bearer authentication, and restaurant CSRF endpoint. The Nakorn Thai backend models one restaurant through `restaurant_settings.id = 1`. Requests resolve that restaurant on the server. The integration accepts no client-supplied restaurant ID.

The backend creates a short-lived OAuth attempt bound to the initiating staff session and connection generation. It stores a hash of the state and an encrypted PKCE verifier. The callback consumes the state once and stages an encrypted refresh credential. The initiating administrator returns to StaffPlatform, confirms the connection, and selects a location discovered through that credential. A verified location is required for review access. Reconnection requires selecting the location again. Staff review identifiers are derived from review ID hashes for the active page.

Flyway V40 creates the connection, authorization attempts and legacy website selection tables. One authorized staff operation reads one Google review page. The server keeps no completed review page or provider aggregate. StaffPlatform displays only the active page and clears it on expiry, navigation or pause. Location labels remain subject to provider headers and their existing local ceiling. The connection keeps the owner-selected routing resource, operational request timestamps, application settings and encrypted refresh credential. Only housekeeping is scheduled. It deletes expired authorization attempts and legacy publication identifiers and clears previously persisted Google aggregate and display metadata.

Open **Reviews**, then tap **Load reviews** or **Next page**. StaffPlatform supports Google's recent update and rating orders. Search and star filters operate on the current page. After expiry, load the first page again. The backend has no hourly or startup review retrieval. See the [Phase 1B report](../docs/restaurant/google-reviews-phase-1b.md) for request limits, retention and rollout guidance.

## Google Cloud and owner setup

1. Use an authorized Google Cloud project. Apply for Business Profile API basic access using the project number and a Google account listed as owner or manager. Google requires a verified, active profile and a representative business website. [Google prerequisites and application](https://developers.google.com/my-business/content/prereqs)
2. Once approved, enable My Business Account Management API, My Business Business Information API, and Google My Business API for reviews. Confirm the quota in Google Cloud. [Google API setup](https://developers.google.com/my-business/content/basic-setup) [Google quota limits](https://developers.google.com/my-business/content/limits)
3. Configure Google Auth Platform branding, audience, and data access for `https://www.googleapis.com/auth/business.manage`. Configure test users when using a test audience and complete any verification indicated by the console before production use. Create a **Web application** OAuth client. Register the exact HTTPS redirect URI that the backend will use, for example `https://staging.example.com/api/integrations/google/callback`. [Business Profile OAuth](https://developers.google.com/my-business/content/implement-oauth) [Web-server OAuth](https://developers.google.com/identity/protocols/oauth2/web-server)
4. Provide these values through the backend's normal deployment secrets and configuration.

   | Setting | Value |
   | --- | --- |
   | `GOOGLE_BUSINESS_CLIENT_ID` | OAuth web client ID |
   | `GOOGLE_BUSINESS_CLIENT_SECRET` | OAuth web client secret |
   | `GOOGLE_BUSINESS_REDIRECT_URI` | Exact registered HTTPS callback |
   | `NAKORN_CREDENTIAL_MASTER_KEY` | Existing base64-encoded AES-256 credential key |
   | `GOOGLE_REVIEWS_PUBLIC_USE_APPROVED` | Keep `false`. Phase 1B closes publication regardless of this value. |
   | `GOOGLE_REVIEWS_ENABLED` | Defaults to `true`. Set to `false` to disable the admin integration and review retrieval |

   Keep the key stable across restarts and use different keys in test and production. Configure any proxy or tracing infrastructure to omit callback query strings. Those query strings carry ephemeral credentials and state.
5. In StaffPlatform, open **Settings → Google Reviews**. Start authorization, accept consent in the browser, return to StaffPlatform, confirm the connection, and choose the verified Nakorn Thai location. Open the Reviews tab and load the first page when needed.

Google restricts use of Business Profile API data to permitted Business Profile purposes and limits storage, reuse, and manipulation of that content. Obtain written confirmation for the proposed curated, unauthenticated website feed, including attribution and review display conditions. Ordinary API access approval enables staff management and is a separate prerequisite. Featuring and preview content are unavailable in Phase 1B. [Business Profile API policies](https://developers.google.com/my-business/content/policies)

## Connection diagnostics

The administrator status route returns `configured` and a `configurationStatus` code.
The code distinguishes disabled integration, missing OAuth values, malformed client
settings, an invalid redirect URI, and unavailable credential encryption. Readiness
checks the local settings. Google validates the client, registered redirect URI,
scope and API access during consent and provider calls.

Confirm the Android build points to the intended backend. On a backend with the
reviews implementation and its migration, an unauthenticated request to
`/api/public/google-reviews` returns HTTP 200, including when publication is disabled.
An HTTP 401 on this public route suggests a routing or deployment mismatch.
The staff status route requires an administrator bearer token.

## HTTP endpoints

All staff writes use the existing CSRF token at `GET /api/staff/restaurant/csrf`. Staff routes require ADMIN. The Google callback uses one-time state validation and the public feed requires no staff credentials.

| Method | Path |
| --- | --- |
| GET | `/api/staff/restaurant/integrations/google/status` |
| POST | `/api/staff/restaurant/integrations/google/connect` |
| GET | `/api/integrations/google/callback` |
| POST | `/api/staff/restaurant/integrations/google/complete` |
| GET | `/api/staff/restaurant/integrations/google/locations` |
| PUT | `/api/staff/restaurant/integrations/google/location` |
| POST | `/api/staff/restaurant/integrations/google/disconnect` |
| POST | `/api/staff/restaurant/google-reviews/page` |
| PATCH | `/api/staff/restaurant/google-reviews/{id}/publication` |
| GET, PUT | `/api/staff/restaurant/google-reviews/display-settings` |
| GET | `/api/staff/restaurant/google-reviews/preview` |
| GET, POST | Legacy list and sync routes return HTTP 410. |
| GET | `/api/public/google-reviews` |

The page endpoint accepts `{"order":"RECENT"}` or the same order with the `cursor` from a prior page. Supported orders are `RECENT`, `HIGHEST`, and `LOWEST`. Each response includes up to 25 reviews, provider aggregates when available, an optional encrypted `nextCursor`, a connection generation and a display interval. Responses are marked `Cache-Control: no-store`. Use the updated StaffPlatform APK with this API. Publication mutations return HTTP 403, and preview returns an empty feed. Display settings accept `{"enabled":false,"maximum":6,"ordering":"NEWEST_SELECTED"}`. Count and ordering are inactive preferences. Requests to enable publication return HTTP 403.

The public endpoint sends `Cache-Control: no-store` and always returns the disabled response:

```json
{"enabled":false,"curated":true,"reviews":[]}
```

## Local verification

Run `mvn verify` with the repository's disposable PostgreSQL test bindings to exercise Flyway, staff access, OAuth staging, expiry, explicit pagination, and the closed public response. Google HTTP responses are controlled test doubles. Verify live consent and approved location access in staging with an authorized owner before any rollout.
