# Historical proposal: role-free self-service timekeeping

**Out of scope and not required for the ADMIN timekeeping phase.** This document records a prior investigation; this phase does not implement or require these backend changes.

The current schema and API do not authorize role-free accounts or employee-initiated clock operations. Do not reuse ADMIN clock endpoints or send a client-selected employee ID as proof of identity.

Proposed backward-compatible backend work, subject to security review:

1. Add an explicit, narrowly scoped timekeeping-only capability to the identity model and migration; retain existing ADMIN/FOH/BOH semantics, enabled/version checks, session revocation, current accounts, and account administration. A capability separate from operational role allows no operational role without treating missing/unknown roles as privileged. Update identity DTO validation, token/authority mapping, bootstrap and refresh/revocation consistently.
2. Authorize `GET /api/staff/timekeeping/me` and CSRF for that capability. Keep staff lists, other employees' records, admin endpoints and operational routes unavailable.
3. Add CSRF-protected `POST /api/staff/timekeeping/me/clock-in` and `/me/clock-out` with no staff ID in the request. Resolve the enabled user from the authenticated principal; use server timestamps, existing employee lock, exclusion constraints, unique-open constraint and append-only audit, with the employee as actor. Return the authoritative Entry. Explicitly define 401, 403 and 409 semantics and use no automatic retry; alternatively specify an idempotency contract with unique keys and replay guarantees.
4. Provide a reliable current-open-shift read independent of a paginated history, scoped to the principal, and ideally a server-time value for displaying elapsed time without trusting the device wall clock.
5. Test role-free login/refresh/revocation and disabled users, forbidden ADMIN/FOH/BOH routes, forged or cross-user IDs, CSRF, duplicate and concurrent clock operations, open shift uniqueness, audit immutability, network uncertainty, DST and overnight behavior. Retain existing integration tests and prohibit privilege escalation.

No backend, schema, account or production data was modified.
