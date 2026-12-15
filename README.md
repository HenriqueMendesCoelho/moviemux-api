# MovieMux - API

## Introduction

This is a personal project aimed at creating a comprehensive movie rating portal. Whether you're a movie buff or simply
looking for a way to discover new films.

Inspired by IMDB and TMDB.

## Technologies

```
Java 25, Spring Boot, JPA, Spring Security, Lombok, Spring Validation, Actuator
```

### Link

[MovieMux Frontend](https://github.com/HenriqueMendesCoelho/moviemux)

This product uses the TMDB API but is not endorsed or certified by TMDB.

## Verification

Java 25 and Maven are required. No external API credentials are needed.

- Fast unit, serialization, HTTP/security and architecture tests: `./mvnw test`.
- Full suite: `./mvnw clean verify`, then `python3 scripts/check-test-reports.py`.
- Full verification requires a disposable PostgreSQL database, never production.
  Set `TEST_DATABASE_URL`, `TEST_DATABASE_USER` and `TEST_DATABASE_PASSWORD`.
  The default test URL deliberately points to a closed loopback port.
- External HTTP contracts use local stubs. Email, Discord and scheduled jobs are
  disabled by default in the test profile. Tests must not use real user data or credentials.
- Unit reports: `target/surefire-reports`; integration reports:
  `target/failsafe-reports`; coverage: `target/site/jacoco` and
  `target/site/jacoco-it`. A skipped build is not test verification.

The CI verification job runs against PostgreSQL 14 with synthetic data. This is
not evidence of compatibility with an uninspected production schema or of a
successful deployment. Container packaging does not replace the verification job.

Coverage gates are measured separately by module and layer. The initial unit
ratchet is in `scripts/coverage-ratchet.json`; untested layers remain visible in
reports and are not excluded from coverage. Run `python3 scripts/check-coverage.py`
after tests. Combined unit/integration coverage is in `target/site/jacoco-all`.

Selective mutation testing: `./mvnw -Pmutation test org.pitest:pitest-maven:mutationCoverage`.
It currently protects wishlist-creation decisions; the 100% gate applies only to
that small selection, not to the whole application. Reports are in
`target/pit-reports`. CI also tests its collection and coverage gates with
`python3 scripts/test_quality_gates.py`.

## Backend boundaries

Each business module owns its domain models, commands, persistence ports and
single-operation use cases under `domain`. HTTP DTOs and mappers stay in
`adapter/controller`; Spring Data repositories, JPA entities and persistence
mapping stay in `adapter/repository`. `application/spring` contains technical
wiring, scheduled jobs and cache decorators. Cross-module composition is kept
outside the business kernels and uses declared domain contracts, rather than
another module's entities, controllers or repository implementations.

User, movie and wishlist persistence models are detached from their domain
models. Cross-module ownership uses IDs and public identity projections. The
architecture tests check both core dependencies and the complete module graph,
including adapters and entities, without a temporary dependency allowlist.

Multi-write operations use local database transactions. Email and socket
notifications are dispatched after a successful commit. Mail delivery runs on a
bounded asynchronous executor; a saturated queue or transport failure is recorded
without retrying or undoing the committed operation. There is no durable outbox,
and pending mail can be lost when the process stops. Socket delivery remains
synchronous after commit. Password-reset state is saved before its email is
queued; a successful reset by key also queues a password-updated notification.
Discord remains a synchronous external effect and cannot be rolled back by a
database transaction.

Copy `.env.example` to configure development with your own values. Mail uses the
separate `MOVIEMUX_MAIL_URL` provider at `/api/mail/send`, with template identifiers
and metadata rather than the KIT bearer token. KIT, mail, Discord and socket use
independently configured synchronous HTTP clients; tests verify their contracts
against local stubs. Never commit real environment files or credentials.

## Database migrations

Flyway runs during application startup before Hibernate schema validation.
Hibernate does not update the schema, and automatic Flyway baselining is disabled.
An existing database without migration history must not be adopted implicitly.
Inspect and compare its actual schema, including objects not represented by JPA,
before choosing an explicit baseline and rollout procedure.

V1 preserves the historical Hibernate DDL. Three cross-module foreign keys are
owned by SQL migrations rather than JPA associations. The V1 migration tests compare
the complete materialized PostgreSQL catalog against an immutable historical DDL
fixture, including all 13 tables and 12 foreign keys. Subsequent migration tests
separately verify that the historical tables and data are preserved. Hibernate validation and
Flyway checksums alone do not detect every missing constraint. Keep the historical
fixture and V1 immutable; make subsequent schema changes in new migrations.

The local suite covers fresh databases, synthetic legacy adoption, migration
failures, schema drift and concurrent migration startup. It is not a substitute
for inspecting the deployment database, checking PostgreSQL compatibility,
rehearsing restoration, or reviewing application-version compatibility and locks.
No test command should use production connection details.

### Required deployment database role

The application runtime database login **must be named `moviemux_runtime`** in
deployments. V23 and V24 (among later migrations) refer to this exact PostgreSQL role when granting
`SELECT`, `INSERT`, `UPDATE`, and `DELETE` on their new tables. Provision the
role before running Flyway, with LOGIN and securely managed credentials, but
without superuser, role/database creation, replication, bypass-RLS, ownership,
or membership in the migration operator role. Retain the previously reviewed
runtime DML and schema USAGE privileges for existing tables.

Use `DB_USER=moviemux_runtime` and the runtime password for the application
datasource. Configure the independently authorized migration operator through
`SPRING_FLYWAY_USER`, `SPRING_FLYWAY_PASSWORD` and, if needed,
`SPRING_FLYWAY_URL` for the same reviewed database and schema. Do not use the
migration operator (including postgres) as the runtime datasource identity.

If `moviemux_runtime` is absent, each migration emits an explicit NOTICE and
does not create the role or grant privileges to PUBLIC. This accommodates a
standalone disposable test database, not a supported deployment configuration;
provisioning the role after the migrations have run does not replay those grants.
A failed GRANT when the role exists is not suppressed. In a deployment, verify
the role and its effective privileges before startup. V24's rating insert
trigger also requires DELETE on the recovery table even when creating an
ordinary live rating. Do not compensate for missing privileges by switching
the runtime to the Flyway operator or by granting ALL.

## Test maintenance

Use synthetic fixtures, a fixed clock where time matters, and loopback HTTP stubs.
The default test profile disables external effects and jobs. Tests that explicitly
exercise startup scheduling must still isolate the database and stub integrations.
Real HTTP workflow tests exercise authentication and database-backed operations;
legacy defects documented by characterization tests are not endorsements of those
behaviors or evidence that they are safe to release.

A failing or flaky required test blocks verification. Investigate and fix its
cause instead of hiding it with automatic retries, broad exclusions, disabled
tests or reduced coverage thresholds. PostgreSQL concurrency tests should control
interleavings with bounded synchronization rather than timing assumptions. Keep
unit, integration, coverage and selective mutation results distinct when reviewing
changes; a green packaging build or a global percentage cannot replace a missing
security or rollback scenario.

### Wishlist mutation safety

Wishlist writes require the owner's UUID value; making a list shareable does not
allow other users to edit it. An update must address the same list in its URL and
body, and nested membership identities are derived from that authorized list.
Updates still replace the requested collection and preserve its submitted order.

Creation serializes the ten-list quota per owner with a transaction-scoped
PostgreSQL advisory lock. Add/update operations lock the wishlist row before
reading and validating the resulting maximum of 100 items. These locks require
an existing transaction and remain held until commit or rollback. They protect
concurrent operations through this application, not direct SQL writes or older
application versions that do not follow the same locking protocol. No schema
migration or change to historical V1 is required for this correction.

## Movie collection API

All paths below are relative to the configured API context (by default
`/api/monolith`). The canonical authenticated namespace is `/movies/collections`.
The existing `/rankings` family remains a direct compatibility alias for the
same methods and suffixes, including writes. Anonymous reads use
`/public/movies/collections/{rankingId}` and its `/entries` child; the former
`/public/rankings` family remains an exact GET-only alias. The private inbox
`/movies/collections/invitations/incoming` also retains its former
`/ranking-invitations/incoming` path. The account-level
`/user/ranking-invitation-address` and its `/rotate` child stay unchanged.

Aliases call the same handlers with no redirects or method changes. Request
fields, responses, permission checks, no-store policy and effects are the same
in both families. None of these aliases change the legacy movie catalog or
introduce a TV collections route.

## Ranking access

`GET /movies/collections/{rankingId}/access` (under the configured API context path) returns
only `ranking_id` and the authenticated caller's current local `capabilities`.
Active membership with read access is required, including for public rankings;
this endpoint is not the anonymous public ranking view. Active owners receive
all local capabilities. Global administrator roles do not bypass membership.
Missing and inaccessible rankings both return `404` with
`{"code":"ranking.not_found"}`. Success and scope-denial responses use `no-store`.
The server reads membership and grants together for each request, rather than
trusting token role claims, request headers or previously cached grants.

`GET /movies/collections/access` lists only the caller's currently accessible rankings,
with the same minimal item projection. It accepts an exclusive UUID `after`
cursor and `limit` from 1 to 100 (default 20). The response contains `items`
and `next_cursor` (explicitly null at the end), never a global total.
Pagination filters access before applying the limit, uses UUID ascending order,
and rechecks current access on every request. Invalid page parameters return
`400` with `{"code":"ranking.invalid_page"}`; responses are not cacheable.
These limits bound requests; they are not ranking creation quotas.

V2 adds ranking authorization tables without copying or modifying the historical
movie collection. Owner membership is checked at transaction commit, and scoped
grants require the corresponding membership. Existing-user references are
restrictive, not cascading history deletions. This slice exposes no ranking
creation, ownership transfer or archive API.


`DELETE /movies/collections/{rankingId}/membership/self` deactivates only the caller's
existing non-owner membership. It does not require READ and returns idempotent
`204` for an already inactive membership. Missing ranking/membership returns
generic `404 ranking.not_found`; the current owner receives
`409 ranking.owner_exit_requires_destination` without any change.
The transaction locks ranking then membership and preserves grants and historical
ratings. Departure starts no recovery TTL and publishes no external event.
Current access endpoints observe committed departure with the same token.
This does not implement account deletion, owner exit or realtime session cutover.


`PUT /movies/collections/{rankingId}/members/{memberId}/capabilities` replaces an active
non-owner member's grants as one transaction. Only the current active owner may
perform it; MANAGE_MEMBERS and instance administrator roles are not delegated
authority for this endpoint. Body: `{"capabilities":["READ","RATE_OWN"]}`.
An empty set revokes all grants. Known duplicates normalize to a set; missing,
null, non-string, unknown or more than 100 input values return
`400 ranking.invalid_capabilities` without mutation.
Successful replacement returns `204`. Unauthorized/missing/inactive contexts
return generic `404 ranking.not_found`; editing the owner's own grants returns
`409 ranking.owner_capabilities_immutable`. Responses use no-store.
Ranking/member locks revalidate ownership and active state. Insert failure rolls
back the entire replacement. Global roles, membership status, historical ratings
and XP are unchanged; no outbound event or newly delegated authority is created.

For the collection owner UI, `GET /movies/collections/{rankingId}/members`
lists current active non-owner members with `membership_id`, nullable
`display_name` and the full local capability set. Use `limit` (default 20,
maximum 50) and an optional exclusive membership UUID `after`. The matching
`/rankings` alias uses the same private, no-store handler. V16 assigns an
independent random handle to each membership, not a global account or rating
author identifier. Only an actual current owner of a live collection can read
the roster; a delegate or instance admin has no override.

Use `PUT /movies/collections/{rankingId}/members/by-membership/{membershipId}/capabilities`
to explicitly replace that member's capability set with the same body and
empty 204 result. The `/rankings` alias works identically, and the original
raw account UUID PUT above remains unchanged. The new handler resolves the
handle in the scoped transaction and repeats authorization after acquiring the
ranking lock. It never reveals email, login state, or historical ratings.

Ranking persistence/transaction failures return only `500 ranking.operation_failed`
with no-store, without exposing SQL or exception details. This error boundary is
scoped to ranking controllers and does not change unrelated legacy APIs.

V3 adds nullable internal `ranking.archived_at` without rewriting existing data.
Once set, its timestamp cannot be cleared or changed. Archived access projections
return only READ to callers who already qualify; grant changes are rejected with
`409 ranking.archived_read_only`. This is an internal foundation: there is no
standalone archive endpoint, account-deletion workflow or reopen operation.
Voluntary self-departure retains its existing behavior; complete lifecycle
activation and legacy data cutover are not provided by this increment.

Administrative account deletion (both supported DELETE and POST routes) returns
`409 account.deletion_requires_history_migration` with no-store when the account
has legacy ratings or any ranking/membership link, including inactive membership.
The user row is locked before reference checks; protected accounts, credentials,
ratings and wishlists remain unchanged. Accounts without these references retain
the legacy deletion behavior. This guard does not implement recoverable account
deletion, pseudonymization, or legacy ranking assignment.

V4 adds an empty contextual author-identity foundation. Allocation requires an
existing READ_COMMITTED transaction and contextual membership, participates in
outer rollback, and resolves bounded UUID collisions without sharing codes
between rankings. It does not assign legacy ratings or unlink accounts.
The detached-author projection contains only `kind: DELETED` and an opaque code;
it rejects a still-linked account. Clients localize the semantic label without
changing the code. No identity endpoint or account lifecycle is exposed.

### Legacy ranking rehearsal (not a rollout command)

See the [operator preparation checklist](docs/legacy-collections-cutover-checklist.md)
for input review, snapshot protection and independent release gates.

V5 expands the separate `REMOVE_OWN_ENTRY` capability without broadening existing
`REMOVE_ENTRY` grants. V6 adds empty contextual movie entries, rounds and ratings;
V7 adds empty migration bookkeeping. Flyway never runs the backfill.

`OfflineLegacyRankingMigration` is an explicitly constructed, non-Spring offline
operator primitive, not an HTTP endpoint or automatic startup job. Its caller
must provide a reviewed DataSource/schema, an explicit owner UUID, a new ranking
UUID and a technical source-row bound (maximum 100,000). Preview returns a
fingerprinted plan; apply requires maintenance acknowledgement and rechecks the
plan after bounded database locks. Stop readers as well as writers: committing
memberships makes the ranking visible to existing access endpoints.

The approved initial cohort is every account present at the snapshot, in one
private invitation-only ranking. Members receive READ, RATE_OWN, ADD_ENTRY and
REMOVE_OWN_ENTRY; global ADM does not grant local powers. Only the chosen owner
has broad removal/invite authority initially. Later registrations are never
silently enrolled. A successful replay is read-only and requires unchanged
source and destination; changed data requires a new operational plan, not an
upsert over history. No communications, XP or application creation effects run.

The rehearsal preserves nullable/out-of-scale legacy ratings, nullable reveal
state, absent creators and original timestamps. It does not define how future
APIs interpret these exceptional states. Existing movie, wishlist and Discord
rows remain untouched. There is no consumer cutover, account deletion/recovery
flow, production authorization or guarantee of lossless rollback after new
contextual writes. Tests use only synthetic disposable PostgreSQL schemas.

V17 installs a durable instance-specific legacy-board interlock in `LEGACY`
mode. Installing or starting the app does not fence traffic or copy history.
The existing offline Java primitive also accepts the verified runtime database
login inventory. A separately authorized operator uses `fence(ownerId, rankingId,
maintenanceAcknowledged)`, then the final `preview` and `apply` of that exact
plan. V17 `apply` revalidates the reservation, privileges and fingerprint before
copying the initial private collection. The copied data, mapping, audited ledger
and transition to `ACTIVE` commit atomically. Failed apply remains `FENCED`; it
does not reopen the old board. Prior-version operator fixtures still use an
explicit pre-V17 target, and an unreviewed preexisting ledger is not adopted.

In either `FENCED` or `ACTIVE`, authenticated old board endpoints return
`410 movie.legacy_board_retired` without serving frozen history or dispatching
old actions. An unavailable authority fails closed with
`503 movie.legacy_board_unavailable`; both are no-store. The independent genre
reference, wishlist and Collection aliases are not retired by prefix. Database
protection is additional to draining old pods, direct writers and queued
effects. Runtime logins must not be owners or have credentials that can change
phase or bypass guards; check the operator checklist before planning rollout.

For old links, `GET /movies/collections/legacy-film-links/{legacyMovieId}` (or
its `/rankings` alias) is an authenticated, pure lookup only in `ACTIVE` mode.
It returns the exact current allowed `{ranking_id,entry_id}` or the same generic
404, with no-store and no scores, reveal, fallback or automatic navigation.

### Contextual catalog browsing and existing-catalog inclusion

Authenticated readers can use `GET /movies/collections/{rankingId}/entries?after={entryId}&limit=20`
and `GET /movies/collections/{rankingId}/entries/{entryId}/rounds?afterNumber={number}&limit=20`.
Both filter authorization before keyset pagination in the same SQL snapshot,
return `items` plus explicit nullable `next_cursor`, and use `Cache-Control: no-store`.
Entry metadata has no ratings, authors, vote counts or aggregates. Round listing
preserves nullable `revealed` as raw historical state and does not reveal votes or
advance any timer. Invalid pages return400, inaccessible/missing scope404, and
persistence failures generic500. No public/anonymous route is enabled.

First use `POST /movies/collections/{rankingId}/entries/catalog/search`
(or the exact `/rankings` alias) with `{query,page,language}` to search the
instance's canonical catalog, including manual entries. It returns up to 20
`{movie_id,title,release_date,poster_path,already_added,entry_id,tmdb_id}`
rows and `page,has_more`, no-store, after a current scoped ADD_ENTRY or
ownership check. Nullable `tmdb_id` is the exact canonical provider ID when
positive and at most 9,007,199,254,740,991; local-only or invalid historical
IDs return explicit null. Consumers may deduplicate displayed internal and
TMDB search results by this ID, never by title. It uses literal matching and
localized title fallback, without a provider call, visibility data or any
mutation. TMDB search remains a separate read-only provider endpoint that a
client may compose into one search experience; neither search imports
automatically. Manual administration is separate from adding to a Collection.

`POST /movies/collections/{rankingId}/entries/catalog` accepts an authoritative
`movie_id` referring to an existing global catalog record and optional contextual
`entry_description`. Current ADD_ENTRY or
ownership is revalidated under locks; global ADM is not an override. A new entry
gets a separate first round with hidden votes and its own creation time. Response
is `{entry_id}` with201 for creation or200 for an existing entry. Retry does not
open another round, change creator, reveal votes or refresh metadata. Archived
rankings reject the write. The transaction creates no global movie, notifications
or XP; rollback also removes any newly allocated contextual author identity.

Optional contextual entry description (V25): both existing-catalog and TMDB
addition accept nullable `entry_description` (up to 500 Unicode code points,
blank becomes null) alongside their authoritative ID. Only first creation
stores it; retry, re-add and recovery preserve the original note. It is separate
from the canonical movie synopsis and any round description. Authenticated
collection detail includes `entry_description` and
`can_edit_entry_description`. To edit explicitly, use
`PUT /movies/collections/{rankingId}/entries/{entryId}/description` with
`{"entry_description":"Cinema"}` or null to clear. The current owner, or the
original active contributor with READ and ADD_ENTRY, may edit an active entry
in a nonarchived collection. The same permissions are rechecked under locks;
public projections do not expose the note.

This is **not full TMDB import**. Creating new catalog rows is blocked from this
flow because legacy list/detail/statistics still treat `movie` as a global
ranking. Full import and legacy writer compatibility need coordinated isolation.
Existing contextual FKs also protect catalog records against legacy deletion;
production activation must account for that rather than deleting history.
Missing provider metadata remains absent, not invented localized text. Future UI
fallbacks should be translated and may use original/English title candidates;
legacy required columns and consumers are unchanged until a compatible path is
verified. No fallback is persisted or new catalog insert enabled by these routes.

### Contextual own-rating writes

Authenticated clients can create (`POST`, 201) or explicitly edit (`PATCH`, 200)
`/movies/collections/{rankingId}/rounds/{roundId}/rating/me` with `{"score": 0}` through
`{"score": 10}`. The score must be a JSON integer: null, omission, decimal,
string, boolean and out-of-range values are rejected, not silently coerced.
The response contains only `round_id` and the authenticated author's `score`.
Creation of an existing rating returns 409 (`ranking.rating_exists`), without
turning retries into edits. Editing a missing rating returns the same generic
404 as an inaccessible context. Both responses and errors are `no-store`.

Membership and `RATE_OWN` (or ownership) are revalidated after the ranking lock.
A global administrator has no implicit participation privilege. Archived
rankings reject writes. A new member may rate an older round; rating a round
never changes its revelation state or starts a new window. Identical edits
preserve `updated_at`; actual edits preserve `created_at`. Concurrent edits are
serialized, with the last authorized write winning; this API does not claim
optimistic conflict detection. Historical null/out-of-range scores remain
untouched unless their own author explicitly edits that exact contextual rating.

These commands do not emit global notifications, websocket events or XP, and do
not call legacy movie-note usecases. They do not implement rating deletion or
restoration. Before activating a future soft-delete lifecycle, its state must be
checked by these commands as well as by contextual reads and catalog inclusion.

### Recoverable ranking-entry removal

Entries have a contextual, recoverable 24-hour lifecycle. `GET
/movies/collections/{rankingId}/entries/{entryId}/removal-preview` returns `entry_id`,
`version`, nullable `removed_at`, `expires_at`, `removal_token`, the localized-UI
warning key `ranking.entry_removal_permanent_after_retention`, and
`recovery_seconds: 86400`. It does not expose rating counts or aggregates.
`DELETE /movies/collections/{rankingId}/entries/{entryId}` requires
`{"expected_version": 0, "confirm": true}` and returns the new state. The
version comes from the preview, not a hardcoded client default. An outdated
version conflicts instead of extending the window or deleting a restored entry.
`POST /movies/collections/{rankingId}/entries/{entryId}/restore` requires the current
`removal_token`. A stale token conflicts, including after successful restoration.
All responses are no-store. The frontend must show the recovery deadline and
permanent-loss warning before confirmation, in the selected interface language.

Active owners or members with `REMOVE_ENTRY` can remove/restore any entry;
`REMOVE_OWN_ENTRY` permits only their own persisted inclusions. READ is not an
additional requirement. Re-including the same catalog movie with `ADD_ENTRY` before the deadline returns an explicit recovery receipt. Only a confirmed current token restores existing history; cancellation changes nothing.
Archived rankings reject user mutations. Removed entries are absent from active
entry/round reads and cannot receive ratings. At or after the database deadline, explicit recovery is rejected. A deliberate new inclusion atomically expires just that old contextual record and creates fresh history after cutover.

Expiration remains internal, with a scoped V48 operation for deliberate re-inclusion and an optional bounded cleanup scheduler. Set `MOVIEMUX_COLLECTION_ENTRY_EXPIRY_ENABLED=true` only after backup and verifying the runtime role; the scheduler is off by default. It removes only expired contextual
ratings/rounds/entries, never the global movie or other rankings. Legacy mapping
receipts retain original IDs and a terminal purge marker; their live references
are closed transactionally, and offline migration replay is blocked thereafter.
Previously requested removals continue to expire even if their ranking is later archived; active archived history is not purged. The optional scheduler also requires ACTIVE cutover. Deleting accounts,
individual ratings or ex-member ratings is not covered by this entry lifecycle.

`GET /movies/collections/{rankingId}/rounds/{roundId}/rating/me` reads only the current
member's own rating, requiring active READ membership or ownership. It returns
`round_id` and `score`, including explicit null or historical out-of-range values
without normalization. Hidden rounds and archived rankings remain readable to
the authorized author; removed entries, missing own ratings and inaccessible
contexts share the same generic 404. This read neither reveals others' votes nor
updates timestamps, creates author identities or changes revelation.

`GET /movies/collections/{rankingId}/entries/{entryId}/ratings/aggregate` is an authenticated,
read-only projection for active `READ` members or the active owner. It returns only
`entry_id`, exact integer `total`, integer `votes`, and `partial`. The total and
count include numeric scores from rounds whose persisted `revealed` flag is
explicitly true. Historical null scores are not numeric votes and do not become
zero; historical out-of-range scores remain unchanged and contribute their exact
value. The ratio `total / votes` is the weighted overall mean, not a mean of round
means. With zero votes, no mean exists; the response does not invent a zero mean
or select display precision. Clients must preserve integer precision.

`partial` means at least one round is not explicitly revealed, even if it has no
votes. No hidden vote values, participation counts, authors, or timestamps appear
in this projection. Changing hidden votes does not change its response. This read
never advances revelation or changes its timer. Archived history remains readable
under current authorization; removed entries, missing entries, and inaccessible
rankings return the same generic 404. Authorization and aggregation share one SQL
snapshot and responses use `Cache-Control: no-store`. Public/anonymous projections,
ranking-wide ordering, and event delivery are not introduced by this endpoint.

### Account-wide progression foundation

XP progression belongs to the account within this installation, not to a ranking
membership. Authorized awards from different rankings feed the same account's
balance. `OwnAccountProgressProjection` projects a trusted local balance only for
its expected account and requires an explicitly supplied `ProgressionPolicy`.
Its `LevelProgress` output has no ranking IDs, source events, award counts or
origin history; equal balances under the same policy yield equal progress.

This pure component is not an HTTP authorization boundary, storage reader or XP
awarder. It selects no production starting level, unit, curve, reward, cap,
retention or correction policy. There is no new endpoint, persistence or
historical backfill. Integration remains gated on those policies and current
account authorization. Progression never grants ranking permissions or changes
movie rating averages. No public visibility or cross-installation account link
is introduced by this foundation.

### Ranking directory and creation

Authenticated `GET /movies/collections?after=<ranking UUID>&limit=20` lists only rankings
where the actor is the active owner or a current active member with `READ`.
It returns `items` with `ranking_id`, `name`, `visibility`, `admission` and
`capabilities`, plus nullable `next_cursor`. Unnamed historical rankings return
an explicit null name; archived rankings are read-only. This no-store endpoint
does not replace `GET /movies/collections/access` or expose a public directory.

`POST /movies/collections` accepts only `name`, `visibility` (`PUBLIC` or `PRIVATE`) and
`admission` (`OPEN`, `APPROVAL` or `INVITATION`). It creates a ranking and
the authenticated owner's active membership atomically, returns the same summary
with HTTP 201, and does not perform invitations, public reads, XP or legacy edits.
Admission settings are stored independently of visibility; joining is not
introduced by this slice.

Collection creation requires an explicit positive
`ranking.creation.max-owned` per installation. No numerical default is selected.
Each owner uses one slot per owned collection, active or archived. Archiving
does not free a slot; exhausted owners receive `409 ranking.creation_limit_reached`.
An absent `ranking.creation.include-archived` or the old explicit `true` both
include archived collections. Stale explicit `false` or another invalid setting
makes only creation unavailable (`503 ranking.creation_unavailable`); the app
can still start. Future ownership operations must preserve this invariant before
activation. Offline legacy backfill remains separate and creates no artificial
historical names. Existing DTO field names and error codes are unchanged.

### Account-bound ranking invitations

A signed-in account can fetch its own nullable recipient code with
`GET /user/ranking-invitation-address`, and generate or replace it with
`POST /user/ranking-invitation-address/rotate`. A code is not a credential.
Share it only with someone who should be able to invite this account; there is no
account directory or general resolver.

`POST /movies/collections/{rankingId}/invitations` takes only `recipient_code`. A current
owner or member with `INVITE_MEMBER` may issue one live, single-use invitation
per eligible account in an active invitation-only ranking. It expires after
168 hours. Rotating a recipient code affects future issuance, not invitations
already linked to the account. The recipient must explicitly accept via
`POST /movies/collections/{rankingId}/invitations/{inviteId}/accept`; acceptance atomically
creates membership and `READ` / `RATE_OWN` grants. A current owner or the
still-authorized issuing member can revoke a pending invitation with
`DELETE /movies/collections/{rankingId}/invitations/{inviteId}`.

These are private no-store contracts. The invitation ID grants no access by
itself, and acceptance does not reactivate an inactive membership. No email,
Discord, or other external notification is sent. Rate limits and rollout verification are separate release requirements.

Provision different Base64-encoded 32-byte secrets for
`ranking.invitation.address.digest-key` and
`ranking.invitation.address.encryption-key` before enabling the flow. The database
stores an indexed HMAC digest and an account-bound encrypted envelope, never the
clear code. Unconfigured address reads/rotation and new issuance fail closed
with `503 ranking.invitation_address_unavailable`; acceptance/revocation of
already-issued invitations does not depend on these keys. Keep both secrets
stable across replicas/restarts. Changing key material after issuance requires a
separately planned operational rotation.

Signed-in recipients can list their own usable invitations with
`GET /movies/collections/invitations/incoming?after=<invite UUID>&limit=20`. Each item
contains only `invite_id`, `ranking_id`, nullable `ranking_name` and
`expires_at`, plus `next_cursor` at page level. The current issuer's
authorization and both accounts' eligibility are checked before pagination.
Once expired, revoked, consumed or unusable, the invitation stops contributing
a name or an item. Seeing an invitation never authorizes reading the ranking
before acceptance. Missing historical names remain null.

On an explicitly requested account deletion that already passes existing
protected-history guards, the same transaction removes the account's
invitation address and any invitation referencing it as issuer or recipient.
This only clears ephemeral invitation records; no notes, rankings, memberships,
or other accounts' unrelated invitations are changed. If deletion rolls back,
its invitation records are also restored. Account, rotation and invitation
operations serialize before artifact locks, so they cannot recreate references
to a deleted account.

### Explicit OPEN admission

For a known ranking identifier, an authenticated user may explicitly
`POST /movies/collections/{rankingId}/join` with no body or query. A live `OPEN` ranking
grants only `READ` and `RATE_OWN` to a new member, atomically. The flow works
for either visibility, is not a discovery endpoint, and does not read or expose
private content before membership. Success is empty `204`. An active member
retry in a live `OPEN` ranking never rewrites existing grants. Inactive
memberships are not reinstated.

Wrong admission, archived, unavailable and malformed identifiers return the
same private no-store `404 ranking.not_found`. Supplying a body or query
returns `400 ranking.invalid_join`; authentication still uses the existing
boundary. There is no automatic join on read, external message, invitation,
activity or XP. `APPROVAL` and `INVITATION` cannot be bypassed here.

The private contextual summary `GET /movies/collections/{rankingId}` adds
`can_share_open_link`. It is true only for the authenticated, active current
owner of a live OPEN collection. Full delegated capabilities do not substitute
for actual ownership. This proof does not appear in creation, directory or
public summaries. A copied link is only a reference to the neutral join page;
visiting it does not join or reveal private content.

### Reload-safe recovery for removed entries

Use `GET /movies/collections/{rankingId}/entries/recovery?limit=20` with an
optional exclusive `after` entry UUID (maximum page size 50). The matching
`/rankings` alias uses the same handler. It lists only currently recoverable
rows for a member with the actual restore right: owner, remove-any, or remove-own
for that entry's original contextual author. Rows include `entry_id`, nullable
`title`, UTC `removed_at` and `expires_at`, and the opaque decimal-string
`version`; no removal token, author, rounds or votes. A title is visible only
with current READ or ownership. At or after the 24-hour deadline, the row
does not appear in this read-only page.

After reload, explicitly `POST /movies/collections/{rankingId}/entries/{entryId}/restore-current`
with only `{"expected_version":"…"}` from this exact pending removal. Success
returns `entry_id` and the new string `version`. A concurrent restore or
re-removal makes the old version stale. Restore rechecks current authorization
and the exact deadline under lock, and preserves history. The original
`/restore` token endpoint and response remain unchanged. These routes are
private and no-store; archive stays read-only, with no purge or rollout.

### Collection visibility settings

Only the current enabled, active owner of a live collection can access
`GET /movies/collections/{rankingId}/settings/visibility` or change it with
`PUT /movies/collections/{rankingId}/settings/visibility`. GET has no body or query; PUT
accepts only `{"visibility":"PUBLIC"}` or `{"visibility":"PRIVATE"}`.
Success returns only the current `visibility`. Setting the same value again
makes no row write. Archived collections remain read-only.

Making a collection PUBLIC lets anonymous visitors with its exact link
view the collection and averages from already revealed rounds. It does not
publish a directory or change admission, membership, grants, invitations,
votes or history. Once a change to PRIVATE commits, subsequent anonymous
reads return the generic no-store 404. The change cannot retract content
already seen. No notifications, activity or XP follow this action.

### Anonymous disclosed ranking reads

A visitor with the exact ID of a currently live `PUBLIC` ranking may read
`GET /public/movies/collections/{rankingId}` (no query) and
`GET /public/movies/collections/{rankingId}/entries?after=<entry UUID>&limit=20`.
Only those two GET patterns are permitted in the ranking's public namespace.
There is no discovery, participation, membership fallback, or automatic reveal;
private authenticated ranking routes still check the member's rights.

Summary returns `ranking_id` and nullable `ranking_name`. The entries page
(max 50) returns `items`, nullable `next_cursor` and only `entry_id`, nullable
`title`, `total`, and `votes` per item. Title uses original, English,
Portuguese fallback. Rows are ordered by entry UUID, not by scores or activity.
Sums and counts include only non-null scores in disclosed rounds. Zero votes
provide no average; always label an average on this surface as revealed rounds,
with no signal of hidden rounds or participants. Do not cache public ranking
payloads at the CDN, SSR, PWA or browser.

Missing, malformed, archived and private rankings all return the same no-store
404. Malformed pagination or extras return the generic 400 only after live
PUBLIC scope is checked. Committed visibility changes are authoritative on
the next read. This slice exposes no note author, individual rating, owner,
grant, invite, image, URL, or internal catalog/provider identity.

### Read-only own rating copy preview

`POST /movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}/rating/me/copy-preview`
accepts exactly `{"source":{"ranking_id":"…","entry_id":"…","round_id":"…"}}`.
It evaluates the same canonical movie in two separate live rankings, with exact
entry/round IDs. The signed-in actor needs source READ and destination READ
plus RATE_OWN (active ownership also qualifies). The preview can read only the
actor's own source vote, never peer ratings, even when that source round is
unrevealed.

The no-store response has `status`, `source_score`, `preview_token` and
`expires_at`. Only `READY` includes score, opaque token and expiry.
`SOURCE_INELIGIBLE` and `DESTINATION_EXISTS` leave those fields null.
Missing/unavailable scopes and mismatched canonical films use the same
generic 404. Historical null/out-of-range sources are not copied, and even a
historical null destination record blocks copy. Preview changes nothing.

Set the dedicated `ranking.rating-copy.preview-key` to a Base64 encoding of a
32-byte key distinct from auth/invitation keys and explicitly set
`ranking.rating-copy.preview-ttl-seconds` between 1 and 3600 (e.g. 600 in
disposable QA). Without both settings the configured operation fails closed
after scope authorization.

`POST /movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}/rating/me/copy-apply`
(and the exact `/rankings` alias) accepts only `{"preview_token":"…"}`.
The original outcome and an authorized exact replay both return `201`
with `round_id` and `score`. Re-fetch your current note after confirmation:
later edits never change the sealed receipt or get overwritten by replay.
The command checks both live contexts again, locks the exact canonical film
scopes, and copies only the caller's still-compatible source score into an
empty destination. It never creates an entry, publishes legacy notifications,
or awards XP. When scoped collection realtime is explicitly enabled, only a
genuine new rating in a revealed destination can produce a generic post-commit
collection invalidation hint; hidden scoring and exact replays produce none.

Application is off unless `ranking.rating-copy.apply-enabled=true`, a
purpose-specific preview key/TTL are configured, and the independent receipt
sweeper is configured and healthy. Explicitly configure
`ranking.rating-copy.cleanup-batch-size` (1–100) and
`ranking.rating-copy.cleanup-interval-seconds` (1–3600); there are no defaults
and no dependency on the shared scheduling toggle. With Spring environment
configuration these properties can be supplied as
`RANKING_RATING_COPY_PREVIEW_KEY`, `RANKING_RATING_COPY_PREVIEW_TTL_SECONDS`,
`RANKING_RATING_COPY_APPLY_ENABLED`, `RANKING_RATING_COPY_CLEANUP_BATCH_SIZE`,
and `RANKING_RATING_COPY_CLEANUP_INTERVAL_SECONDS` (or configure the exact
dotted property names above). Never commit key material. V15 records only the bounded
operation ID, contextual destination and expiry. Logical expiry denies replay
immediately, even if physical cleanup is delayed. Monitor the
`moviemux.rating.copy.receipts` cleanup health, oldest-expired lag and bounded
expired count (capped at batch size + 1). Cleanup removes only receipt rows,
never scores. V33 explicitly grants the required pre-provisioned
`moviemux_runtime` role SELECT, INSERT, DELETE and column UPDATE(expires_at)
on the existing receipt table. The column-level UPDATE is necessary for
PostgreSQL row locks, not for modifying destination identity or receipt data.
Verify V33 has run and cleanup is healthy under the runtime login before
enabling copy application. No broad privileges or production activation
are part of this change.

### Previewing several own-rating pairs

`POST /movies/collections/{destinationRankingId}/ratings/me/copy-bulk-preview`
(and its exact `/rankings` alias) compares 1–50 explicit source and destination
entry/round pairs in one read-only snapshot; the JSON body is limited to 32 KiB.
Supply one `source_ranking_id` and `items` with exact `source_entry_id`,
`source_round_id`, `destination_entry_id`, and `destination_round_id` UUIDs.
The two collections must be different, live and currently authorized.

The private no-store response contains only `items` in input order:
`{index,status,source_score}`. Only `READY` contains the caller's eligible
0–10 score. `UNAVAILABLE` does not identify which relationship failed;
`DESTINATION_EXISTS` and `SOURCE_INELIGIBLE` also return a null score.
Duplicates are reported independently. This preview never needs the single-copy
key or worker, issues no token and changes no ratings. Applying selected pairs
requires the separate explicit atomic endpoint described below.

### Manual canonical movie creation

`GET /restricted/movies/catalog/manual` returns a bodyless 204 only for a
current global ADM. `POST` to the same route accepts a UUIDv4 `command_id`,
at least one localized/original title and optional known metadata (director,
description, civil release date, runtime or existing genre IDs). An exact
normalized retry returns the same `movie_id` (200 rather than 201); reusing
the command for changed metadata returns 409 instead. Both paths are no-store.
Neither local Collection ownership nor a stale token grants this permission.

V18 stores the immutable versioned command fingerprint only on a new
independent catalog row. The command does not attach the movie to a Collection,
write the legacy board or call TMDB, Discord or Socket.IO. The new item appears
in authorized catalog searches and can be attached later with the ordinary
scoped command. No metadata editing, fuzzy identity merge or old board alias
is part of this endpoint.

### Canonical movie catalog versus legacy board

The shared `movie` table retains canonical movie identity. V12 adds immutable
`legacy_eligible`: existing rows and old writers remain eligible by default;
an explicitly ineligible row cannot enter the old movie board, notes, genre or
stats projections, wishlist rated lookup or Discord history. Contextual ranking
entries may still reference it through authorized ranked reads. Identity
collisions do not auto-promote or overwrite a context-only movie. Offline
backfill uses only eligible rows and preserves the original fingerprint format.

This boundary does not activate contextual provider import. Upgrade all legacy
readers/replicas before introducing any context-only catalog row; an older
binary does not have this filter. Do not roll back to an unfiltered binary
while such rows remain present. Direct production catalog writes, backfill and
cutover require separate operational verification.

`POST /movies/collections/{rankingId}/entries/tmdb` is a private provider import, not a
legacy writer. The body is `tmdb_id` (positive JSON integer up to
9,007,199,254,740,991) plus optional contextual `entry_description`; success returns only `entry_id` (201 new entry; 200
existing or restored). Canonical matches are reused without refreshing metadata.
If absent, KIT is resolved outside write locks; ranking authority and deduplication
are rechecked in the write transaction. New movies are contextual-only, and
missing metadata may remain null. Existing legacy metadata requirements remain
checked by the database.

This operation is **disabled by default**, including the reuse path. Set
`ranking.catalog.tmdb-import-enabled=true` only after all readers, writers,
replicas and jobs are verified V12+ compatible and any old queues are drained.
Turning the toggle off does not change already imported catalog data or make
an older unfiltered binary safe. Neither import nor reuse emits legacy alerts,
affects other rankings' scores, or awards XP.

### Explicit repeated movie rounds

V14 adds a disabled-by-default setting for each collection; no historical
round, rating, reveal state or legacy fingerprint is rewritten. Only the
actual active owner of a live collection can read or set the policy with
`GET /movies/collections/{rankingId}/settings/rounds` and
`PUT /movies/collections/{rankingId}/settings/rounds`, respectively. The exact settings
body/response is `{"repeat_enabled":true}` (or false); non-owner grants do
not substitute for ownership.

While enabled, the owner may explicitly
`POST /movies/collections/{rankingId}/entries/{entryId}/rounds` with a unique
`command_id` UUID and optional `description` (max 240 Unicode code points
after trimming). A new round is independently hidden and numbered, with
its own creation time and no copied votes. Response is `201` with only
`round_id` and `round_number`. Exact retry with the same scoped command,
current owner and normalized reason returns `200` with the same identifiers,
even after switch-off, without adding another round. A used command from
a different owner or with a different canonical reason returns a generic
conflict. Import and import retries never append rounds.

Switch-off only prevents new explicit commands; it does not renumber, erase,
reset or reopen rounds. Archived or removed resources cannot be mutated.
No notifications, activity or XP are emitted. V14 is additive; migration
rehearsal and operational release remain separate from this implementation.

### Manual round disclosure (V26)

Current collection owners have inherent permission; active members with READ
may independently hold `REVEAL_OWN_ENTRY` (only films added by that account)
or `REVEAL_ENTRY` (any entry in that collection). Authorship or ADD_ENTRY
alone no longer implies permission. V26 grants OWN once to existing active
READ+ADD_ENTRY contributors, and both to existing members with all previous
capabilities. Future explicit capability replacement can revoke either;
global administrator status does not bypass collection scope.

`POST /movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}/reveal`
(alias /rankings) accepts an empty body and returns the authoritative
`{round_id,round_number,revealed:true}` no-store receipt. It is irreversible
and idempotent. Current authorization, scope, archive, and live entry are
rechecked under locks. Legacy unknown null remains unknown; no hidden vote
participation is disclosed. Contextual library rounds and latest_round
provide `can_reveal` as a private current hint only. Existing automatic
30-minute disclosure is unchanged.

### Default round disclosure on detail

Authenticated `GET /movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}`
returns only `round_id`, `round_number` and nullable `revealed`. This specific
detail action can reveal a currently readable, active round whose flag is
explicitly false once its contextual creation time is at least 30 minutes old.
Authorization and elapsed time are rechecked under database locks. List and
aggregate reads, malformed or forbidden requests, archived rankings and unknown
legacy flags never change disclosure. HEAD does not trigger the transition.
Use this detail only when requested; do not prefetch it in SSR, list scans or PWA
background paths.

Read-only `GET /movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}/ratings/aggregate`
returns `round_id`, `revealed`, `total` and `votes`. A hidden or unknown
round always has null `total` and `votes`, including for the vote's author.
Only a disclosed round includes the exact sum and count of its non-null scores;
zero is counted and a disclosed empty round returns zero for both. This route
does not reveal a round or change the pooled entry aggregate. A removed or
out-of-scope round returns the same private no-store 404 as a missing round.

The response contains no vote, author, timing or statistics data and is no-store.
Only the established revealed-only aggregate may be refreshed afterward; hidden
rounds never contribute. The transition does not edit scores or contextual
timestamps, notify anyone, or reopen after a rating edit.

The contextual picker uses read-only `POST /movies/collections/{rankingId}/entries/tmdb/search`
with exactly `query`, `page` and `language` (`pt-BR` or `en-US`). Supply a trimmed
2–120-code-point query and page 1–20. The private no-store response contains at
most 20 items: `tmdb_id`, required localized/fallback `title`, nullable
`original_title`, `release_date` and safe relative `poster_path`. There are no
rating values, popularity, membership hints or upstream totals. The page
envelope returns `page` and `has_more`; an empty page is a successful empty array.

Picker and import share the default-off operator toggle. Current account and
ranking eligibility are checked both before calling the bounded KIT client and
before returning its result or failure. The term is in the JSON body, sent to
KIT as its own encoded parameter without account or ranking IDs. Picker never
links or creates catalog records. Configure operational throttling and
log/trace redaction before public rollout; provider timeouts are not rate limits.

### Runtime registration policy (V19)

Global account registration is independent from collection visibility and admission.
The instance singleton starts `INVITE_ONLY` on both existing and new databases;
an enabled global administrator may change it to `WAITLIST` or `OPEN` through
the authenticated registration settings. This does not add users to collections,
modify existing roles, or invalidate legacy invitations. The final signup transaction
locks the same policy row as the admin mode change.

Fresh empty self-host installations still support the first-account bootstrap. **Keep
the installation private until the first ADM has been created.** The bootstrap marker
cannot be reopened by deletion of accounts through application APIs. Imported
installations with existing users start with bootstrap completed.

- GET `/public/registration-mode`: current mode, no-store.
- POST `/public/user`: existing signup. An account invite is required in INVITE_ONLY
  and WAITLIST after bootstrap, optional in OPEN. A supplied code must be valid and
  is consumed on successful signup. WAITLIST email entry does not create an account.
- POST `/public/registration-waitlist`: email-only, valid duplicate/existing requests
  return the same accepted response in WAITLIST. No automatic mail.
- Current global ADM only: GET/PUT `/restricted/registration-mode`;
  GET `/restricted/registration-waitlist?after=<uuid>&limit=20`; bodyless POST
  `/restricted/registration-waitlist/{requestId}/invite`.
- Explicit invitation issues one email-bound code in the existing account-invite
  store. Administrators can copy that code if email is unavailable. An accepted
  gateway response is not confirmation of delivery, and an ambiguous failure may
  have delivered the message. Retries are explicit, reuse the code and can duplicate
  messages after ambiguous failure; no automatic re-send. Existing invite deletion
  revokes the code. Successful registration clears the matching waitlist request.

Email requires `send.mail=true`, an operator-configured
`registration.waitlist.invite-template` present at the configured existing mail
service, and `registration.waitlist.registration-url` (absolute HTTPS registration
page for this instance). The template receives `invite_code` and
`registration_link` metadata. Missing setup yields DELIVERY_UNAVAILABLE with an
administrator-only code, not a successful-delivery claim. Verify the actual template
and delivery on an authorized stage before release. Do not publish account PII or
invite codes in logs. Configure ingress protection for direct registration/waitlist
and the existing BFF/Turnstile. The runtime mode is independent of V17 cutover
phase: for upgrades, the operator MUST keep INVITE_ONLY throughout LEGACY and
FENCED, and only open WAITLIST/OPEN once all replicas/gateway have retired the
legacy board (ACTIVE) and the new frontend/ingress are verified. This is an
operator gate, not automatic backend enforcement, and permits separate fresh
self-host initialization. Rate limits, waitlist retention and operational
opening must be reviewed before enabling public access. V19 is additive;
a V18 binary is not assumed to boot against V19 Flyway history.

### Collection admission policy (V27)

Admission is independent of visibility. The owner reads or changes
`/movies/collections/{rankingId}/settings/admission` (GET or PUT
`{"admission":"INVITATION|APPROVAL|OPEN","confirm":true}`). Existing values
are preserved. An authenticated share-link visitor may retrieve minimal
`/admission` state (MEMBER, PENDING, NONE); unrelated invitation-only
collections are not disclosed. In APPROVAL mode POST `/waitlist` has
no body; deduplication and the 50 pending cap are enforced transactionally.
Owners GET the queue and POST `/waitlist/{requestId}/approve` or
`/reject` with no body. Mode changes preserve the queue. Approval only in
APPROVAL; a successful OPEN join or invitation acceptance consumes the
applicant's own request. A rejection is not a ban.

An authorized collection invitation manager in INVITATION mode may POST
`/invitations/email` with `{"email":"person@example.invalid"}`. The empty
202 is uniform regardless of registration or invitation outcome; eligible
registered recipients receive the existing internal invitation, not an
external email. The opaque recipient-code API remains available.

V27 creates only the pending table and its indexes, granting minimum
SELECT/INSERT/UPDATE/DELETE to the pre-provisioned `moviemux_runtime`
role; no role creation or legacy data rewrite. Back up and validate a
restore before deployment using the migration operator; verify runtime
role grants. Application rollback leaves the additive queue table; database
rollback requires a validated backup restore. Never edit an applied migration.

### Unlisted collection shares (V28)

Visibility accepts PUBLIC, PRIVATE or UNLISTED. UNLISTED is only accessible
to an external viewer with the exact current random share token, not the
collection UUID. The owner retrieves it with GET
`/movies/collections/{rankingId}/settings/share` or rotates it with POST
`/settings/share/rotate` and exactly `{"confirm":true}`. Leaving UNLISTED or
rotating invalidates the previous token. Never place the token in URL path,
query, analytics, logs or external notification; the browser share URL uses
a fragment and the BFF forwards only the `X-MovieMux-Share` header.

Anonymous GET `/public/movies/collections/shared` or `/shared/entries`
provides the same safely revealed-only projection as public UUID reads.
Authenticated token-scoped GET `/movies/collections/shared/admission` and
POST `/shared/waitlist` or `/shared/join` verify current token and admission
under the ranking lock. Membership remains an independent permission.

V28 adds the token table with minimal runtime DML grants and expands the
visibility constraint. Token digest is SHA-256; owner retrieval decrypts an
AES-GCM envelope using the collection-bound key derived from JWT_SECRET.
If JWT_SECRET changes, rotate unlisted tokens through the owner settings
before attempting to redisplay their encrypted original values; live
public digest checks remain independent. Migration requires the standard
Flyway operator and pre-provisioned moviemux_runtime role. Preserve current
backup and restore validation. An older application may not understand
UNLISTED records, so use a tested compatible rollback or validated backup.

### Discover public collections

Anonymous GET `/public/movies/collections` (alias `/public/rankings`)
lists only nonarchived PUBLIC collection IDs and names, separate from the
member-only collection directory. Optional `q` is a literal
case-insensitive name substring (maximum 100 Unicode code points).
`limit` defaults to 20 (1–50), and `after` is the previous page's
`next_cursor` with the same query. Responses are no-store and expose no
owner, membership, token or hidden rating information. UNLISTED and PRIVATE
never appear.

### TV availability (V29/V31)

`TV_ENABLED=false` is the default. All TV catalog/collection HTTP routes are absent when disabled; new TV recommendations return 503, and recipient eligibility/replies use current shared movie collections only. Prior participant-owned history/read acknowledgements remain intact. Set both backend TV_ENABLED and frontend NUXT_PUBLIC_TV_ENABLED to true only after the installed KIT supports verified TV search, series details and season metadata. TV schema migrations remain additive. No change to movie KIT settings.

### Typed TV catalog (V29)
The independent television mode uses a dedicated typed catalog. Authenticated
GET `/tv/catalog/search?query=...&page=1&language=pt-BR`,
GET `/tv/catalog/{tmdbId}` and GET `/tv/catalog/{tmdbId}/seasons/{seasonNumber}`
use the bounded existing KIT client with fixed TV routes. No provider secrets
or raw episode titles/plots/stills are returned. Optional metadata remains
null, provider failure is distinct from an empty result, and reads never
attach content or create ratings/watch progress. TV identities and catalog
storage are independent of film IDs. V29 grants only SELECT/INSERT/UPDATE
on the three new catalog tables to `moviemux_runtime`; no historical movie
rows or existing migration files are changed.

### Account progression
The authenticated `GET /api/monolith/progression/me` returns account XP and level. Qualifying first direct movie rating earns 10 XP, first movie inclusion earns 3 XP; an episode's first independent rating earns 3 XP once the TV rating feature is enabled. Existing history reserves retained claims without awarding XP. Semantic `POST /api/monolith/progression/me/navigation` accepts only validated route actions (up to 10 XP per qualifying action, 60 seconds per action/item, maximum 100 XP per UTC day for navigation alone); no generic XP grant, edit or backfill. XP uses integer tenths and an aggregate private projection. Review migrations V30 and V49.1 before deployment. V49.1 leaves all existing XP, level thresholds, and claims unchanged.
### Private television collections and episode ratings (V31)
TV mode uses independent `/tv/collections` routes and physically separate
collections, memberships, series entries and episode ratings. Initial mode is
private, with explicit OPEN admission or internal registered-email invitations
(no external email). Owner settings may replace independently revocable member
capabilities. Movie and TV share instance-wide account quotas; existing movie
routes never treat a TV collection UUID as a film collection.

Attach a typed series with `POST /tv/collections/{id}/entries/tmdb` and
`{"tmdb_id":123}`; explicit season synchronization is authorized and bounded,
with no provider calls inside a DB transaction. Generic episode identity,
number/date/runtime are displayed without titles/plot/stills. An enabled
member with READ/RATE_OWN may PUT `{"score":0}` through the exact scoped
`/entries/{entryId}/episodes/{episodeId}/rating/me` route. Zero is a real score,
not absence. Other votes/count/totals remain hidden until explicit authorized
manual `POST .../reveal`; no automatic episode timer, no rating-derived watched
state, no season/series ratings. New canonical episode ratings are eligible
for the separately versioned V30 XP policy, never edits or retries.
V31 intentionally does not contain TV PUBLIC/UNLISTED/APPROVAL, rating deletion,
leave/transfer/archive, episode rewatches, progress/watchlists, statistics,
provider availability or TV realtime. This is a partial review candidate,
not an approved release of all historical series changes. TV membership
and ownership history protect account deletion pending a separate lifecycle
workflow. New migration must use the operator and explicit runtime role.

The account projection also includes the highest milestone badge (10–100 by 10, 200–1000 by 100; null below level 10) and separate Legacy medal. Platform admins can read/set Legacy with `GET/PUT /api/monolith/progression/admin/accounts/{accountId}/legacy-badge` and a single boolean `granted`. V32 adds current state and private immutable audit. No medals are assigned by date; awards do not modify XP or access.

### Applying selected own-rating pairs atomically
The existing bulk comparison stays read-only. After selecting explicitly
READY items, obtain each existing sealed single-copy preview token. Confirm
once with POST `/movies/collections/{destinationRankingId}/ratings/me/copy-bulk-apply`
(and exact `/rankings` alias), body
`{"source_ranking_id":"...","items":[{"destination_entry_id":"...","destination_round_id":"...","preview_token":"..."}]}`.
One source, one destination, 1–50 distinct targets/tokens, no score or
overwrite option. Every sealed item is checked before writes. Existing
single-copy apply/receipt gates remain authoritative. New inserts and
receipts roll back together on any failure; exact replay returns the
ordered `{items:[{index,round_id,score}]}` receipts with 201 while valid.
Never auto-create entries, modify source, overwrite a destination or
mint XP. Refresh the comparison/own ratings after uncertainty or conflict.
### Collection realtime invalidations

Set `COLLECTION_REALTIME_ENABLED=true` only after installing the compatible scoped Socket.IO service. Existing `SOCKET_IO_API_URL` and registered `SOCKET_IO_API_KEY` supply the trusted publisher. Disabled by default; REST reads/polling remain authoritative. Actual committed visible changes and changes in known-round participation publish a bounded best-effort collection ID hint; hidden score/comment-only edits and unknown disclosure never publish. Private participants are returned without scores, comments, dates or aggregates. No new database migration is required.


### Durable earned badge celebration (V34)
The authenticated own progression response includes `acknowledged_level_badge`
(nullable milestone) and `acknowledged_legacy_badge` (boolean, initially false).
POST `/progression/me/badges/acknowledge` accepts exactly
`{"highest_level_badge":10,"legacy_badge":false}` (known earned milestone or null,
boolean, at least one selected). The no-store response returns full current
own progression. Highest acknowledgement advances monotonically; acknowledging
Legacy is durable even if the same medal is later revoked and re-granted.
This only records recognition, grants no badge/XP and changes no claims.
V34 adds two private columns to progression_account; existing precise runtime
SELECT/INSERT/UPDATE applies, no new table or role grants. No automatic acknowledgement.


### Private recommendations inbox (V35)
Authenticated active current shared READ film or TV collection participants may
recommend one typed TMDB media snapshot, optional text, and receive one bounded
reply. GET /recommendations/recipients lists opaque eligible membership handles,
GET /recommendations?direction=INCOMING|OUTGOING pages private history,
GET /recommendations/unread-count counts unread incoming cards and outgoing replies.
POST creates a recommendation; POST /{id}/read marks own state only; POST
/{id}/respond accepts one recipient reply with exact idempotent replay. Sender
quota 20 per UTC day, 5 per recipient. New sends/replies require current shared
relationship; existing participant history remains if membership ends.
No XP, hidden votes, public identities, account enumeration, or private collection
metadata are used. HTTP persistence and polling/reconnect are authoritative;
recommendation realtime is disabled by default; see the optional configuration below.
V35 grants SELECT/INSERT/UPDATE on the new table only to moviemux_runtime;
existing operator and preprovisioned runtime role remain required.

### Mutual private friendships (V36)
New recommendation sends and replies require an active accepted friendship, not
collection membership alone. Shared active READ peers can request friendship
through opaque membership handles; accepted relationships remain independent of
later collection access. Request/accept/decline/remove/block/unblock are
participant-only; no public directory, email search or account IDs. Pending
requests expire in 30 days; 10 new requests per UTC day and 20 outstanding
outgoing requests, 7-day cooldown after decline/removal/expiry/unblock.
Either participant can block future interaction; only the blocker can revoke its
own flag, without restoring friendship. Private recommendation histories and
read acknowledgements remain accessible after removal/block. No automatic
friendship backfill, no XP. New recipient handles are opaque friendship IDs.
TV_ENABLED controls only TV peer discovery and new TV media, not previously
accepted friendships. V36 grants SELECT INSERT UPDATE on friendship_pair and
SELECT INSERT on friendship_request_event to moviemux_runtime; no DDL/DELETE.

### Independent television opinions (V37)

A series entry, its canonical seasons and individual episodes have separate own
integer scores (0–10) and manually revealed peer reviews. Zero is not absence.
The series scope exposes GET `/tv/collections/{collection}/entries/{entry}/rating`,
GET `/reviews`, PUT `/rating/me` and POST `/reveal` under that entry.
Season equivalents are under `/seasons/{season}`, with GET detail at that path.
Each operation requires current collection capabilities; a reveal concerns only
its selected scope. Until reveal, peer reviews and counts remain hidden.
No XP is granted for series or season ratings. Episode policy is unchanged.
V37 adds four isolated tables with SELECT/INSERT/UPDATE for
`moviemux_runtime`, without changing previous episode rows or backfilling scores.
`TV_ENABLED` remains false by default.

### Exact friendship usernames (V38)
Optional explicit account-owned @username is independent of display name. No
automatic backfill or email-derived handle. Normalize optional @ and surrounding
whitespace, ASCII lowercase, 3–30 characters (alphanumeric ends; interior
letters, digits, dot or underscore). Self GET/PUT /friendships/username/me;
change cooldown and retired handle reservation 30 days. Exact authenticated POST
/friendships/lookup and POST /friendships/requests/by-username share a 30/day
UTC resolution budget, including unknown/blocked attempts. No prefix,
directory, raw account IDs or automatic friendship acceptance. Unknown,
inactive, self and blocked resolution indistinguishable. Shared peer candidates
remain. V38 grants SELECT INSERT UPDATE on the two new tables only; literal
moviemux_runtime, separate migration operator, no DDL/DELETE.


### Recommendation realtime invalidations

`RECOMMENDATION_REALTIME_ENABLED=false` by default. Enable only after compatible authenticated recommendation Socket.IO and frontend BFF deployments are verified. Existing `SOCKET_IO_API_URL` and registered `SOCKET_IO_API_KEY` are reused. Actual committed send and first reply publish one generic empty hint for each affected account; actual mark-read publishes only to the actor. No recommendation data crosses the socket. Disabled/unavailable delivery leaves authoritative HTTP and polling unchanged; no database migration.

### Optional private profile avatars (V39)

Default PROFILE_AVATAR_ENABLED=false. Configure a single shared **private** Cloudflare
R2 media bucket, e.g. `moviemux-media` (no public URL/domain), with bucket-scoped
Object Read & Write API token and static server-only access/secret keys.
`R2_ENDPOINT` is https://<account-id>.r2.cloudflarestorage.com (jurisdiction-specific
endpoint where applicable), `R2_BUCKET=moviemux-media`, `R2_ACCESS_KEY` and
`R2_SECRET_KEY`. These application-level settings can be reused by future media
features; each feature has its own independent activation flag. Missing/invalid
configuration disables avatars without changing other routes. Avatar objects are
strictly `avatars/{version-uuid}.jpg`; journal cleanup deletes exact avatar keys
only, never lists or cleans the bucket globally. Future `collections/` and
`watchlists/` prefixes are reserved; no banner feature is introduced here. Do not
configure blanket lifecycle rules that delete currently referenced media. Do not expose credentials in frontend, source,
or logs. SDK region auto, path style, nonchunked PUT; bounded timeouts.
GET/PUT/DELETE /user/avatar are own authenticated state operations. Raw PUT max
1,000,000 bytes, allowed JPEG PNG WebP AVIF GIF first frame BMP, dimensions
<=4096 and <=16,000,000 pixels. Java validates/decodes/crops, creates fresh
256x256 RGB and JPEG re-encodes without source metadata, target <=32KiB,
hard <=64KiB. AVIF decoder libavif-apps in image is fixed argv, bounded
dimensions/pixels/time and temp cleanup; Java final encoding remains authority.
No original persisted in R2 or DB. Upload attempts max10/day UTC.
Only authorized authenticated current opaque version GET /avatars/{version};
private no-store. Existing visible identities may receive nullable avatar_url;
unrelated exact username lookups, anonymous/deleted/redacted and blocked
identities use initials. No raw URL/account enumeration. Replacement commits
pointer only after processed upload; old/unreferenced staged objects are
retained in durable journal and removed by bounded cleanup after grace, with
retry. Keep scheduling enabled for cleanup; disabling feature also pauses
cleanup until configured again. V39 grants minimum scoped DML to
moviemux_runtime; separate Flyway operator and fresh tested backup required.
Official R2: https://developers.cloudflare.com/r2/examples/aws/aws-sdk-java/
and https://developers.cloudflare.com/r2/api/tokens/.

### Scoped personal watchlist cleanup

An active member with current movie collection READ can compare their own
watchlist against live entries in that collection, including an archived
readable collection. `GET /movies/collections/{collection}/watchlists/{watchlist}/intersection`
returns exact positive canonical TMDB IDs (50 default, at most 100, ascending
cursor). The existing authenticated /rankings/{collection}/watchlists/{watchlist}/intersection compatibility alias uses the same handlers. This is not the legacy global-rated lookup and never reads movie
scores. `POST .../intersection/remove` accepts only `{"tmdb_ids":[...]}`,
1–100 distinct selected IDs. It locks the collection and owned watchlist,
rechecks current membership and every selected match and either deletes all
selected junctions (reordering remaining one-based positions), or returns
409 `wishlist.intersection_stale` without partial removal. The collection,
canonical catalog, ratings and all other wishlists are untouched.
Uses existing runtime DML and no new migration.

Before release, verify the existing legacy wishlist runtime permissions with the
actual application login (never the Flyway operator). Every row below must be
true. The cleanup requires no DDL, catalog deletion or new schema/table grant.
The existing wishlist add/update/delete flows already need writable wishlist
rows and junctions; an intentionally read-only synthetic legacy fixture does
not establish production privileges.

```sql
select t as table_name, has_table_privilege('moviemux_runtime', t, 'SELECT') as readable
from unnest(array['ranking','ranking_membership','ranking_membership_grant',
  'ranking_movie_entry','movie','"user"','user_statistics','user_wishlist',
  'movie_wishlist_user_wishlist']) t;
select t as lock_table, has_any_column_privilege('moviemux_runtime', t, 'UPDATE') as lockable
from unnest(array['ranking','ranking_membership','movie','"user"','user_statistics']) t;
select has_column_privilege('moviemux_runtime','user_wishlist','updated_at','UPDATE') as touch_wishlist,
       has_column_privilege('moviemux_runtime','movie_wishlist_user_wishlist','wishlist_order','UPDATE') as reorder_own_items,
       has_table_privilege('moviemux_runtime','movie_wishlist_user_wishlist','DELETE') as remove_own_items;
```

If any check is false, stop release and review the existing scoped runtime
provisioning, rather than grant ALL or elevate the application login.

### Account notification inbox (V41)
The authenticated account owns its recent activity and read state. New contextual movie
additions notify active readers/owners except the actor; inbound recommendations and
friendship requests notify only their intended recipient. Existing history is not backfilled.
`GET /notifications?limit=20&after=<notification-id>` pages recent 30-day items (maximum
50), `GET /notifications/unread-count` counts currently visible unread items,
`POST /notifications/{id}/read` and `POST /notifications/read-all` persist read state.
Current collection access and target presence are checked for every operation. Notification
rows contain reference IDs and no score, opinion, webhook secret or raw presentation payload.
V41 grants SELECT, INSERT, UPDATE and DELETE only to `moviemux_runtime` when that role exists.
A bounded cleanup scheduler removes records older than 30 days. No realtime or TV flags change.

### Optional collection and watchlist covers (V42)

Enable the feature with `COVER_IMAGES_ENABLED=true` after applying V42. It
reuses the private R2 configuration above, storing only processed JPEGs under
`collections/` and `watchlists/` (no uploaded original). The authoritative
Java processor caps input at 1,000,000 bytes, decoded pixels/dimensions at
existing avatar boundaries, and final output at 51,200 bytes. Output starts at
up to 960x540 and quality/resolution reduce when required. The collection owner
or current READ + EDIT_COVER member can manage covers on non-archived
collections; watchlist ownership stays required. Current resource visibility,
including live unlisted share-token authorization, governs reads. No direct
bucket URL is exposed, and replacement cleanup uses bounded journal retry.

### Next package schema (V40–V44)

The complete ordered migration set now contains 44 versions. V40 adds optional movie
rating comments to current and recovery rows, V41 adds the account notification inbox,
V42 adds private resource cover storage, and V43 adds public-watchlist following and
its scoped notification lifecycle. Discord history synchronization reuses the existing
queue without a new migration. V44 narrows current rating UPDATE to score, comment
and updated_at; SELECT, INSERT and DELETE remain required for rating operations.
Historical migrations V1–V43 are unchanged.

The Flyway login applies the migrations and the distinct application runtime role must
remain `moviemux_runtime`, as the migration grants explicitly use that name. New cover
flags stay disabled by default; activate only after backup, verification and explicit
release approval. The runtime role receives scoped DML for the new tables, not schema
ownership or migration privilege. Follow notifications are emitted only for actual new
unique additions to public followed lists and are removed on unfollow or loss of access.

Collection Discord presentation (V49): owners of a configured integration can set the optional
Discord role ID and webhook message display name independently of the webhook destination.
A post for a newly inserted round can mention the configured role, including while ratings are
concealed; role changes invalidate older queued notification eligibility. History synchronization,
manual retries and updates of existing messages do not ping roles. Name changes apply to newly
created messages only. Existing embeds are updated in place by the normal explicit history
synchronization; they are never reposted by a settings change. Poster images use the canonical
TMDB CDN; unknown or external image URLs are omitted. Delivery diagnostics require both
`MOVIEMUX_COLLECTION_DISCORD_ENABLED=true` and `SCHEDULING_ENABLED=true`, a valid integration
key and the active contextual cutover phase.

### Localized movie metadata maintenance

V50 adds nullable English synopses, retaining existing Portuguese `description` and exposing `description_pt_br` and `description_en` on movie reads. No external requests are made by migration. Deploy the bilingual KIT first; older KIT responses are still accepted and never erase existing translations.

Set `MOVIEMUX_TMDB_REFRESH_ENABLED=true` only after reviewing the deployment, with `SCHEDULING_ENABLED=true`. The worker processes a single canonical TMDB-linked movie at a time, at most one claim every 120 seconds and at most `MOVIEMUX_TMDB_REFRESH_DAILY_LIMIT` (default/hard cap 24, accepted range 1–24) per UTC day, persisted across replicas and restarts. Initial backlog precedes regular renewal; `MOVIEMUX_TMDB_REFRESH_INTERVAL_DAYS` defaults to 60 (clamped to 30–90). A catalog of 338 movies takes at least 15 days at the default budget, excluding delays. This maintenance never changes identities, genres, notes, ratings or collection relationships. Explicit/historical manual edits are protected and only missing English descriptions may be filled; custom poster URLs are retained. No null/blank provider field overwrites existing metadata. TMDB 429 pauses maintenance globally for the longer of Retry-After and a conservative backoff. Other failures produce backoff; disable the flag to halt future claims without losing progress.

The optional maintenance state can be inspected without API calls:

```sql
select count(*) filter (where metadata_last_success_at is null) as never_processed,
       count(*) filter (where description_en is null) as missing_english,
       count(*) filter (where metadata_manual_override) as manually_protected
from movie where tmdb_id > 0;
select budget_day,attempts,next_attempt_at,lease_until from movie_metadata_refresh_budget where id=1;
```
