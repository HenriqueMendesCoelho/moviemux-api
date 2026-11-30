-- Current explicit Legacy state and immutable administrative history.
create table progression_legacy_badge (
 account_id uuid primary key references "user"(id) on delete cascade,
 granted boolean not null,
 updated_at timestamptz not null,
 updated_by uuid references "user"(id) on delete set null
);
create table progression_legacy_badge_audit (
 id uuid primary key,
 account_id uuid not null references "user"(id) on delete cascade,
 actor_id uuid references "user"(id) on delete set null,
 granted boolean not null,
 occurred_at timestamptz not null
);
create index progression_legacy_badge_audit_account_idx on progression_legacy_badge_audit(account_id,occurred_at);
do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
   grant select,insert,update on table progression_legacy_badge to moviemux_runtime;
   grant select,insert on table progression_legacy_badge_audit to moviemux_runtime;
 else
   raise notice 'Role moviemux_runtime is absent; V32 grants not applied (no role created).';
 end if;
end;
$$;
