-- Independent whole-series and season opinions; no episode or XP backfill.
create table tv_series_rating (
    collection_id uuid not null,
    entry_id uuid not null,
    series_id uuid not null,
    user_id uuid not null,
    score smallint not null check(score between 0 and 10),
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    primary key(collection_id,entry_id,user_id),
    foreign key(collection_id,entry_id,series_id) references tv_collection_entry(collection_id,entry_id,series_id),
    foreign key(collection_id,user_id) references tv_collection_membership(collection_id,user_id)
);
create table tv_series_disclosure (
    collection_id uuid not null,
    entry_id uuid not null,
    series_id uuid not null,
    revealed boolean not null,
    primary key(collection_id,entry_id),
    foreign key(collection_id,entry_id,series_id) references tv_collection_entry(collection_id,entry_id,series_id)
);
create table tv_season_rating (
    collection_id uuid not null,
    entry_id uuid not null,
    series_id uuid not null,
    season_id uuid not null,
    user_id uuid not null,
    score smallint not null check(score between 0 and 10),
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    primary key(collection_id,entry_id,season_id,user_id),
    foreign key(collection_id,entry_id,series_id) references tv_collection_entry(collection_id,entry_id,series_id),
    foreign key(series_id,season_id) references tv_season_catalog(series_id,id),
    foreign key(collection_id,user_id) references tv_collection_membership(collection_id,user_id)
);
create table tv_season_disclosure (
    collection_id uuid not null,
    entry_id uuid not null,
    series_id uuid not null,
    season_id uuid not null,
    revealed boolean not null,
    primary key(collection_id,entry_id,season_id),
    foreign key(collection_id,entry_id,series_id) references tv_collection_entry(collection_id,entry_id,series_id),
    foreign key(series_id,season_id) references tv_season_catalog(series_id,id)
);
do $$
begin
    if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select,insert,update on tv_series_rating,tv_series_disclosure,tv_season_rating,tv_season_disclosure to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V37 TV ratings grants not applied (no role created).';
    end if;
end;
$$;
