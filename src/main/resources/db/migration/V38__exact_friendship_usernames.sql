create table friendship_username (
 username varchar(30) primary key check(username ~ '^[a-z0-9][a-z0-9_.]{1,28}[a-z0-9]$'),
 account_id uuid not null references "user"(id) on delete cascade,
 current_handle boolean not null,
 selected_at timestamptz not null,
 reserved_until timestamptz,
 check((current_handle and reserved_until is null) or (not current_handle and reserved_until is not null))
);
create unique index friendship_username_current_uk on friendship_username(account_id) where current_handle;
create table friendship_username_lookup_day (
 account_id uuid primary key references "user"(id) on delete cascade,
 lookup_day date not null,
 attempts integer not null check(attempts between 1 and 30)
);
do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
  grant select,insert,update on friendship_username,friendship_username_lookup_day to moviemux_runtime;
 else
  raise notice 'Role moviemux_runtime is absent; V38 grants not applied (no role created).';
 end if;
end;
$$;
