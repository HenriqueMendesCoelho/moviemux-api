-- Collection-local permission; no new grant assigned implicitly to members.
alter table ranking_membership_grant drop constraint ranking_membership_grant_capability_check;
alter table ranking_membership_grant add constraint ranking_membership_grant_capability_check
  check (capability in ('READ','RATE_OWN','ADD_ENTRY','REMOVE_OWN_ENTRY','REMOVE_ENTRY',
    'INVITE_MEMBER','MANAGE_MEMBERS','REVEAL_OWN_ENTRY','REVEAL_ENTRY','EDIT_COVER','CREATE_ROULETTE_EVENT'));

create table roulette_event (
  id uuid primary key default gen_random_uuid(),
  ranking_id uuid not null references ranking(id) on delete cascade,
  host_id uuid not null references "user"(id) on delete cascade,
  rule varchar(12) not null check(rule in ('ALL','ALL_PUBLIC','SELECTED')),
  revision integer not null default 0 check(revision between 0 and 200),
  cycle integer not null default 1 check(cycle between 1 and 200),
  created_at timestamptz not null default statement_timestamp(),
  expires_at timestamptz not null default (statement_timestamp()+interval '24 hours'),
  closed_at timestamptz,
  check(expires_at>created_at)
);
create index roulette_event_collection_idx on roulette_event(ranking_id,expires_at);
create table roulette_participant (
  event_id uuid not null references roulette_event(id) on delete cascade,
  account_id uuid not null references "user"(id) on delete cascade,
  state varchar(8) not null default 'INVITED' check(state in ('INVITED','READY','LEFT')),
  primary key(event_id,account_id)
);
create index roulette_participant_account_idx on roulette_participant(account_id,event_id);
-- Do not cascade a deleted watchlist out of a consent snapshot: a changed set must be reconfirmed.
create table roulette_contribution (
  event_id uuid not null,
  account_id uuid not null,
  list_id uuid not null,
  was_shareable boolean not null,
  primary key(event_id,account_id,list_id),
  foreign key(event_id,account_id) references roulette_participant(event_id,account_id) on delete cascade
);
create table roulette_draw (
  event_id uuid not null references roulette_event(id) on delete cascade,
  revision integer not null check(revision between 1 and 200),
  cycle integer not null check(cycle between 1 and 200),
  tmdb_id bigint not null check(tmdb_id>0),
  title varchar(150),
  title_english varchar(150),
  poster_path varchar(200),
  created_at timestamptz not null default statement_timestamp(),
  primary key(event_id,revision),
  unique(event_id,cycle,tmdb_id)
);
do $$
begin
  if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
    grant select,insert,update,delete on roulette_event,roulette_participant,roulette_contribution to moviemux_runtime;
    grant select,insert,delete on roulette_draw to moviemux_runtime;
  else
    raise notice 'Role moviemux_runtime absent; V46 grants not applied (no role created).';
  end if;
end;
$$;
