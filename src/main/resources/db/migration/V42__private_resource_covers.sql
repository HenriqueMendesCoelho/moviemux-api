alter table ranking_membership_grant drop constraint ranking_membership_grant_capability_check;
alter table ranking_membership_grant add constraint ranking_membership_grant_capability_check
 check (capability in ('READ','RATE_OWN','ADD_ENTRY','REMOVE_OWN_ENTRY','REMOVE_ENTRY',
        'INVITE_MEMBER','MANAGE_MEMBERS','REVEAL_OWN_ENTRY','REVEAL_ENTRY','EDIT_COVER'));

create table resource_cover_object (
 version uuid primary key,
 resource_kind varchar(12) not null check(resource_kind in ('COLLECTION','WATCHLIST')),
 resource_id uuid not null,
 actor_id uuid not null,
 staged_at timestamptz not null,
 next_attempt_at timestamptz not null
);
create index resource_cover_cleanup_idx on resource_cover_object(next_attempt_at,staged_at,version);
create table collection_cover (
 ranking_id uuid primary key references ranking(id) on delete cascade,
 version uuid unique not null references resource_cover_object(version),
 updated_at timestamptz not null
);
create table watchlist_cover (
 wishlist_id uuid primary key references user_wishlist(id) on delete cascade,
 version uuid unique not null references resource_cover_object(version),
 updated_at timestamptz not null
);
create table resource_cover_upload_day (
 account_id uuid primary key references "user"(id) on delete cascade,
 upload_day date not null,
 attempts smallint not null check(attempts between 1 and 10)
);
do $$
begin
 if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
  grant select,insert,update,delete on resource_cover_object,collection_cover,watchlist_cover to moviemux_runtime;
  grant select,insert,update on resource_cover_upload_day to moviemux_runtime;
 else
  raise notice 'Role moviemux_runtime is absent; V42 grants not applied (no role created).';
 end if;
end;
$$;
