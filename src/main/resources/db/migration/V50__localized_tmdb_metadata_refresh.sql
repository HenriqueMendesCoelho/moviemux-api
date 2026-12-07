-- Existing description is the historical Portuguese synopsis. Never duplicate or rewrite it.
alter table movie
    add column description_en text,
    add column metadata_manual_override boolean not null default false,
    add column metadata_next_refresh_at timestamptz,
    add column metadata_last_success_at timestamptz,
    add column metadata_refresh_failures integer not null default 0
        check (metadata_refresh_failures between 0 and 20);

-- Explicit manual records and historically updated movies are conservatively protected.
-- JPA insert timestamps can differ slightly; a later update protects the row.
update movie set metadata_manual_override=true
where manual_command_id is not null or
      (updated_at is not null and updated_at > created_at + interval '1 second');

create index movie_metadata_refresh_due_idx on movie(metadata_next_refresh_at asc nulls first,id)
where tmdb_id is not null and tmdb_id > 0;

-- A singleton serializes across replicas and survives restarts.
create table movie_metadata_refresh_budget (
    id smallint primary key check(id=1),
    budget_day date not null,
    attempts integer not null check(attempts between 0 and 24),
    next_attempt_at timestamptz not null,
    claim_token uuid,
    claimed_movie uuid,
    lease_until timestamptz,
    check ((claim_token is null and claimed_movie is null and lease_until is null) or
           (claim_token is not null and claimed_movie is not null and lease_until is not null))
);
insert into movie_metadata_refresh_budget(id,budget_day,attempts,next_attempt_at)
values(1,(clock_timestamp() at time zone 'UTC')::date,0,clock_timestamp());

-- Ordinary metadata edits preserve the movie against later automatic replacement.
create function protect_manual_movie_metadata() returns trigger
language plpgsql set search_path = pg_catalog as $$
begin
    if current_setting('moviemux.metadata_refresh',true) is distinct from 'provider'
       and (new.portuguese_title,new.english_title,new.original_title,new.director,new.url_image,
            new.portuguese_url_trailer,new.english_url_trailer,new.description,new.release_date,new.runtime,
            new.tmdb_id,new.imdb_id,new.description_en)
           is distinct from
           (old.portuguese_title,old.english_title,old.original_title,old.director,old.url_image,
            old.portuguese_url_trailer,old.english_url_trailer,old.description,old.release_date,old.runtime,
            old.tmdb_id,old.imdb_id,old.description_en)
    then
        new.metadata_manual_override := true;
    end if;
    return new;
end;
$$;
create trigger movie_protect_manual_metadata before update on movie
for each row execute function protect_manual_movie_metadata();

do $$
begin
    if exists(select 1 from pg_catalog.pg_roles where rolname='moviemux_runtime') then
        grant select(description_en,metadata_manual_override,metadata_next_refresh_at,
            metadata_last_success_at,metadata_refresh_failures),
            update(description_en,metadata_manual_override,metadata_next_refresh_at,
            metadata_last_success_at,metadata_refresh_failures),
            insert(description_en) on movie to moviemux_runtime;
        grant select,update on movie_metadata_refresh_budget to moviemux_runtime;
    else
        raise notice 'Role moviemux_runtime absent; V50 grants not applied.';
    end if;
end;
$$;
