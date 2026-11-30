-- Typed television resources remain physically separate from film catalog identities.
create table tv_series_catalog (
    id uuid primary key,
    tmdb_id bigint not null unique check(tmdb_id>0),
    name varchar(200) not null check(char_length(name)>0),
    original_name varchar(200),
    poster_path varchar(255),
    backdrop_path varchar(255),
    first_air_date date,
    fetched_at timestamp with time zone not null
);
create table tv_season_catalog (
    id uuid primary key,
    series_id uuid not null references tv_series_catalog(id),
    tmdb_id bigint not null unique check(tmdb_id>0),
    season_number integer not null check(season_number>=0),
    episode_count integer check(episode_count>=0),
    fetched_at timestamp with time zone not null,
    unique(series_id,id)
);
create index tv_season_series_idx on tv_season_catalog(series_id,season_number,id);
create table tv_episode_catalog (
    id uuid primary key,
    series_id uuid not null,
    season_id uuid not null,
    tmdb_id bigint not null unique check(tmdb_id>0),
    episode_number integer not null check(episode_number>=0),
    air_date date,
    runtime integer check(runtime>0),
    fetched_at timestamp with time zone not null,
    foreign key(series_id,season_id) references tv_season_catalog(series_id,id),
    unique(series_id,id),
    unique(series_id,season_id,id)
);
create index tv_episode_season_idx on tv_episode_catalog(series_id,season_id,episode_number,id);
do $$
begin
    if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select,insert,update on tv_series_catalog,tv_season_catalog,tv_episode_catalog to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime is absent; V29 TV catalog grants not applied (no role created).';
    end if;
end;
$$;
