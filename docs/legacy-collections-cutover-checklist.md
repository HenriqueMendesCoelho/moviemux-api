# Legacy MovieMux collection: operator preparation

This is a preparation checklist, not approval to run a production cutover. The
repository exposes an explicit offline operator CLI over the audited migration
primitive, never a startup job or public endpoint. Actual invocation requires
separate authorization for the exact environment and data. Use disposable synthetic PostgreSQL for development
and CI. Keep production snapshots in the owner's controlled infrastructure.

## Inputs to review before the maintenance window

| Input | Required evidence |
| --- | --- |
| Target | Confirm the expected environment, database, schema, PostgreSQL version and exact backend/gateway/frontend revisions out of band. Verify the runner is pointed only at that target, not the Coolify management database or another tenant. |
| Credentials | Use controlled configuration/secret storage for the approved target. Do not put a JDBC password, connection string with credentials, dump, email list, or account roster in Git, command history, a chat message or the verification report. |
| Runtime roles | In V17, inventory every prospective app/runtime PostgreSQL login, including jobs and direct writers. Use separate login identities for the application and Flyway/authorized operator. No runtime schema creation, ownership of the gated relations, phase/binding edits, role escalation or trigger bypass. Verify grants and actual effective credentials with a disposable topology; do not weaken privilege verification to use the owner as runtime. |
| Owner | Confirm the intended existing MovieMux account inside the approved environment and supply its exact account UUID to the runner. Instance administrator status and display names are not substitutes. |
| Destination | Generate one unused collection UUID and carry that exact value through preview, review and apply. Do not overwrite an existing collection or switch owners across attempts. |
| Row bound | Set an explicit positive ceiling, at most 100,000 combined source users, eligible movies and ratings. If the snapshot exceeds the bound, design and rehearse a separate migration; do not bypass it. |
| Restore point | Confirm an approved snapshot/PITR position and evidence it restores into an isolated target. An untested backup is not a rollback plan. |
| Flyway | Validate the exact candidate with the approved startup baseline/history. Rehearse both pristine and already-baselined databases. Check fallback against the same post-migration Flyway history; do not delete history, downgrade schemas or skip validation to boot an old binary. |

The selected owner and destination identifiers belong in a controlled runbook.
The general handoff can report the exact build, test/run IDs, pass/fail,
counts, and whether the reviewed fingerprints match, without source rows or
sensitive identifiers.

## Evidence to produce in rehearsal

1. Run the candidate in isolation without external mail, Discord/webhook, socket
   or provider effects. Do not let a rehearsal share a live database, DNS route,
   session cookie, secret, or worker. Capture only the relevant version,
   validation and result codes.
2. Rehearse the explicit offline V17 fence first, only after confirming every
   incompatible writer and queued effect was drained. Verify legacy-board HTTP
   returns no-store 410, runtime credentials cannot edit the phase or bypass it,
   and the reserved UUID cannot appear before activation. Then preview with the
   approved owner, new collection UUID and row bound. The plan
   records those identifiers, the users/movies/ratings counts and an
   algorithm-versioned source fingerprint; it does not emit the data rows.
   Confirm that contextual-only catalog movies do not enter the legacy source.
3. Prove preservation with synthetic edge cases: no-note films, missing creators,
   hidden/unknown reveals, valid zero scores, null/out-of-range legacy scores,
   original timestamps and legacy catalog/wishlist data. Reconcile exact values
   and cardinalities, not merely record counts.
4. Verify the approved historical cohort becomes one private invite-only
   collection. The owner has scoped ownership; existing members can read, rate,
   add via TMDB and remove only their own entries. New registrations are not
   silently enrolled, and new invited members start with read/rate. No account
   address, raw account UUID, rating author linkage or private collection metadata
   should become visible through the new roster or any public projection.
5. Test the same reviewed plan after a failed/rolled-back apply and unchanged
   successful replay. Changed source/destination, wrong Flyway history, conflicts,
   unmet maintenance prerequisites, or a closed ledger stop the operation.
   Never use overwrite/recovery flags to reconcile a changed snapshot.

## Independent activation gates

- Stop relevant readers, writers and background jobs before any approved apply.
  Committing makes membership visible to existing readers; a database lock alone
  does not stop application reads. Generate a fresh preview under that maintenance
  fence, compare it to the reviewed inputs, and abort on drift.
- Bring every backend instance and gateway upstream onto a build serving both
  `/movies/collections` and `/rankings` before enabling the corresponding front.
  Exercise both through the gateway, not only directly on one backend. A fallback
  must serve both paths and tolerate the same exact schema while either client
  can still use it.
- Keep other gates independent: ordinary-user collection creation quota must be explicitly
  set (archived collections count; global ADM exempt); ordinary participation
  is capped at 300 active memberships; enable TMDB/picker, own-rating copy and
  eligible entry cleanup only with their own verified config, protections and
  rehearsal. Do not mix XP, TV, new admission policy or new account rules into
  this snapshot.
- Before contextual writes, confirm the rollback decision and what the fallback
  UI can actually use. After new contextual writes, an old legacy reader cannot
  be assumed to see those changes; preserve them and use a reviewed forward-fix
  or explicit recovery plan instead of promising lossless rollback.


## Operator CLI (isolated rehearsal before production)

The production JAR includes a separate process entrypoint. It does not start the
web application, load normal application configuration, send external effects,
or auto-apply a plan. Use the exact reviewed candidate image/JAR. Existing
application startup still runs Flyway structural migrations; the business-data
cutover is an explicit operation because it changes what clients can see/write.

Required environment variables (use a protected local env file, never commit it):

- `MOVIEMUX_CUTOVER_JDBC_URL` (PostgreSQL JDBC URL without embedded credentials)
- `MOVIEMUX_CUTOVER_EXPECTED_DATABASE` (independently confirmed actual target database)
- `MOVIEMUX_CUTOVER_SCHEMA` (independently confirmed target schema)
- `MOVIEMUX_CUTOVER_OPERATOR`, `MOVIEMUX_CUTOVER_PASSWORD` (authorized Flyway/operator login, not runtime)
- `MOVIEMUX_CUTOVER_RUNTIME_ROLES` (comma-separated exact active/prospective app logins, no spaces)
- `MOVIEMUX_CUTOVER_OWNER_ID` (existing reviewed owner UUID) and `MOVIEMUX_CUTOVER_COLLECTION_ID` (one new unused UUID)
- `MOVIEMUX_CUTOVER_MAX_SOURCE_ROWS` (reviewed ceiling 1–100000)
- `MOVIEMUX_CUTOVER_MAINTENANCE_ACK` (set to `BACKUP_VERIFIED_AND_READERS_WRITERS_DRAINED` **only after** the stated maintenance prerequisites are actually met)
- `MOVIEMUX_CUTOVER_PLAN` (exact single-line reviewed JSON emitted by preview; required only for apply)

Commands use the exact same binding and credentials throughout. The wrapper
checks target database/schema/effective and login role, exact successful V1–V26
Flyway history, and explicit operator/runtime separation before fencing or applying.
The primitive additionally validates each runtime login's effective privileges.

```sh
java -Dloader.main=com.moviemux.ranking.adapter.repository.postgres.LegacyCutoverCli \\
  -cp /app/moviemux.jar org.springframework.boot.loader.launch.PropertiesLauncher status
# Only after maintenance, backup restore proof and independent verification:
# replace the final "status" argument with "fence", then "preview".
# Review preview's exact JSON fingerprint + counts and binding offline.
# Set MOVIEMUX_CUTOVER_PLAN from that reviewed output; run with final argument "apply".
# Recheck status == ACTIVE and verify membership, counts and authorized resolver.
```

For a Docker image, run an independently authorized ephemeral operator container
on the confirmed database's Docker network using the protected env file and
`--entrypoint java` plus the arguments above. Do not start the regular API
entrypoint as the operator. Do not replace the reviewed JSON with a fresh preview
without reviewing it: drift is a hard failure. Never use production as a rehearsal.
A successful status call alone does not prove the backup, writer drain, role grants,
plan or ingress is safe. If fence succeeds but apply fails, keep maintenance in
place; do not bypass the interlock or restart the old legacy writer.


### Adopt the existing Discord destination

After a successful `apply`, while ingress and writers are still drained, explicitly
run the same packaged CLI with action `import-discord`. Supply the existing
`DISCORD_WEBHOOK_URL` and a securely generated Base64 32-byte
`MOVIEMUX_COLLECTION_INTEGRATION_KEY` through the operator environment. Set the same
key in the runtime configuration before activation, and back it up separately and
securely from the database. Never paste either value into chat, shell history, or logs.
The operation checks the bound ACTIVE private collection and original owner, copies
only its non-null valid legacy message references, and rejects an already configured
destination rather than overwriting it. It makes no provider requests. Do not run
again after disconnecting or rotating unless deliberately authorized to re-adopt the
old destination in a new maintenance window. Collections without a configured
integration never fall back to the instance webhook.

For contextual delivery, set `MOVIEMUX_COLLECTION_DISCORD_ENABLED=true` on the runtime only after the migration and explicit import. The runtime property is disabled by default. Each outbound creation persists a reservation before dispatch; if the process dies or a response is uncertain, it will not blindly recreate a message. Inspect the pending reservation with operator-only database access and reconcile the destination before any deliberate reset. Ordinary edits never clear an uncertain creation reservation; rotating or disconnecting a provider retires the revision. Transferring collection ownership disconnects integrations so the new owner must configure the intended destination.

V23 and V24 grant SELECT, INSERT, UPDATE, DELETE on their new tables to the existing moviemux_runtime role. V25 adds only nullable ranking_movie_entry.entry_description and the corresponding column-level SELECT, INSERT, UPDATE grant. Verify the exact runtime role exists before migration and its effective privileges afterward; do not broaden them or rerun the legacy cutover for these additive upgrades. Recovery expiry is author-only and cleanup is bounded. Test migration, restore and expiry in isolated rehearsal.
