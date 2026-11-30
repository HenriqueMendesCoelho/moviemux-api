-- Integer XP tenths. Historic actions reserve claims but grant no points.
create table progression_account (
    account_id uuid primary key references "user"(id) on delete cascade,
    xp_units numeric(38,0) not null default 0 check(xp_units>=0),
    navigation_day date,
    navigation_units integer not null default 0 check(navigation_units between 0 and 500),
    check(navigation_day is not null or navigation_units=0)
);
create table progression_claim (
    account_id uuid not null references "user"(id) on delete cascade,
    event_kind varchar(20) not null check(event_kind in ('MOVIE_RATING','MOVIE_INCLUSION','EPISODE_RATING')),
    item_id uuid not null,
    units integer not null check(units in (0,30,100)),
    policy_version varchar(32) not null,
    primary key(account_id,event_kind,item_id)
);
create table progression_navigation_recent (
    account_id uuid not null references "user"(id) on delete cascade,
    action varchar(30) not null check(action in ('OPEN_COLLECTION','OPEN_MOVIE_ENTRY','OPEN_DISCOVER','OPEN_PROFILE')),
    item_id uuid not null,
    awarded_at timestamptz not null,
    primary key(account_id,action,item_id)
);
-- The original board may be retained before or after contextual cutover. Reserve its
-- known canonical activity too; these zero-unit rows never backfill awarded XP.
insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select user_id,'MOVIE_INCLUSION',id,0,'xp-v1'
from movie where legacy_eligible and user_id is not null on conflict do nothing;
insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select n.user_id,'MOVIE_RATING',n.movie_id,0,'xp-v1'
from movie_note n join movie m on m.id=n.movie_id
where m.legacy_eligible on conflict do nothing;
insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select distinct a.account_id,'MOVIE_INCLUSION',e.movie_id,0,'xp-v1'
from ranking_movie_entry e join ranking_author_identity a
on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
where a.account_id is not null on conflict do nothing;
insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select distinct a.account_id,'MOVIE_RATING',e.movie_id,0,'xp-v1'
from ranking_movie_rating m
join ranking_movie_round r on r.ranking_id=m.ranking_id and r.round_id=m.round_id
join ranking_movie_entry e on e.ranking_id=r.ranking_id and e.entry_id=r.entry_id
join ranking_author_identity a on a.ranking_id=m.ranking_id and a.author_id=m.author_id
where a.account_id is not null on conflict do nothing;
insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
select distinct a.account_id,'MOVIE_RATING',e.movie_id,0,'xp-v1'
from ranking_movie_rating_recovery m
join ranking_movie_round r on r.ranking_id=m.ranking_id and r.round_id=m.round_id
join ranking_movie_entry e on e.ranking_id=r.ranking_id and e.entry_id=r.entry_id
join ranking_author_identity a on a.ranking_id=m.ranking_id and a.author_id=m.author_id
where a.account_id is not null on conflict do nothing;
do $$
begin
  if exists (select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
    grant select,insert,update on table progression_account to moviemux_runtime;
    grant select,insert on table progression_claim to moviemux_runtime;
    grant select,insert,update,delete on table progression_navigation_recent to moviemux_runtime;
  else
    raise notice 'Role moviemux_runtime is absent; V30 grants not applied (no role created).';
  end if;
end;
$$;
