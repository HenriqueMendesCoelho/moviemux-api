create table profile_avatar_object (
 version uuid primary key,
 owner_id uuid not null,
 staged_at timestamptz not null,
 active boolean not null default false,
 next_attempt_at timestamptz not null
);
create index profile_avatar_cleanup_idx on profile_avatar_object(next_attempt_at,staged_at,version);
create table user_profile_avatar (
 account_id uuid primary key references "user"(id) on delete cascade,
 version uuid not null unique references profile_avatar_object(version),
 updated_at timestamptz not null
);
create table profile_avatar_upload_day (
 account_id uuid primary key references "user"(id) on delete cascade,
 upload_day date not null,
 attempts smallint not null check(attempts between 1 and 10)
);
do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
  grant select,insert,update,delete on profile_avatar_object,user_profile_avatar to moviemux_runtime;
  grant select,insert,update on profile_avatar_upload_day to moviemux_runtime;
 else
  raise notice 'Role moviemux_runtime is absent; V39 grants not applied (no role created).';
 end if;
end;
$$;
