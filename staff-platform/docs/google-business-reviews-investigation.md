# Google Business Reviews architecture

StaffPlatform uses the existing ADMIN-validated session manager, bearer transport, and restaurant CSRF endpoint. The Java/XML screen follows the Fragment, ViewModel and LiveData pattern. The existing navigation tree exposes it under Settings → Google Reviews. The existing Restaurant Settings and Restaurant Menu destinations retain their original placement and behavior.

The Nakorn Thai Spring Boot backend models one restaurant. Its staff review routes inherit ADMIN authorization under `/api/staff/restaurant/**`. The backend owns OAuth, including short-lived state, PKCE, session binding, browser callback, encrypted refresh credentials and revocation. It discovers the owner’s accessible locations through Business Profile APIs and obtains reviews for the selected verified location. V40 adds connection metadata, publication decisions and website preferences.

The Android Reviews tab uses paginated backend search, filtering and sorting, with a responsive detail pane or dialog. Publication uses the stable review key and preserves the previous value on failure. Google Connection shows actual authorization and synchronization states. Website Display uses the saved choices and the backend preview. The public endpoint returns a curated selection when publication is enabled and the provider use is approved.

Google limits storage and use of Business Profile content. The backend keeps review content in a bounded in-memory snapshot and stores selection metadata separately. Live Google authorization and permission for the proposed public curated feed require external verification. [Business Profile API policies](https://developers.google.com/my-business/content/policies) [Google API prerequisites](https://developers.google.com/my-business/content/prereqs) [Reviews API reference](https://developers.google.com/my-business/reference/rest/v4/accounts.locations.reviews/list)

See the backend's `GOOGLE_REVIEWS.md` for Google Cloud configuration, the staff and public API contracts, and staging verification.
